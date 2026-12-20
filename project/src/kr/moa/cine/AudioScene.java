package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static kr.moa.cine.Subs.*;

// The decoder owns timestamps and ordered delivery. Network workers only see trimmed speech.
final class AudioScene extends Engine {
    final OnlineTranslator client;
    final SegmentCache cache;
    final StoryState story;
    final GeminiStream.Output output;
    GeminiStream.Local local;
    final ExecutorService pool=Executors.newFixedThreadPool(2);
    final Deque<Block> queue=new ArrayDeque<>();
    List<Cue> review;
    float[] pending;
    long from,edge;
    class Block {
        long end,start,begin;
        float[] samples;
        List<int[]> cuts;
        OnlineTranslator api;
        Future<JSONObject> task;
        JSONObject request()throws Exception{
            int offset=0;
            float[] speech=new float[samples.length];
            JSONArray lines=new JSONArray();
            for(int[] cut:cuts){
                int size=cut[1]-cut[0];
                System.arraycopy(samples,cut[0],speech,offset,size);
                lines.put(new JSONObject().put("id",lines.length()+1).put("start",offset/16000.0).put("end",(offset+size)/16000.0));
                offset+=size;
            }
            JSONObject p=new JSONObject().put("story",story.confirmed(api.terms)).put("before",cache.before(start,8)).put("lines",lines);
            return api.audioScene(p,Aac.encode(Arrays.copyOf(speech,offset)));
        }
    }
    AudioScene(OnlineTranslator c,long resume,SegmentCache db,GeminiStream.Output sink){
        client=c;cache=db;edge=resume;output=sink;story=new StoryState(db.story());
    }
    byte[] samples(float[] pcm){pending=pcm;return new byte[0];}
    void onText(long a,long b,byte[] empty){from=a;}
    void onProgress(long t,long total){
        if(t<=edge||client.cancel.stopped())return;
        Block b=new Block();b.begin=edge;b.start=from;b.end=t;b.samples=pending;pending=null;
        b.cuts=b.samples==null?Collections.emptyList():AudioVad.regions(b.samples);
        if(review==null)b.cuts.removeIf(c->cache.coverage(b.start+c[0]/16,b.start+c[1]/16).isEmpty());
        else{
            b.cuts=new ArrayList<>();
            if(b.samples!=null)for(Cue c:review){
                if(c.a>=t)break;
                if(c.a>=b.start&&c.b<=t&&16*(c.b-b.start)<=b.samples.length)
                    b.cuts.add(new int[]{(int)(16*(c.a-b.start)),(int)(16*(c.b-b.start))});
            }
        }
        edge=t;
        if(!b.cuts.isEmpty()&&!client.cancel.stopped()){
            b.api=new OnlineTranslator(3,client.key,client.project,client.style,client.terms,client.cancel);
            b.api.batchMode=client.batchMode;b.api.store=client.store;b.api.meter=client.meter;b.api.catalog=client.catalog;
            b.task=pool.submit(b::request);
        }
        queue.addLast(b);
        if(queue.size()==2||queue.peek().task==null)drain();
    }
    void drain(){
        Block b=queue.removeFirst();
        ArrayList<Cue> rows=new ArrayList<>();
        JSONObject json=null;
        if(b.task!=null)try{json=b.task.get();}catch(Exception ignored){}
        if(client.cancel.stopped())return;
        if(b.api!=null){client.last=b.api.last;client.modelUsed=b.api.modelUsed;client.catalog=b.api.catalog;}
        else client.last="ok";
        Map<Integer,JSONObject> byId=new HashMap<>();
        if(json!=null)try{
            JSONArray a=json.getJSONArray("lines");
            for(int i=0;i<a.length();i++){
                JSONObject r=a.optJSONObject(i);
                if(r!=null&&r.opt("ja") instanceof String&&r.opt("ko") instanceof String)byId.put(r.optInt("id"),r);
            }
            story.merge(json.optJSONObject("story"));cache.story(story.data.toString());
        }catch(JSONException ignored){}
        boolean failed=false;
        int id=0;
        for(int[] cut:b.cuts){
            JSONObject r=byId.get(++id);
            long a=b.start+cut[0]/16,end=b.start+cut[1]/16;
            if(r!=null){
                String ja=r.optString("ja").trim(),ko=r.optString("ko").trim();
                if(ja.isEmpty()&&ko.isEmpty())continue;
                if(!ja.isEmpty()&&!ko.isEmpty()){
                    cache.retain(a,end,ja,ko,"Gemini",2);
                    rows.add(new Cue(a,end,ko,ja));continue;
                }
            }
            if(review!=null)continue;
            if("ok".equals(client.last))client.last="parse";
            ArrayList<Cue> localRows=local.recognize(Arrays.copyOfRange(b.samples,cut[0],cut[1]),a,end);
            if(localRows.isEmpty())failed=true;
            for(Cue c:localRows)cache.retain(c.a,c.b,c.source,c.text,"local",1);
            rows.addAll(localRows);
        }
        if(review==null&&!failed)cache.cover(b.begin,b.end,0);
        if(review==null)Speech.paginate(rows);output.publish(rows,b.end);
    }

    int run(int fd,int track,long start){
        try{return analyze(fd,"scene-aac",review==null?"live/ja":"ja",track,start,0,false);}
        finally{pool.shutdown();while(!queue.isEmpty())drain();}
    }
}
