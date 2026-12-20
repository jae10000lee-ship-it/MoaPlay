package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
final class DeadlineRouter {
    static final ExecutorService requests=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"scene-request");t.setDaemon(true);return t;});
    static boolean due(long start,long clock){return start-clock<=1500;}
    static boolean allowDeep(String failure,boolean near){
        return "daily".equals(failure)||"http_429".equals(failure)||
            near&&("timeout".equals(failure)||failure.matches("http_50[0234]"));
    }
    static boolean replace(long start,long clock,boolean visible){return !visible||start>clock;}
    static String context(JSONArray before){
        StringJoiner ctx=new StringJoiner("\n");
        for(int i=Math.max(0,before.length()-3);i<before.length();i++)ctx.add(before.optJSONObject(i).optString("ko"));
        return ctx.toString();
    }
    static JSONObject run(OnlineTranslator gem,JSONObject body,List<Cue> lines,LongSupplier clock,BooleanSupplier stop,
                          BiConsumer<Cue,String> publish,TextTranslator local)throws Exception{
        long begin=System.nanoTime();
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
            // A cold start or seek must not dispatch two paid requests at once.
            if(!done&&System.nanoTime()-begin<1200000000L){
                try{task.get(50,TimeUnit.MILLISECONDS);}catch(TimeoutException ignored){}
                continue;
            }
            boolean deep=gem.peer!=null&&(!done||clock==null||allowDeep(gem.last,due(waiting.peek().a,clock.getAsLong())));
            List<Cue> group=new ArrayList<>();List<String> ja=new ArrayList<>();
            while(!waiting.isEmpty()&&group.size()<50&&
                  (clock==null||done&&(!deep||allowDeep(gem.last,false))||due(waiting.peek().a,clock.getAsLong()))){
                Cue c=waiting.remove();group.add(c);ja.add(Japanese.translationInput(c.text));
            }
            if(!done&&task.isDone()){waiting.addAll(group);continue;}
            if(stop.getAsBoolean())break;
            String[] ko=deep?gem.peer.batch(ja,context(body.getJSONArray("before"))):null;
            gem.draftReason=ko==null?"":done?gem.problem():"표시 임박";
            for(int i=0;i<group.size()&&!stop.getAsBoolean();i++){
                String text=ko==null?null:ko[i];
                if(text==null&&local!=null)try{text=local.translate("ja",ja.get(i));}catch(Exception ignored){}
                if(text!=null&&!text.trim().isEmpty())publish.accept(group.get(i),text);
            }
        }
        return done?response:task.get();
    }
}
