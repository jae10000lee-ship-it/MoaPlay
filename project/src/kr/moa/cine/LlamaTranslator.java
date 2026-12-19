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
    volatile boolean closed;
    String last="not_ready";
    long setup;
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
    String prompt(String text,String context){
        String terms=Prompts.terms(text,dict);
        String background=context.isEmpty()?"":"[Background Information]\n"+context+"\n\n";
        String task=context.isEmpty()?"Translate the following text into Korean. Note that you MUST ONLY output the translated result without any additional explanation:":
            "Please translate the following text into Korean, taking the provided background information into consideration:";
        if(style>0)task=(style==1?"Use polite everyday Korean. End verbs with 아요, 어요, 해요 or 예요. ":"Use casual Korean between close friends, without honorific endings. ")+"Please translate the following text into Korean. Note that the translation style must strictly conform to ["+(style==1?"해요체":"반말")+"]:";
        return "<｜hy_begin▁of▁sentence｜><｜hy_User｜>"+(background+terms+task+"\n\n"+text).replace("<｜hy_","＜hy_")+"<｜hy_Assistant｜>";
    }
    public synchronized String translate(String lang,String text,String context){
        if(stopped()||!"ja".equals(lang)||!LlamaPack.ready(dir)){last=stopped()?"canceled":"not_ready";return null;}
        if(handle==0){
            status.set("Hy-MT2 불러오는 중");
            long start=System.nanoTime();
            System.loadLibrary("moallm");
            handle=load(new File(dir,LlamaPack.NAME).getAbsolutePath().getBytes(UTF_8));
            setup=(System.nanoTime()-start)/1000000;
            if(handle==0){closed=true;last="unavailable";return null;}
        }
        status.set("Hy-MT2 번역 중");
        long start=System.nanoTime();
        byte[] raw=generate(handle,prompt(text,context).getBytes(UTF_8));
        if(stopped()){last="canceled";return null;}
        if(raw==null){last=System.nanoTime()-start>=45000000000L?"timeout":"unavailable";return null;}
        String s=new String(raw,UTF_8).trim();
        last=DecodePolicy.check(text,s,0);
        return "ok".equals(last)?s:null;
    }
    public synchronized void close(){
        closed=true;
        if(handle!=0){drop(handle);handle=0;}
        if(active==this)active=null;
    }
}
