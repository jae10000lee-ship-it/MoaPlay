package kr.moa.cine;

import java.net.*;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static kr.moa.cine.Subs.*;

// Invoke the real FFmpeg/Whisper -> MeCab -> ONNX -> subtitle pipeline without a network.
public final class Direct extends Engine {
    final ArrayList<Cue> rows=new ArrayList<>();
    final Speech speech=new Speech();
    final CaptionTranslator tr;
    final JaKoOnnxTranslator onnx;
    SenseVoice sense;
    byte[] samples(float[] pcm){return sense.recognize(pcm);}
    int count,lines;
    long started,first=-1;
    long end;
    static final class NoBackup implements TextTranslator {
        public String translate(String lang,String s){throw new AssertionError("unexpected fallback: "+s);}
        public void close(){}
    }
    Direct(File dir,boolean live){
        onnx=new JaKoOnnxTranslator(dir,s->{},()->false,live,false);
        onnx.warm();
        TextTranslator engine=new TextTranslator(){
            public String translate(String lang,String s)throws Exception{
                String v=onnx.translate(lang,s);
                System.out.println("MT "+onnx.lastMillis+" "+s+" -> "+v);
                return v;
            }
            public void close(){onnx.close();}
        };
        tr=new CaptionTranslator("ko",s->{},()->false,engine,new NoBackup());
        tr.partial=this::emit;
    }
    void onText(long a,long b,byte[] bytes){speech.add(rows,"ja",a,b,new String(bytes,StandardCharsets.UTF_8));}
    void onProgress(long t,long total){
        if(t<=0)return;
        tr.window(rows,"ja",t,flushing||total>0&&t>=total-25);
        emit(rows,t);
        rows.clear();
    }
    void emit(ArrayList<Cue> rows,long t){
        for(Cue c:rows){
            if(first<0)first=(System.nanoTime()-started)/1000000;
            lines=Math.max(lines,c.text.split("\n").length);
            if(c.a<end||c.b<=c.a||c.b>t||lines>2||c.text.isEmpty())throw new AssertionError(c.text);
            if(c.text.matches("(?s).*(.{3,24})\\1{3,}.*"))throw new AssertionError("repeated");
            System.out.println("CUE "+c.a+" "+c.b+" "+c.text.replace('\n','/'));
            end=c.b;count++;
        }
        rows.clear();
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(proto->{if(proto.equals("http")||proto.equals("https"))throw new AssertionError("network");return null;});
        boolean live=args[2].equals("live");
        // Direct-only offline test starts with the pack preloaded. Cold timeout is exercised in Faults.
        JaKoOnnxTranslator.preload(new File(args[0])).get(30,java.util.concurrent.TimeUnit.SECONDS);
        Direct test=new Direct(new File(args[0]),live);
        try{
            if(args.length==4)test.sense=new SenseVoice(new File(args[3]));
            test.started=System.nanoTime();
            int rc=test.transcribe(0,test.sense!=null?"sense-ja":args[1],live?"live/ja":"ja",0,0,args[2].equals("preview")?60000:0,false,()->test.tr.sentences.pending==null?0:test.tr.latest);
            if(rc!=0||test.count==0||test.tr.originals!=0||test.tr.sentences.pending!=null)throw new AssertionError(rc);
            System.out.println("PASS "+args[2]+" count="+test.count+" direct="+test.tr.directCount+" phrases="+test.tr.phraseCount+" lines="+test.lines+" firstMs="+test.first+" totalMs="+((System.nanoTime()-test.started)/1000000));
        }finally{test.tr.close();if(test.sense!=null)test.sense.close();}
    }
}
