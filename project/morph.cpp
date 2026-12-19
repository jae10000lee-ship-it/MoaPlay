#include <jni.h>
#include <mecab.h>
#include <vector>
#include <string>
#include <memory>
extern "C" JNIEXPORT jlong JNICALL Java_kr_moa_cine_JaKoTokens_open(JNIEnv *e,jclass,jstring path) {
    auto dir=e->GetStringUTFChars(path,nullptr);
    if(!dir)return 0;
    const char *args[]={"mecab","-r","/dev/null","-d",dir};
    MeCab::Tagger *tagger=nullptr;
    try { tagger=MeCab::createTagger(5,const_cast<char**>(args)); }catch(...){}
    e->ReleaseStringUTFChars(path,dir);
    return reinterpret_cast<jlong>(tagger);
}
// Keep input in ordinary UTF-8: JNI modified UTF-8 would corrupt supplementary characters.
extern "C" JNIEXPORT jintArray JNICALL Java_kr_moa_cine_JaKoTokens_segments(JNIEnv *e,jclass,jlong p,jbyteArray data){
    try {
        std::string s(e->GetArrayLength(data),'\0');
        e->GetByteArrayRegion(data,0,s.size(),reinterpret_cast<jbyte*>(&s[0]));
        if(e->ExceptionCheck())return nullptr;
        auto tag=reinterpret_cast<MeCab::Tagger*>(p);
        auto node=tag->parseToNode(s.data(),s.size());
        if(!node)return nullptr;
        std::vector<jint> idx;
        auto start=node->surface;
        for(;node;node=node->next)if(node->length){
            // parseToNode may own a copy of the sentence. rlength includes preceding whitespace.
            auto offset=node->surface-start;
            if(offset<0 || offset+node->length>s.size()) return nullptr;
            idx.push_back(offset);idx.push_back(node->length);
        }
        auto arr=e->NewIntArray(idx.size());
        if(arr&&!idx.empty())e->SetIntArrayRegion(arr,0,idx.size(),idx.data());
        return arr;
    }catch(...){return nullptr;}
}
extern "C" JNIEXPORT void JNICALL Java_kr_moa_cine_JaKoTokens_free(JNIEnv*,jclass,jlong p){
    delete reinterpret_cast<MeCab::Tagger*>(p);
}
