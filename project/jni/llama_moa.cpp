#include "llama.h"
#include <jni.h>
#include <memory>
#include <mutex>
#include <string>
#include <chrono>
#include <algorithm>

using Clock=std::chrono::steady_clock;
struct Session {
    llama_model *model=nullptr;
    llama_context *ctx=nullptr;
    Clock::time_point until;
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
        if(!p->model)return 0;
        auto cp=llama_context_default_params();
        cp.n_ctx=1024;cp.n_batch=cp.n_ubatch=64;cp.n_threads=cp.n_threads_batch=4;
        p->ctx=llama_init_from_model(p->model,cp);
        if(!p->ctx)return 0;
        llama_set_abort_callback(p->ctx,expired,p.get());
        return reinterpret_cast<jlong>(p.release());
    }catch(...){return 0;}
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
        llama_memory_clear(llama_get_memory(ctx),true);
        auto text=bytes(e,prompt);
        llama_token tokens[768];
        int n=llama_tokenize(vocab,text.c_str(),text.size(),tokens,768,false,true);
        if(n<=0)return nullptr;
        for(int i=0;i<n;i+=64){
            if(canceled()||llama_decode(ctx,llama_batch_get_one(tokens+i,std::min(n-i,64))))return nullptr;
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
        for(int step=0;step<256;step++){
            if(canceled())return nullptr;
            llama_token t=llama_sampler_sample(chain,ctx,-1);
            if(llama_vocab_is_eog(vocab,t)||llama_vocab_is_control(vocab,t))break;
            char buf[1024];
            int len=llama_token_to_piece(vocab,t,buf,sizeof(buf),0,false);
            if(len<0)return nullptr;
            out.append(buf,len);
            auto end=out.find("\n\n");
            if(end!=std::string::npos){out.resize(end);break;}
            if(step==255||llama_decode(ctx,llama_batch_get_one(&t,1)))return nullptr;
        }
        auto result=e->NewByteArray(out.size());
        if(result)e->SetByteArrayRegion(result,0,out.size(),reinterpret_cast<const jbyte*>(out.data()));
        return result;
    }catch(...){return nullptr;}
}
