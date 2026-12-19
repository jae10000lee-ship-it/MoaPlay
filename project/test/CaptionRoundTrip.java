package kr.moa.cine;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.*;
import static kr.moa.cine.Subs.*;
public class CaptionRoundTrip extends Engine {
    final ArrayList<Cue> lines=new ArrayList<>();
    void onText(long a,long b,byte[] text){appendSpeech(lines,new Cue(a,b,new String(text,StandardCharsets.UTF_8)));}
    void onProgress(long pos,long len){}
    public static void main(String[] args)throws Exception{
        CaptionRoundTrip trial=new CaptionRoundTrip();
        Engine.interrupt(false);
        int code=trial.analyze(0,args[0],"auto",0,0,0,false);
        if(code!=0||trial.lines.isEmpty())throw new AssertionError("No speech returned, status "+code);
        for(boolean web:new boolean[]{false,true}){
            Path file=Files.createTempFile("moatest",web?".vtt":".srt");
            try{
                Files.write(file,format(trial.lines,web,0).getBytes(StandardCharsets.UTF_8));
                ArrayList<Cue> parsed=load(file.toFile());
                if(parsed.size()!=trial.lines.size())throw new AssertionError("Line count");
                for(int i=0;i<parsed.size();i++){
                    Cue a=trial.lines.get(i),b=parsed.get(i);
                    if(!a.text.equals(b.text)||a.a!=b.a||a.b!=b.b||a.b<=a.a)throw new AssertionError("Cue "+i);
                }
                System.out.println((web?"VTT":"SRT")+" matches\n"+format(parsed,web,0));
            }finally{Files.deleteIfExists(file);}
        }
    }
}
