package kr.moa.cine;

import java.nio.charset.StandardCharsets;
import java.util.*;
import static kr.moa.cine.Subs.*;

// Host integration: run the decoder, sentence collector and layout without an Android translation model.
public class Conversation extends Engine {
    final Speech speech=new Speech();
    final Sentences groups=new Sentences();
    final ArrayList<Cue> rows=new ArrayList<>();
    String lang="ja";
    long edge,end;
    int count,lines;
    Metrics metrics=new Metrics();
    void onLanguage(String language){lang=language;}
    void onText(long a,long b,byte[] bytes){
        speech.add(rows,lang,a,b,new String(bytes,StandardCharsets.UTF_8));
    }
    void onProgress(long t,long total){
        edge=t;
        ArrayList<Cue> display=new ArrayList<>();
        for(Sentences.Group g:groups.collect(rows,lang,t,flushing||total>0&&t>=total-25))
            display.add(new Cue(g.a,g.b,g.text));
        rows.clear();
        metrics.rows.addAll(display);Speech.paginate(display);
        for(Cue c:display){
            lines=Math.max(lines,c.text.split("\n").length);
            if(c.a<end||c.b<=c.a||c.b>t||lines>2||c.text.isEmpty())throw new AssertionError(c.text);
            end=c.b;count++;
            System.out.println(c.a+" "+c.b+" "+c.text.replace('\n','/'));
        }
    }
    public static void main(String[] args){
        Conversation test=new Conversation();
        int rc=test.transcribe(0,args[0],args[1],0,0,0,args[1].startsWith("live/")&&args[0].contains("small"),()->test.groups.pending==null?0:test.edge);
        if(rc!=0||test.count==0||test.groups.pending!=null)throw new AssertionError(rc);
        if(args[0].contains("base"))test.metrics.check(args[1].startsWith("live/"));
        System.out.println("PASS "+args[1]+" count="+test.count+" maxLines="+test.lines+" end="+test.end);
    }
}
