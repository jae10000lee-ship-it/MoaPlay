package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
final class DeadlineRouter {
    static final ExecutorService requests=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"scene-request");t.setDaemon(true);return t;});
    static boolean due(long start,long clock){return start-clock<=3500;}
    static boolean replace(long start,long clock,boolean visible){return !visible||start>clock;}
    static String context(JSONArray before){
        StringJoiner ctx=new StringJoiner("\n");
        for(int i=Math.max(0,before.length()-3);i<before.length();i++)ctx.add(before.optJSONObject(i).optString("ko"));
        return ctx.toString();
    }
    static JSONObject run(OnlineTranslator gem,JSONObject body,List<Cue> lines,LongSupplier clock,BooleanSupplier stop,
                          BiConsumer<Cue,String> publish,TextTranslator local)throws Exception{
        CompletableFuture<JSONObject> task=CompletableFuture.supplyAsync(()->gem.sceneBatch(body),requests);
        PriorityQueue<Cue> waiting=new PriorityQueue<>(Comparator.comparingLong(c->c.a));
        waiting.addAll(lines);
        JSONObject response=null;
        boolean done=false;
        while(!waiting.isEmpty()&&!stop.getAsBoolean()){
            if(task.isDone()||clock==null){
                response=task.get();done=true;
                if(response!=null||clock==null&&!("http_429".equals(gem.last)||"daily".equals(gem.last)||"http_503".equals(gem.last)))break;
            }
            if(!done&&!due(waiting.peek().a,clock.getAsLong())){
                try{task.get(100,TimeUnit.MILLISECONDS);continue;}catch(TimeoutException e){continue;}
            }
            List<Cue> group=new ArrayList<>();List<String> ja=new ArrayList<>();
            while(!waiting.isEmpty()&&group.size()<50&&(done||due(waiting.peek().a,clock.getAsLong()))){
                Cue c=waiting.remove();group.add(c);ja.add(Japanese.translationInput(c.text));
            }
            if(!done&&task.isDone()){waiting.addAll(group);continue;}
            String[] ko=gem.peer==null?null:gem.peer.batch(ja,context(body.getJSONArray("before")));
            for(int i=0;i<group.size()&&!stop.getAsBoolean();i++){
                String text=ko==null?null:ko[i];
                if(text==null&&local!=null)try{text=local.translate("ja",ja.get(i));}catch(Exception ignored){}
                if(text!=null&&!text.trim().isEmpty())publish.accept(group.get(i),text);
            }
        }
        return done?response:task.get();
    }
}
