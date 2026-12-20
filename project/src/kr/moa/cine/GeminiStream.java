package kr.moa.cine;

import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static kr.moa.cine.Subs.*;

// This path runs on Live.queue. Keep PCM in memory and never pass a cloud result
// through the text translator or the draft relay a second time.
final class GeminiStream extends Engine {
    interface Output {void publish(ArrayList<Cue> rows,long edge);}
    final OnlineTranslator client;
    final Output output;
    final Deque<String> history=new ArrayDeque<>();
    String[] pair;
    long resume;
    interface Local { ArrayList<Cue> recognize(float[] pcm,long start,long end); }
    Local local;
    float[] pending;
    ArrayList<Cue> replacement;
    int count;
    GeminiStream(OnlineTranslator client,long from,Output output){
        this.client=client;this.resume=from;this.output=output;
    }
    byte[] samples(float[] pcm){
        String ctx=String.join("\n",history);
        if(ctx.length()>400)ctx=ctx.substring(ctx.length()-400);
        pair=client.transcribeAndTranslateWav(OnlineTranslator.wav(pcm),ctx);
        pending=pair==null?pcm:null;
        return pair==null?new byte[0]:pair[0].getBytes(UTF_8);
    }
    void onText(long a,long b,byte[] ignored){
        if(client.cancel.stopped())return;
        if(pair==null){
            if(local!=null&&pending!=null)replacement=local.recognize(pending,a,b);
            pending=null;
            return;
        }
        if(pair[0].isEmpty())return;
        if(b<=a){pair=null;return;}
        start=a;end=b;
        if(history.size()==2)history.removeFirst();
        history.addLast(pair[0]+"\n"+pair[1]);
        count++;
    }
    void onProgress(long t,long total){
        if(t<=resume)return;
        if(client.cancel.stopped()){interruptLive(true);return;}
        ArrayList<Cue> rows=replacement==null?new ArrayList<>():replacement;replacement=null;
        if(pair!=null&&!pair[0].isEmpty()){
            rows.add(new Cue(start,end,pair[1],pair[0]));
            Speech.paginate(rows);
        }
        pair=null;resume=t;
        output.publish(rows,t);
    }
    private long start,end;
}
