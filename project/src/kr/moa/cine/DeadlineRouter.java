package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
/** One scene, one owner thread. Network replies only arrive through the event queue, so a slow DeepL call
 *  never hides a Gemini reply and a seek never waits for a request that is still open. */
final class DeadlineRouter {
    static final int GRACE=1200,HOLD=8000,HEDGE=6000,HORIZON=20000,SPACING=4500,GROQ_SPACING=6500;   // Groq allows 10 a minute
    private static ExecutorService pool(int n,String name){
        ThreadPoolExecutor p=new ThreadPoolExecutor(n,n,30,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),
            r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;});
        p.allowCoreThreadTimeOut(true);return p;
    }
    // Bounded on purpose. Helpers get their own slots so a stuck Gemini call cannot starve them.
    static final ExecutorService requests=pool(4,"scene-request"),helpers=pool(2,"scene-helper"),drafts=pool(1,"scene-draft");
    static final Semaphore open=new Semaphore(4);

    static boolean due(long start,long clock){return start-clock<=1500;}
    static boolean allowDeep(String failure,boolean near){
        return "daily".equals(failure)||near&&(failure.matches("http_429|timeout|circuit")||failure.matches("http_50[0234]"));
    }
    // Worth asking Gemini again for lines that are still ahead. Keys, models and daily limits are not.
    static boolean temporary(String failure){return failure.matches("http_(429|500|502|503|504)|timeout|circuit|exception:.*");}
    static boolean replace(long start,long clock,boolean visible){return !visible||start>clock;}
    static String context(JSONArray before){
        StringJoiner ctx=new StringJoiner("\n");
        for(int i=Math.max(0,before.length()-3);i<before.length();i++){
            JSONObject row=before.optJSONObject(i);
            // DeepL expects context in the source language. Rows saved without a source are skipped.
            if(row!=null&&!row.optString("ja").isEmpty())ctx.add(row.optString("ja"));
        }
        return ctx.toString();
    }

    interface Clock {
        long at();
        default double speed(){return 1;}
        default boolean waiting(){return false;}   // paused by the app until Korean is ready
        default boolean paused(){return false;}    // paused by the user
    }
    interface Sink {
        void draft(Cue line,String text,OnlineTranslator by,String why);
        // A reply that arrived after the scene was left. Cache only, never the current screen's clock.
        default void late(JSONObject response,OnlineTranslator by){}
    }
    static final class Result {JSONObject response;OnlineTranslator by;String failure="";boolean left;}
    private static final int GEMINI=1,HELPER=2,DRAFT=3;
    private static final class Event {int kind;OnlineTranslator api;JSONObject json;String[] ko;List<Cue> group;String why;}

    static JSONObject run(OnlineTranslator gem,JSONObject body,List<Cue> lines,LongSupplier clock,BooleanSupplier stop,
                          BiConsumer<Cue,String> publish,TextTranslator local)throws Exception{
        return route(gem,body,lines,c->"ja",clock==null?null:clock::getAsLong,stop,(c,text,by,why)->publish.accept(c,text),local).response;
    }

    private static void ask(ExecutorService pool,OnlineTranslator owner,JSONObject body,BlockingQueue<Event> events,
                            boolean[] left,Sink sink,boolean slot){
        OnlineTranslator api=owner.fork();
        pool.execute(()->{
            Event e=new Event();e.kind=slot?GEMINI:HELPER;e.api=api;
            try{e.json=api.sceneBatch(body);}finally{
                if(slot)open.release();
                owner.absorb(api);
                boolean gone;
                synchronized(left){gone=left[0];if(!gone)events.add(e);}
                if(gone&&e.json!=null)sink.late(e.json,api);
            }
        });
    }
    static JSONObject subset(JSONObject body,Collection<Cue> keep)throws JSONException{
        Set<Long> ids=new HashSet<>();for(Cue c:keep)ids.add(c.a);
        JSONArray all=body.getJSONArray("lines"),some=new JSONArray();
        for(int i=0;i<all.length();i++)if(ids.contains(all.getJSONObject(i).optLong("id")))some.put(all.getJSONObject(i));
        JSONObject out=new JSONObject(body.toString());return out.put("lines",some);
    }

    static Result route(OnlineTranslator gem,JSONObject body,List<Cue> lines,Function<Cue,String> lang,Clock clock,BooleanSupplier stop,
                        Sink sink,TextTranslator local)throws Exception{
        Result result=new Result();
        BlockingQueue<Event> events=new LinkedBlockingQueue<>();
        boolean[] left={false};
        ArrayList<Cue> waiting=new ArrayList<>(lines);waiting.sort(Comparator.comparingLong(c->c.a));
        Deque<OnlineTranslator> spare=new ArrayDeque<>(gem.helpers);
        long begin=Tick.ms(),retryAt=0,last=0;int tries=0,helping=0;
        for(Cue c:lines)last=Math.max(last,c.a);
        gem.seenLines+=lines.size();
        boolean asking=false,drafting=false;String failure="";
        Event e=null;
        try{
            while(!stop.getAsBoolean()){
                long now=Tick.ms(),at=clock==null?0:clock.at();
                double speed=clock==null?1:Math.max(.5,clock.speed());
                if(e==null)e=events.poll();
                if(e!=null&&e.kind==GEMINI){
                    asking=false;
                    if(e.json!=null){result.response=e.json;result.by=e.api;return result;}
                    failure=result.failure=e.api.last;
                    long ahead=waiting.isEmpty()||clock==null?6000:Math.max(0,(long)((waiting.get(0).a-at)/speed));
                    if(temporary(failure)&&tries<(clock==null?3:8)&&!waiting.isEmpty())
                        retryAt=now+Math.max(gem.cooldown(),Math.max(2000,Math.min(15000,ahead/3)));
                }else if(e!=null&&e.kind==HELPER){
                    helping--;
                    if(e.json!=null&&!asking){result.response=e.json;result.by=e.api;return result;}
                    if(e.json!=null){
                        // Gemini is still working: show the helper's lines now and let Gemini confirm them.
                        Map<Long,String> ready=OnlineTranslator.accept(e.json,body.getJSONArray("lines"));
                        for(Cue c:new ArrayList<>(waiting))if(ready.containsKey(c.a)){waiting.remove(c);sink.draft(c,ready.get(c.a),e.api,gem.providerName()+" 지연");}
                    }
                }else if(e!=null){
                    drafting=false;List<Cue> rest=new ArrayList<>();
                    for(int i=0;i<e.group.size();i++){
                        String text=e.ko==null?null:e.ko[i];
                        if(text==null||text.trim().isEmpty())rest.add(e.group.get(i));
                        else sink.draft(e.group.get(i),text,e.api,e.why);
                    }
                    device(rest,lang,local,sink,e.why,stop);
                }
                if(e!=null){e=null;continue;}

                // Lines that already left the screen are still worth caching, not worth a paid draft.
                if(clock!=null)waiting.removeIf(c->c.b<=at);
                Cue head=waiting.isEmpty()?null:waiting.get(0);
                long until=head==null?Long.MAX_VALUE:(long)((head.a-at)/speed);
                boolean pausedByUser=clock!=null&&clock.paused(),gate=clock!=null&&clock.waiting();

                if(!asking&&(tries==0||retryAt>0&&now>=retryAt&&head!=null)){
                    // Stay below the free per-minute limit while there is time to spare.
                    boolean spaced=gem.sentAt!=0&&now-gem.sentAt<(gem.provider==5?GROQ_SPACING:SPACING)&&(clock==null?gem.limited:until>15000&&head!=null);
                    if(!spaced&&open.tryAcquire()){
                        gem.sentAt=now;asking=true;retryAt=0;if(tries++>0)gem.retries++;
                        ask(requests,gem,body,events,left,sink,true);
                    }
                }
                if(head==null&&tries>0&&!asking&&!drafting&&helping==0)break;
                boolean failed=tries>0&&!asking,over=failed&&retryAt==0;
                // Another consented AI service answers in the same scene format, so its reply keeps context and tone.
                if(!spare.isEmpty()&&helping==0&&head!=null&&(failed||asking&&clock!=null&&!pausedByUser&&now-begin>=GRACE&&until<=HEDGE)){
                    OnlineTranslator next=spare.remove();
                    if(!next.blocked()){helping++;ask(helpers,next,subset(body,waiting),events,left,sink,false);}
                    continue;
                }
                if(over&&helping==0&&!drafting){
                    if(head==null)break;
                    if(clock==null||!"daily".equals(failure)&&!temporary(failure)||temporary(failure)&&tries>=8){
                        // Nothing online is left for these lines. Batch keeps its consented 429/503/daily hand-off.
                        boolean paid=gem.peer!=null&&(clock==null?failure.matches("daily|http_429|http_503"):allowDeep(failure,due(0,-until)));
                        if(!paid){device(new ArrayList<>(waiting),lang,local,sink,gem.problem(failure),stop);break;}
                    }
                }
                if(head!=null&&!drafting&&!pausedByUser){
                    boolean daily="daily".equals(failure);
                    boolean spend=gem.peer!=null&&(!failed||clock==null||allowDeep(failure,true))&&(clock==null||daily||gem.affordable(1));
                    // The device model is free, so a known failure need not wait for the last second.
                    long near=gate?5000:helping>0?700:failed&&!spend?6000:1500;
                    boolean all=over&&helping==0&&(clock==null||daily&&until<=HORIZON);
                    boolean soon=until<=near&&(failed||now-begin>=(gate?HOLD:GRACE));
                    if(all||soon){
                        boolean paid=spend;
                        String code=lang.apply(head);List<Cue> group=new ArrayList<>();
                        for(Cue c:waiting)if(group.size()<50&&(!paid||clock==null||daily||gem.affordable(group.size()+1))&&(all&&clock==null||(c.a-at)/speed<=(all?HORIZON:near))&&(!paid||code.equals(lang.apply(c))))group.add(c);
                        String why=failed?gem.problem(failure):"표시 임박";
                        if(!events.isEmpty())continue;
                        waiting.removeAll(group);
                        if(paid){gem.paidLines+=group.size();gem.paidRun+=group.size();drafting=true;draft(gem.peer,code,group,body,events,left,why);}
                        else device(group,lang,local,sink,why,stop);
                        continue;
                    }
                }
                // Every line on screen has a draft. Do not hold the next scene for a slow confirmation.
                if(clock!=null&&asking&&waiting.isEmpty()&&!drafting&&at>=last-Math.round(8000*speed)&&open.availablePermits()>=2){result.left=true;break;}
                e=Tick.poll(events,50);
            }
        }finally{
            synchronized(left){left[0]=true;}
            for(Event x;(x=events.poll())!=null;)if(x.json!=null&&x.json!=result.response)sink.late(x.json,x.api);
        }
        return result;
    }
    private static void draft(OnlineTranslator deep,String code,List<Cue> group,JSONObject body,BlockingQueue<Event> events,boolean[] left,String why){
        Event e=new Event();e.kind=DRAFT;e.api=deep;e.group=group;e.why=why;
        List<String> src=new ArrayList<>();for(Cue c:group)src.add(Lang.input(code,c.text));
        JSONArray before=body.optJSONArray("before");
        String ctx=context(before==null?new JSONArray():before);
        drafts.execute(()->{
            boolean gone;synchronized(left){gone=left[0];}
            // The scene may have been answered or left while this waited for its turn.
            try{if(!gone)e.ko=deep.batch(code,src,ctx);}finally{events.add(e);}
        });
    }
    private static void device(List<Cue> group,Function<Cue,String> lang,TextTranslator local,Sink sink,String why,BooleanSupplier stop){
        if(local==null||group.isEmpty())return;
        for(Cue c:group){
            if(stop.getAsBoolean())return;
            // The bundled device model reads Japanese only.
            if(!"ja".equals(lang.apply(c)))continue;
            try{
                String text=local.translate("ja",Lang.input("ja",c.text));
                if(text!=null&&!text.trim().isEmpty())sink.draft(c,text,null,why);
            }catch(Exception ignored){}
        }
    }
}
