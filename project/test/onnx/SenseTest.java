package kr.moa.cine;
import java.io.File;
import java.nio.charset.StandardCharsets;
public class SenseTest extends Engine{
    SenseVoice asr;
    int count;
    byte[] samples(float[] pcm){if(pcm.length>72000)throw new AssertionError();return asr.recognize(pcm);}
    void onProgress(long a,long b){}
    void onText(long a,long b,byte[] text){
        String s=new String(text,StandardCharsets.UTF_8);
        System.out.println(a+"-"+b+" "+s);
        if(s.matches(".*[ぁ-んァ-ン].*"))count++;
    }
    public static void main(String[] args)throws Exception{
        SenseTest test=new SenseTest();
        try(SenseVoice model=new SenseVoice(new File(args[0]))){
            test.asr=model;
            if(test.transcribe(0,"sense-ja",args.length==1?"live/ja":"ja",0,0,0,false,()->0)!=0||test.count<2)throw new AssertionError();
            System.out.println("PASS SenseVoice "+test.count);
        }
    }
}
