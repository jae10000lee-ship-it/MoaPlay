package kr.moa.cine;
import java.util.*;
import java.nio.charset.StandardCharsets;
public class LiveTest extends Engine{
    int parts;
    boolean stop;
    ArrayList<Subs.Cue> lines=new ArrayList<>();
    Metrics metrics=new Metrics();
    void onLanguage(String lang){System.out.println("lang="+lang);}
    void onProgress(long now,long total){
        if(now<=0)return;
        System.out.println(now+" / "+total);
        for(Subs.Cue c:lines)System.out.println(c.a+" "+c.b+" "+c.text);
        metrics.rows.addAll(lines);lines.clear();parts++;
        if(stop)interruptLive(true);
    }
    void onText(long a,long b,byte[] text){Japanese.add(lines,a,b,new String(text,StandardCharsets.UTF_8));}
    public static void main(String[] args){
        LiveTest test=new LiveTest();test.stop=args.length>1&&args[1].equals("cancel");
        int rc=test.analyze(0,args[0],"live/ja",0,0,0,args.length>2);
        if(test.stop?(rc!=1||test.parts!=1):(rc!=0||test.parts<2))throw new AssertionError(rc);
        if(!test.stop)test.metrics.check(true);
        System.out.println("PASS rc="+rc);
    }
}
