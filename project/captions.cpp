// Native bridge for local files. The file descriptor belongs to the Java caller.
#include <jni.h>
#include <unistd.h>
#include <sys/stat.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <string>
#include <vector>
#include <cerrno>
#include <cstring>
#include <memory>
#include <mutex>
#include "whisper.h"
extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
}
using namespace std;
static atomic<bool> batchCancel{false}, liveCancel{false};
static thread_local bool live=false;
#define canceled (live ? liveCancel : batchCancel)
static bool aborted(void *) { return canceled.load(); }
struct Reader {
    int fd;
    int64_t len = -1, offset = 0;
    bool seekable;
    Reader(int f):fd(f){
        struct stat st{};
        seekable = lseek(fd,0,SEEK_CUR)>=0;
        if(!fstat(fd,&st) && S_ISREG(st.st_mode) && st.st_size>0) len=st.st_size;
    }
    static int readData(void *v, uint8_t *buf, int n) {
        auto &r=*(Reader*)v;
        if(canceled) return AVERROR_EXIT;
        ssize_t k;
        do { k=r.seekable ? pread(r.fd,buf,n,r.offset):read(r.fd,buf,n); } while(k<0 && errno==EINTR);
        if(k>0) r.offset+=k;
        return k>0 ? (int)k : (k==0?AVERROR_EOF:AVERROR(errno));
    }
    static int64_t seek(void *v,int64_t off,int how){
        auto &r=*(Reader*)v;
        how&=~AVSEEK_FORCE;
        if(how==AVSEEK_SIZE)return r.len;
        if(!r.seekable)return -1;
        int64_t base=how==SEEK_SET?0:how==SEEK_CUR?r.offset:how==SEEK_END?r.len:-1;
        if(base<0||off < -base || off>INT64_MAX-base)return -1;
        return r.offset=base+off;
    }
};
// Exclusive access: one idle model, one owner during inference. Cancellation stays lock-free.
static mutex modelMutex;
static unique_ptr<whisper_context,decltype(&whisper_free)> cached(nullptr,whisper_free);
static string cachedPath;
struct Job {
    Reader input;
    JNIEnv *env; jobject target;
    jmethodID progress,caption,detected,pitch,names;
    AVIOContext *io=nullptr;
    AVFormatContext *fmt=nullptr;
    AVCodecContext *dec=nullptr;
    AVPacket *pkt=nullptr; AVFrame *frame=nullptr;
    SwrContext *swr=nullptr;
    whisper_context *ctx=nullptr;
    string language,tail;
    int64_t lastSpoken=-1;
    // Keep one bounded, UTF-8 aligned prompt per job, never across media or seeks.
    static string contextTail(const string &text){
        size_t off=text.size()>144?text.size()-144:0;
        while(off<text.size()&&((unsigned char)text[off]&192)==128)off++;
        return text.substr(off);
    }
    static size_t safePrefix(const string &s,size_t n){
        n=min(n,s.size());
        while(n>0&&n<s.size()&&((unsigned char)s[n]&192)==128)--n;
        return n;
    }
    bool precise=false,received=false,finished=false;
    int64_t total=0,origin=0,minTime=0,maxTime=0,base=0;
    int index=-1;
    vector<float> pcm;
    Job(JNIEnv *e,jobject o,int fd):input(fd),env(e),target(o){
        jclass cls=env->GetObjectClass(o);
        pitch=env->GetMethodID(cls,"pitch","(F)V");
        names=env->GetMethodID(cls,"names","()Ljava/lang/String;");
        detected=env->GetMethodID(cls,"onLanguage","(Ljava/lang/String;)V");
        progress=env->GetMethodID(cls,"onProgress","(JJ)V");
        caption=env->GetMethodID(cls,"onText","(JJ[B)V");
        env->DeleteLocalRef(cls);
    }
    // Called only with modelMutex held. PCM-only sessions never hold this lock.
    bool load(const char *model){
        if(!cached || cachedPath!=model){
            auto opt=whisper_context_default_params();opt.use_gpu=false;opt.flash_attn=false;
            cached.reset();
            cachedPath=model;
            cached.reset(whisper_init_from_file_with_params(model,opt));
        }
        ctx=cached.get();
        return ctx!=nullptr;
    }
    ~Job(){

        av_packet_free(&pkt);av_frame_free(&frame);
        swr_free(&swr);avcodec_free_context(&dec);avformat_close_input(&fmt);
        if(io){av_freep(&io->buffer);avio_context_free(&io);}
    }
    void report(int64_t now) {
        env->CallVoidMethod(target,progress,(jlong)now,(jlong)total);
        if(env->ExceptionCheck())canceled=true;
    }
    void add(int64_t st,int64_t en,const char *s){
        if(!s || !*s || en<=st || canceled)return;
        int n=(int)strlen(s);
        auto b=env->NewByteArray(n);
        if(!b){canceled=true;return;}
        env->SetByteArrayRegion(b,0,n,(const jbyte*)s);
        env->CallVoidMethod(target,caption,(jlong)st,(jlong)en,b);
        env->DeleteLocalRef(b);
        if(env->ExceptionCheck())canceled=true;
    }
    // Energy VAD: 20 ms frames, adaptive noise floor, at least 200 ms of quiet.
    // If there is no pause, allow 500 ms of right context on the current window.
    bool overlap=false,firstVoice=true,sense=false,scene=false,gemini=false;
    bool ja() const {return language=="ja";}
    int readySamples() const {return scene?160000:gemini?56000:(live||sense)?40000:28*16000;}
    int scanned=0,quiet=0;
    double peakPower=0;
    int split(bool final){
        if(live||sense){
            // Scan each decoded frame once, including the first window after a seek.
            for(;scanned+320<=min(scene?320000:gemini?64000:72000,(int)pcm.size());scanned+=320){
                double v=framePower(scanned);
                peakPower=max(peakPower,v);
                quiet=v<max(4e-7,min(1e-5,peakPower*0.002))?quiet+320:0;
                if(quiet>=3200&&scanned+320>=readySamples())return scanned+320;
            }
            if(scene)return pcm.size()>=320000?320000:final?(int)pcm.size():0;
            if(gemini&&pcm.size()>=64000)return 64000;
            if(pcm.size()>=72000)return boundary();
        }else if(pcm.size()>=28*16000u)return boundary();
        return final?(int)pcm.size():0;
    }
    double framePower(int i){
        double e=0;
        for(int j=i;j<i+320;j+=4)e+=pcm[j]*pcm[j];
        return e/80;
    }
    int boundary(){
        int cut=(live||sense)?56000:26*16000;
        int lo=((live||sense)?40000:21*16000),hi=((live||sense)?64000:27*16000);
        double peak=0,floor=1;
        for(int i=lo-16000;i<hi;i+=320){
            double v=framePower(i);peak=max(peak,v);floor=min(floor,v);
        }
        double gate=max(0.0000004,min(peak*0.008,4*floor+0.000001));
        int run=0,longest=0;
        for(int i=lo-1600;i<hi+1600;i+=320){
            run=framePower(i)<gate?run+320:0;
            if(run>=3200&&run>longest){longest=run;cut=i+320-run/2;}
        }
        overlap=longest==0;
        if(!overlap)return cut;
        double best=1e99;
        for(int i=((live||sense)?40000:21*16000);i<=((live||sense)?64000:27*16000);i+=320){
            double energy=0;
            for(int j=i-1280;j<i+1280;j+=4)energy+=pcm[j]*pcm[j];
            if(energy<=best){best=energy;cut=i;}
        }
        return cut;
    }
    int recognize(int n){
        if(n<=0)return 0;
        if(canceled)return 1;
        double energy=0;
        for(int i=0;i<n;i+=4)energy+=pcm[i]*pcm[i];
        if(energy>0.001 && n>=1600 && !gemini){
            double sum=0;int count=0;
            for(int j=0;j+960<n;j+=3200){
                double best=0.55;int period=0;
                for(int lag=48;lag<=200;lag+=2){
                    double x=0,y=0,z=0;
                    for(int i=j;i<j+720;i+=4){double a=pcm[i],b=pcm[i+lag];x+=a*a;y+=b*b;z+=a*b;}
                    double v=z/sqrt(x*y+1e-10);if(v>best && x>0.002){best=v;period=lag;}
                }
                if(period){sum+=16000.0/period;count++;}
            }
            env->CallVoidMethod(target,pitch,(jfloat)(count?sum/count:0));
        }
        int window=n+(overlap?min(8000,(int)pcm.size()-n):0);
        overlap=false;
        if(sense&&n>=4000&&energy*4/n>0.0000005){
            auto cls=env->GetObjectClass(target);
            auto method=env->GetMethodID(cls,"samples","([F)[B");
            env->DeleteLocalRef(cls);
            if(!method)return 7;
            auto audio=env->NewFloatArray(n);
            if(!audio)return 7;
            env->SetFloatArrayRegion(audio,0,n,pcm.data());
            auto result=env->CallObjectMethod(target,method,audio);
            env->DeleteLocalRef(audio);
            if(env->ExceptionCheck()||!result)return 7;
            env->CallVoidMethod(target,caption,(jlong)(base/16),(jlong)((base+n)/16),result);
            env->DeleteLocalRef(result);
            if(env->ExceptionCheck())return 7;
        }else if(!sense&&n>=4000 && energy*4/n>0.0000005){
            bool openingVoice=firstVoice;firstVoice=false;
            // Keep 320 ms of trailing silence. Preserve timestamps and advance the full input clock.
            if(ja()&&!precise){
                int end=window;
                while(end>=320&&framePower(end-320)<0.00000018)end-=320;
                if(end>=4800&&window-end>=16000)window=end+5120;
            }
            auto p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
            p.n_threads=4;p.language=language.c_str();p.no_context=true; // clear the cached decoder history before adding explicit context
            string prompt;
            if(openingVoice&&language=="ja"&&tail.empty()){prompt="日本語の字幕です。句読点を付けて漢字で書きます。";p.initial_prompt=prompt.c_str();p.n_max_text_ctx=48;}
            if(lastSpoken>=0 && base/16-lastSpoken<650 && !tail.empty()){
                prompt=tail;
                p.initial_prompt=prompt.c_str();
                p.n_max_text_ctx=48;
            }
            if(language=="ja"){
                auto list=(jstring)env->CallObjectMethod(target,names);
                if(list){
                    const char *s=env->GetStringUTFChars(list,nullptr);
                    if(s && *s){
                        string hint=s;
                        vector<whisper_token> ids(48);
                        while(!hint.empty()&&whisper_tokenize(ctx,hint.c_str(),ids.data(),48)<0)hint.resize(safePrefix(hint,hint.size()-1));
                        prompt=hint+prompt;p.initial_prompt=prompt.c_str();p.n_max_text_ctx=48;
                    }
                    if(s)env->ReleaseStringUTFChars(list,s);
                    env->DeleteLocalRef(list);
                }
            }
            tail.clear();
            p.print_progress=false;p.print_realtime=false;p.print_special=false;p.print_timestamps=false;
            bool cjk=language=="auto"||language=="ja"||language=="zh"||language=="ko"||language=="yue";
            p.token_timestamps=true;p.max_len=cjk?0:126;
            if(!live && window<16*16000)p.audio_ctx=max(512,((window/320+95)/32)*32);
            p.split_on_word=!cjk;
            if(live){
                p.audio_ctx=max(128,((window+319)/320+31)/32*32);
                if(language=="ja"&&whisper_model_n_audio_layer(ctx)==6)p.audio_ctx=max(384,p.audio_ctx);
                if(precise){p.strategy=WHISPER_SAMPLING_BEAM_SEARCH;p.beam_search.beam_size=3;}
                p.max_len=cjk?0:108;
                p.max_initial_ts=2.0f;
                p.translate=false;
            }
            if(!live&&ja()&&!precise){
                int frames=((window+319)/320+64+31)/32*32;
                p.audio_ctx=min(1500,max(384,frames));
            }
            if(!live&&precise&&ja()){p.strategy=WHISPER_SAMPLING_BEAM_SEARCH;p.beam_search.beam_size=3;}
            p.greedy.best_of=precise?3:1;
            p.temperature_inc=precise?0.4f:0.5f;
            p.suppress_nst=true;p.abort_callback=aborted;
            if(whisper_full(ctx,p,pcm.data(),window)!=0)return canceled?1:6;
            if(canceled)return 1;
            int count=whisper_full_n_segments(ctx);
            if(count>0){
                const char *src=language=="auto"?whisper_lang_str(whisper_full_lang_id(ctx)):language.c_str();
                if(src){
                    auto code=env->NewStringUTF(src);
                    env->CallVoidMethod(target,detected,code);
                    env->DeleteLocalRef(code);
                    if(env->ExceptionCheck())return 6;
                }
            }
            int64_t last=0;
            for(int i=0;i<count && !canceled;i++){
                float quiet=whisper_full_get_segment_no_speech_prob(ctx,i);
                if(quiet>0.88f)continue;
                const char *raw=whisper_full_get_segment_text(ctx,i);
                if(!raw||!*raw)continue;
                string line(raw);
                if((quiet>0.35f||energy*4/n<0.000004)&&
                   (line.find("ご視聴ありがとうございました")!=string::npos||
                    line.find("チャンネル登録")!=string::npos||line.find("字幕視聴")!=string::npos))continue;
                if(window>n && whisper_full_get_segment_t0(ctx,i)*10>=n/16)continue;
                int64_t a=max<int64_t>(last,whisper_full_get_segment_t0(ctx,i)*10);
                int64_t b=min<int64_t>(min(n,window)/16,max<int64_t>(a+180,whisper_full_get_segment_t1(ctx,i)*10));
                // Right context helps the decoder but a token starting in the next
                // window belongs there. Do not cut inside a multibyte character.
                if(window>n && whisper_full_get_segment_t1(ctx,i)*10>n/16){
                    size_t keep=0;
                    for(int j=0;j<whisper_full_n_tokens(ctx,i);j++){
                        auto tok=whisper_full_get_token_data(ctx,i,j);
                        if(tok.id>=whisper_token_eot(ctx))continue;
                        if(tok.t0>=0 && tok.t0*10>=n/16){
                            line.resize(safePrefix(line,keep));
                            break;
                        }
                        keep+=strlen(whisper_full_get_token_text(ctx,i,j));
                    }
                }
                if(b>a && !line.empty()){
                    add(base/16+a,base/16+b,line.c_str());last=b;
                    if(quiet<0.55f && line!=prompt && line.size()>=4 && line.find("<|")==string::npos){
                        tail=contextTail(line);lastSpoken=base/16+b;
                    }else tail.clear();
                }
            }
        }
        scanned=quiet=0;peakPower=0;
        base+=n;
        pcm.erase(pcm.begin(),pcm.begin()+n);
        report(base/16);
        return canceled?1:0;
    }
    int drain(){
        while(!pcm.empty() && !canceled){
            int rc=recognize(split(true));
            if(rc)return rc;
        }
        return canceled?1:0;
    }
    int audio(){
        if(!swr){
            AVChannelLayout dst=AV_CHANNEL_LAYOUT_MONO;
            if(!frame->sample_rate || !frame->ch_layout.nb_channels || swr_alloc_set_opts2(&swr,&dst,AV_SAMPLE_FMT_FLT,16000,&frame->ch_layout,(AVSampleFormat)frame->format,frame->sample_rate,0,nullptr)<0 || swr_init(swr)<0)return 4;
        }
        int ns=swr_get_out_samples(swr,frame->nb_samples);
        if(ns<0 || ns>16000*60)return 4;
        vector<float> data(ns);
        uint8_t *out=(uint8_t*)data.data();
        int n=swr_convert(swr,&out,ns,(const uint8_t**)frame->extended_data,frame->nb_samples);
        if(n<0)return 4;
        if(!n)return 0;
        int64_t t=base+(int64_t)pcm.size();
        if(frame->best_effort_timestamp!=AV_NOPTS_VALUE)
            t=av_rescale_q(frame->best_effort_timestamp,fmt->streams[index]->time_base,{1,16000})-origin;
        if(t+n<=minTime)return 0;
        int skip=(int)max<int64_t>(0,minTime-t); t+=skip;
        if(maxTime>0 && t>=maxTime){finished=true;return 0;}
        if(maxTime>0 && t+n-skip>=maxTime){n=(int)(maxTime-t)+skip;finished=true;}
        if(received && llabs(t-(base+(int64_t)pcm.size()))>16000/2){
            int rc=drain();if(rc)return rc;
            base=max<int64_t>(base,t);
        }
        if(!received){base=t;received=true;}
        pcm.insert(pcm.end(),data.begin()+skip,data.begin()+n);
        if(pcm.size()>=(size_t)readySamples()){
            int n=split(false);
            if(n)return recognize(n);
        }
        return 0;
    }
    int decode(AVPacket *packet){
        if(avcodec_send_packet(dec,packet)<0)return 0;
        while(!canceled && !finished && avcodec_receive_frame(dec,frame)>=0){
            int rc=audio();
            av_frame_unref(frame);
            if(rc)return rc;
        }
        return canceled?1:0;
    }
    int run(const char *model,const char *lang,int track,int64_t start,int64_t end,bool quality){
        language=lang;precise=quality;
        minTime=base=start*16;maxTime=end*16;
        av_log_set_level(AV_LOG_ERROR);
        auto *buf=(uint8_t*)av_malloc(65536);
        if(!buf)return 7;
        io=avio_alloc_context(buf,65536,0,&input,Reader::readData,nullptr,input.seekable?Reader::seek:nullptr);
        if(!io){av_free(buf);return 7;}
        fmt=avformat_alloc_context();
        if(!fmt)return 7;
        fmt->pb=io;fmt->flags|=AVFMT_FLAG_CUSTOM_IO;
        fmt->interrupt_callback.callback=[](void*)->int{return canceled?1:0;};
        if(avformat_open_input(&fmt,nullptr,nullptr,nullptr)<0 || avformat_find_stream_info(fmt,nullptr)<0)return 2;
        origin=fmt->start_time==AV_NOPTS_VALUE?0:av_rescale(fmt->start_time,16000,AV_TIME_BASE);
        total=fmt->duration>0?fmt->duration/1000:0;
        if(end && (!total || end<total))total=end;
        for(unsigned i=0;i<fmt->nb_streams;i++){
            if(fmt->streams[i]->codecpar->codec_type==AVMEDIA_TYPE_AUDIO && track--==0){index=(int)i;break;}
        }
        if(index<0)return 3;
        auto *par=fmt->streams[index]->codecpar;
        auto *codec=avcodec_find_decoder(par->codec_id);
        if(!codec)return 4;
        dec=avcodec_alloc_context3(codec);
        if(!dec || avcodec_parameters_to_context(dec,par)<0 || avcodec_open2(dec,codec,nullptr)<0)return 4;
        if(start>0 && input.seekable){
            int64_t ts=av_rescale_q(minTime+origin,{1,16000},fmt->streams[index]->time_base);
            if(av_seek_frame(fmt,index,ts,AVSEEK_FLAG_BACKWARD)>=0)avcodec_flush_buffers(dec);
        }
        report(start);
        if(canceled)return 1;
        scene=strcmp(model,"scene-aac")==0;
        gemini=scene||(live&&strcmp(model,"gemini-ja")==0);
        sense=gemini||strcmp(model,"sense-ja")==0;
        unique_lock<mutex> lease(modelMutex,defer_lock);
        if(!sense){
            lease.lock();
            if(canceled)return 1;
            if(!load(model))return 5;
        }
        pkt=av_packet_alloc();frame=av_frame_alloc();
        if(!pkt||!frame)return 7;
        int status=0;
        while(!canceled && !finished && (status=av_read_frame(fmt,pkt))>=0){
            int rc=pkt->stream_index==index?decode(pkt):0;
            av_packet_unref(pkt);
            if(rc)return rc;
        }
        if(canceled)return 1;
        if(status<0 && status!=AVERROR_EOF)return 2;
        int rc=decode(nullptr);
        if(rc)return rc;
        if(!received)return 8;
        return drain();
    }
};
extern "C" JNIEXPORT void JNICALL Java_kr_moa_cine_Engine_interrupt(JNIEnv*,jclass,jboolean b){batchCancel=b;}
extern "C" JNIEXPORT void JNICALL Java_kr_moa_cine_Engine_interruptLive(JNIEnv*,jclass,jboolean b){liveCancel=b;}
extern "C" JNIEXPORT jint JNICALL Java_kr_moa_cine_Engine_analyze(JNIEnv *env,jobject target,jint fd,jstring path,jstring lang,jint track,jlong start,jlong end,jboolean quality){
    auto m=env->GetStringUTFChars(path,nullptr);auto l=env->GetStringUTFChars(lang,nullptr);
    live=strncmp(l,"live/",5)==0;
    int status=7;
    try {Job job(env,target,fd);status=job.run(m,live?l+5:l,track,start,end,quality);}
    catch(...) {status=7;}
    env->ReleaseStringUTFChars(path,m);env->ReleaseStringUTFChars(lang,l);
    return canceled?1:status;
}

extern "C" JNIEXPORT jint JNICALL Java_kr_moa_cine_Engine_recognizePcm(JNIEnv *env,jobject target,jfloatArray audio,jstring path,jlong start){
    int n=env->GetArrayLength(audio);
    if(n<1||n>64000)return 7;
    auto model=env->GetStringUTFChars(path,nullptr);
    if(!model)return 7;
    int status=7;
    bool previous=live;live=true;
    try{
        unique_lock<mutex> lease(modelMutex);
        Job job(env,target,-1);
        job.base=start*16;job.language="ja";
        job.pcm.resize(n);
        env->GetFloatArrayRegion(audio,0,n,job.pcm.data());
        if(!env->ExceptionCheck()&&!canceled&&job.load(model))status=job.recognize(n);
    }catch(...){status=7;}
    live=previous;
    env->ReleaseStringUTFChars(path,model);
    return status;
}
