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
    boolean fallback;
    int count;
    GeminiStream(OnlineTranslator client,long from,Output output){
        this.client=client;this.resume=from;this.output=output;
    }
    byte[] samples(float[] pcm){
        String ctx=String.join("\n",history);
        if(ctx.length()>400)ctx=ctx.substring(ctx.length()-400);
        pair=client.transcribeAndTranslateWav(OnlineTranslator.wav(pcm),ctx);
        return pair==null?new byte[0]:pair[0].getBytes(UTF_8);
    }
    void onText(long a,long b,byte[] ignored){
        if(pair==null||client.cancel.stopped()){
            // Re-read this exact interval locally after the network retries fail.
            fallback=true;resume=a;interruptLive(true);return;
        }
        if(pair[0].isEmpty())return;
        if(b<=a){pair=null;return;}
        start=a;end=b;
        if(history.size()==2)history.removeFirst();
        history.addLast(pair[0]+"\n"+pair[1]);
        count++;
    }
    void onProgress(long t,long total){
        if(fallback||client.cancel.stopped()||t<=resume)return;
        ArrayList<Cue> rows=new ArrayList<>();
        if(pair!=null&&!pair[0].isEmpty()){
            rows.add(new Cue(start,end,pair[1],pair[0]));
            Speech.paginate(rows);
        }
        pair=null;resume=t;
        output.publish(rows,t);
    }
    private long start,end;
}
