package kr.moa.cine;
import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
final class LlamaTranslator implements TextTranslator {
    private static native long load(byte[] path);
    private static native void drop(long handle);
    private native byte[] generate(long handle,byte[] prompt);
    private static volatile LlamaTranslator active;
    final File dir;
    final int style;
    final Map<String,String> dict;
    final CaptionTranslator.Cancel cancel;
    final CaptionTranslator.Status status;
    private long handle;
    volatile boolean closed,unavailable;
    String fail(String reason){
        unavailable=true;last=reason;
        System.err.println("Hy-MT2 "+reason);
        status.set("Hy-MT2 로드 실패 · "+reason+" · 예비 번역으로 전환");
        return null;
    }
    String last="not_ready";
    long setup;
    java.util.function.IntSupplier pss;
    static volatile int peakKB;
    static volatile long loadMs=-1;
    void sample(){
        if(pss!=null)try{peakKB=Math.max(peakKB,pss.getAsInt());}catch(RuntimeException ignored){}
    }
    static String diagnostics(){
        return loadMs<0?"LLM 메모리 미측정":"LLM 피크 메모리(PSS 표본) "+peakKB/1024+" MB · 로드 "+loadMs+" ms";
    }
    LlamaTranslator(File dir,int style,Map<String,String> dict,CaptionTranslator.Cancel cancel,CaptionTranslator.Status status){
        this.dir=dir;this.style=style;this.dict=dict;this.cancel=cancel;this.status=status;active=this;
    }
    static void trim(){
        LlamaTranslator t=active;
        if(t!=null){t.closed=true;new Thread(t::close,"llm-close").start();}
    }
    boolean stopped(){return closed||cancel.stopped();}
    public String reason(){return last;}
    public long setupMillis(){return setup;}
    public String translate(String lang,String text){return translate(lang,text,"");}
    public int capacity(){return 6;}
    String prompt(String text,String context){
        String terms=Prompts.terms(text,dict);
        String background=context.isEmpty()?"":"[Background Information]\n"+context+"\n\n";
        String task=context.isEmpty()?"Translate the following text into Korean. Note that you MUST ONLY output the translated result without any additional explanation:":
            "Please translate the following text into Korean, taking the provided background information into consideration:";
        if(style>0)task=(style==1?"Use polite everyday Korean. End verbs with 아요, 어요, 해요 or 예요. ":"Use casual Korean between close friends, without honorific endings. ")+"Please translate the following text into Korean"+(context.isEmpty()?"":", taking the provided background information into consideration")+". Note that the translation style must strictly conform to ["+(style==1?"해요체":"반말")+"]:";
        if(text.startsWith("[1] ")&&text.contains("\n[2] "))task=TextTranslator.RULE+task;
        return "<｜hy_begin▁of▁sentence｜><｜hy_User｜>"+(background+terms+task+"\n\n"+text).replace("<｜hy_","＜hy_")+"<｜hy_Assistant｜>";
    }
    public synchronized String translate(String lang,String text,String context){
        if(unavailable||stopped()||!"ja".equals(lang)){last=unavailable?"unavailable":stopped()?"canceled":"not_ready";return null;}
        File model=new File(dir,LlamaPack.NAME);
        if(!model.isFile())return fail("load_missing");
        if(!LlamaPack.ready(dir))return fail("load_size");
        if(handle==0){
            status.set("Hy-MT2 불러오는 중");
            JaKoOnnxTranslator.trim();
            long start=System.nanoTime();
            try{
                System.loadLibrary("moallm");
                long value=load(model.getAbsolutePath().getBytes(UTF_8));
                if(value<=0&&value>=-3)return fail(value==-2?"load_ctx":value==-3?"load_oom":"load_model");
                handle=value;
            }catch(LinkageError|SecurityException e){return fail("load_lib");}
            catch(OutOfMemoryError e){return fail("load_oom");}
            loadMs=setup=(System.nanoTime()-start)/1000000;peakKB=0;sample();

        }
        status.set("Hy-MT2 번역 중");
        long start=System.nanoTime();
        byte[] raw;
        while(true){
            raw=generate(handle,prompt(text,context).getBytes(UTF_8));
            if(raw==null||raw.length!=1||raw[0]!=0||stopped())break;
            if(context.isEmpty()){last="too_long";return null;}
            context=context.substring(context.offsetByCodePoints(0,Math.min(100,context.codePointCount(0,context.length()))));
        }
        if(stopped()){last="canceled";return null;}
        if(raw==null){last=System.nanoTime()-start>=45000000000L?"timeout":"unavailable";return null;}
        String s=new String(raw,UTF_8).trim();
        last=DecodePolicy.check(text,s,0);
        return "ok".equals(last)?s:null;
    }
    public synchronized void close(){
        closed=true;
        if(handle!=0){sample();drop(handle);handle=0;}
        if(active==this)active=null;
    }
}
