#include "llama.h"
#include <jni.h>
#include <memory>
#include <vector>
#ifdef __ANDROID__
#include <android/log.h>
#endif
static jlong failed(const char *stage,jlong code){
#ifdef __ANDROID__
    __android_log_print(ANDROID_LOG_ERROR,"MoaPlay","Hy-MT2 %s",stage);
#endif
    return code;
}
#include <mutex>
#include <string>
#include <chrono>
#include <algorithm>

enum class Action { end, skip, append };
static constexpr Action action(bool eog,bool control){
    return eog?Action::end:control?Action::skip:Action::append;
}
static constexpr int limitFor(int n){return std::min(220,2*n+24);}
static_assert(action(false,true)==Action::skip && action(true,true)==Action::end);
static_assert(action(false,false)==Action::append && limitFor(10)==44 && limitFor(768)==220);
using Clock=std::chrono::steady_clock;
struct Session {
    llama_model *model=nullptr;
    llama_context *ctx=nullptr;
    Clock::time_point until;
    std::vector<llama_token> prefix;
    ~Session(){if(ctx)llama_free(ctx);if(model)llama_model_free(model);}
};
static bool expired(void *p){return Clock::now()>=static_cast<Session*>(p)->until;}
static std::string bytes(JNIEnv *e,jbyteArray data){
    std::string s(e->GetArrayLength(data),0);
    e->GetByteArrayRegion(data,0,s.size(),reinterpret_cast<jbyte*>(&s[0]));
    return s;
}
extern "C" JNIEXPORT jlong JNICALL Java_kr_moa_cine_LlamaTranslator_load(JNIEnv* e,jclass,jbyteArray file){
    try{
        static std::once_flag backend;
        std::call_once(backend,[](){llama_backend_init();});
        std::unique_ptr<Session> p(new Session());
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;
        p->model=llama_model_load_from_file(bytes(e,file).c_str(),mp);
        if(!p->model)return failed("load_model",-1);
        auto cp=llama_context_default_params();
        cp.n_ctx=1024;cp.n_batch=cp.n_ubatch=256;cp.n_threads=cp.n_threads_batch=4;
        p->ctx=llama_init_from_model(p->model,cp);
        if(!p->ctx)return failed("load_ctx",-2);
        llama_set_abort_callback(p->ctx,expired,p.get());
        return reinterpret_cast<jlong>(p.release());
    }catch(const std::bad_alloc&){return failed("load_oom",-3);}catch(...){return failed("load_model",-1);}
}
extern "C" JNIEXPORT void JNICALL Java_kr_moa_cine_LlamaTranslator_drop(JNIEnv*,jclass,jlong h){
    delete reinterpret_cast<Session*>(h);
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_kr_moa_cine_LlamaTranslator_generate(JNIEnv* e,jobject obj,jlong h,jbyteArray prompt){
    try{
        auto p=reinterpret_cast<Session*>(h);
        auto ctx=p->ctx;
        p->until=Clock::now()+std::chrono::seconds(45);
        auto vocab=llama_model_get_vocab(p->model);
        jmethodID stop=e->GetMethodID(e->GetObjectClass(obj),"stopped","()Z");
        if(!stop)return nullptr;
        auto canceled=[&](){return expired(p)||e->CallBooleanMethod(obj,stop)||e->ExceptionCheck();};
        auto text=bytes(e,prompt);
        std::vector<llama_token> tokens(768);
        int n=llama_tokenize(vocab,text.c_str(),text.size(),tokens.data(),tokens.size(),false,true);
        // Ask Java to shorten background only. Never discard the source or role markers.
        if(n<0){
            // A single zero byte denotes overlength, distinct from immediate EOS.
            return e->NewByteArray(1);
        }
        if(n<=0)return nullptr;
        // Only reuse the exact shared prefix within this translation job.
        // Re-evaluate the final token to obtain logits, even on identical requests.
        auto mem=llama_get_memory(ctx);
        int keep=0;
        while(keep<n-1 && keep<(int)p->prefix.size() && tokens[keep]==p->prefix[keep])++keep;
        p->prefix.clear();
        if(!keep||llama_memory_seq_pos_max(mem,0)<keep-1||!llama_memory_seq_rm(mem,0,keep,-1)){
            llama_memory_clear(mem,false);keep=0;
        }
        for(int i=keep;i<n;i+=256){
            if(canceled()||llama_decode(ctx,llama_batch_get_one(tokens.data()+i,std::min(n-i,256))))return nullptr;
        }
        std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()),llama_sampler_free);
        auto chain=sampler.get();
        llama_sampler_chain_add(chain,llama_sampler_init_penalties(llama_vocab_n_tokens(vocab),64,1.05f,0,0));
        llama_sampler_chain_add(chain,llama_sampler_init_top_k(20));
        llama_sampler_chain_add(chain,llama_sampler_init_top_p(0.6f,1));
        llama_sampler_chain_add(chain,llama_sampler_init_temp(0.7f));
        llama_sampler_chain_add(chain,llama_sampler_init_dist(19));
        std::string out;
        const int limit=limitFor(n);
        for(int step=0;step<limit;step++){
            if(canceled())return nullptr;
            llama_token t=llama_sampler_sample(chain,ctx,-1);
            const auto next=action(llama_vocab_is_eog(vocab,t),llama_vocab_is_control(vocab,t));
            if(next==Action::end)break;
            if(next==Action::skip){
                // Consume the id so sampling advances even though it emits no text.
                if(step+1==limit)break;
                if(llama_decode(ctx,llama_batch_get_one(&t,1)))return nullptr;
                continue;
            }
            char buf[1024];
            int len=llama_token_to_piece(vocab,t,buf,sizeof(buf),0,false);
            if(len<0)return nullptr;
            out.append(buf,len);
            auto end=out.find("\n\n");
            if(end!=std::string::npos&&text.find("[2] ")==std::string::npos){out.resize(end);break;}
            if(step+1==limit)break;
            if(llama_decode(ctx,llama_batch_get_one(&t,1)))return nullptr;
        }
        p->prefix.assign(tokens.begin(),tokens.begin()+n);
        auto result=e->NewByteArray(out.size());
        if(result)e->SetByteArrayRegion(result,0,out.size(),reinterpret_cast<const jbyte*>(out.data()));
        return result;
    }catch(...){return nullptr;}
}
