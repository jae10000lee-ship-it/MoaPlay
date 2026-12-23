package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
/** Follows the order the user chose: each service takes over only when the ones above it are late, failed or
 *  out of quota. The device model is a place in that order, not a service: above an AI it shows its text at once
 *  and the AI replaces it, below it only fills what no AI could answer in time. */
final class ChainRouter {
    static final int DEVICE=-1;
    static final int[] KNOWN={5,3,1,2,4,DEVICE};
    static final int NEAR=1500,GATE=5000,TIGHT=6000;
    static String name(int n){return n==DEVICE?"기기":OnlineTranslator.NAMES[n];}
    /** "5,3,1,-1": enabled places from first to last. Unknown and repeated entries are dropped. */
    static List<Integer> parse(String s){
        List<Integer> out=new ArrayList<>();
        for(String x:s.split(","))for(int n:KNOWN)if(x.trim().equals(""+n)&&!out.contains(n))out.add(n);
        return out;
    }
    static String write(List<Integer> order){
        StringJoiner s=new StringJoiner(",");for(int n:order)s.add(""+n);return s.toString();
    }
    static String label(List<Integer> order){
        StringJoiner s=new StringJoiner(" → ");for(int n:order)s.add(name(n));return s.toString();
    }

    private static final class Step {
        final OnlineTranslator api;final int index;
        final boolean capped;          // DeepL below another service buys only what the others missed
        boolean asking,answered,dead;int tries;long retryAt;String failure="";JSONObject json;
        final Set<Long> flight=new HashSet<>();
        Step(OnlineTranslator a,int i){api=a;index=i;capped=a.provider<2&&i>0;}
    }
    private static final class Event {Step step;OnlineTranslator by;JSONObject json;}

    static DeadlineRouter.Result route(OnlineTranslator main,JSONObject body,List<Cue> lines,Function<Cue,String> lang,
            DeadlineRouter.Clock clock,BooleanSupplier stop,DeadlineRouter.Sink sink,TextTranslator local)throws Exception{
        DeadlineRouter.Result result=new DeadlineRouter.Result();
        List<Step> steps=new ArrayList<>();
        for(OnlineTranslator t:main.chain)steps.add(new Step(t,steps.size()));
        int deviceAt=main.deviceAt;                       // online services above the device model, -1 when it is off
        BlockingQueue<Event> events=new LinkedBlockingQueue<>();
        int[] left={Integer.MAX_VALUE,0};              // lowest place still worth keeping, and whether the scene was left
        List<Cue> all=new ArrayList<>(lines);all.sort(Comparator.comparingLong(c->c.a));
        Map<Long,Integer> rank=new HashMap<>();           // which place the text on screen came from
        Set<Long> silent=new HashSet<>();                 // the device model had nothing for these
        final int own=1000;                               // any AI may replace the device model's text
        long begin=Tick.ms(),lastStart=begin,last=all.isEmpty()?0:all.get(all.size()-1).a;
        boolean asked=false;
        main.seenLines+=lines.size();
        try{
            while(!stop.getAsBoolean()){
                long now=Tick.ms(),at=clock==null?0:clock.at();
                double speed=clock==null?1:Math.max(.5,clock.speed());
                boolean halted=clock!=null&&clock.paused(),gate=clock!=null&&clock.waiting();
                Event e=events.poll();
                if(e!=null){
                    Step s=e.step;s.asking=false;s.flight.clear();
                    Map<Long,String> ko=e.json==null?Collections.emptyMap():OnlineTranslator.accept(e.json,body.getJSONArray("lines"));
                    if(ko.isEmpty()){
                        s.failure="ok".equals(e.by.last)?"parse":e.by.last;
                        if(result.failure.isEmpty()||s.index==0)result.failure=s.failure;
                        if(s.capped||!DeadlineRouter.temporary(s.failure)||s.tries>=8)s.dead=true;
                        else s.retryAt=now+Math.max(s.api.cooldown(),2000);
                        continue;
                    }
                    s.failure="";s.retryAt=0;s.json=e.json;
                    if(!s.capped){
                        s.answered=true;
                        if(higher(steps,s)==null){finish(result,s,rank);left[0]=s.index;return result;}
                    }
                    Step above=higher(steps,s);
                    for(Cue c:all)if(ko.containsKey(c.a)&&rank.getOrDefault(c.a,own+1)>s.index){
                        rank.put(c.a,s.index);
                        sink.draft(c,ko.get(c.a),s.api,above!=null?"표시 임박":why(steps,s));
                    }
                    continue;
                }
                boolean asking=false;Step best=null;
                for(Step s:steps){asking|=s.asking;if(s.answered&&best==null)best=s;}
                // A lower service answered first and everything above it has now failed.
                if(best!=null&&higher(steps,best)==null){finish(result,best,rank);left[0]=best.index;return result;}

                // Lines still worth asking an AI for. A device text already on screen is never swapped under the viewer.
                List<Cue> need=new ArrayList<>(),bare=new ArrayList<>();
                Set<Long> flight=new HashSet<>();for(Step s:steps)flight.addAll(s.flight);
                for(Cue c:all){
                    int r=rank.getOrDefault(c.a,own+1);
                    if(clock!=null&&(r==own?c.a<=at:c.b<=at))continue;
                    if(r>own)bare.add(c);
                    if(r>=own&&!flight.contains(c.a))need.add(c);
                }
                Cue head=need.isEmpty()?null:need.get(0);
                long until=until(head,at,speed,clock);
                Step next=null,again=null;
                for(Step s:steps){
                    if(s.capped&&!s.dead&&!s.asking&&head!=null&&!main.share(1))continue;   // its share is used up
                    if(s.dead||s.answered||!s.capped&&s.tries>0){if(again==null&&!s.dead&&!s.asking&&s.retryAt>0)again=s;continue;}
                    if(!s.asking)next=s;
                    break;
                }
                // Stay below the free per-minute limit while there is time to spare.
                boolean near=!halted&&head!=null&&(!gate||now-begin>=DeadlineRouter.HOLD);
                if(!asking){
                    long wait=again==null?0:Math.max(0,again.retryAt-now);
                    boolean patient=again!=null&&(head==null||until>wait+4000);
                    if(next!=null&&!next.capped){
                        if(!asked||head!=null){if(ask(main,next,asked?subset(body,need):body,events,left,sink,now,until,clock)){asked=true;lastStart=now;}}
                        else break;
                    }else if(head==null){
                        if(asked&&(bare.isEmpty()||again==null&&next==null&&!usable(bare,silent,lang,local,deviceAt)))break;
                    }else if(patient||next==null&&again!=null){
                        if(wait==0&&ask(main,again,subset(body,need),events,left,sink,now,until,clock)){lastStart=now;main.retries++;}
                    }else if(next!=null){
                        // Everything above failed for good: buy what the share allows. Otherwise only what cannot wait.
                        long window=again==null?Long.MAX_VALUE:Math.max(TIGHT,wait+4000);
                        if(buy(main,next,body,need,window,at,speed,clock,lang,events,left,sink))lastStart=now;
                    }else if(!usable(bare,silent,lang,local,deviceAt))break;
                }else if(near&&next!=null&&now-lastStart>=DeadlineRouter.GRACE){
                    long reach=next.capped?gate?GATE:NEAR:gate?GATE:DeadlineRouter.HEDGE;
                    if(until<=reach){
                        if(!next.capped){if(ask(main,next,subset(body,need),events,left,sink,now,until,clock))lastStart=now;}
                        else if(buy(main,next,body,need,reach,at,speed,clock,lang,events,left,sink))lastStart=now;
                    }
                }
                // The device model runs on this thread, one line at a time, so an AI reply is never kept waiting.
                if(deviceAt>=0&&local!=null&&!bare.isEmpty()){
                    boolean open=false,retry=false;
                    for(Step s:steps)if(s.index<deviceAt){
                        if(s.asking||!s.dead&&!s.answered&&(s.tries==0&&!s.capped||s.capped&&main.share(1)))open=true;
                        if(!s.dead&&s.retryAt>0)retry=true;
                    }
                    Cue c=null;for(Cue x:bare)if(c==null&&!silent.contains(x.a)&&"ja".equals(lang.apply(x)))c=x;
                    long due=until(c,at,speed,clock);
                    boolean soon=!halted&&(!gate||now-begin>=DeadlineRouter.HOLD);
                    if(c!=null&&(!open&&!retry||soon&&(!open?due<=TIGHT:due<=(gate?GATE:flight.contains(c.a)?700:NEAR)&&now-begin>=DeadlineRouter.GRACE))){
                        String text=null;
                        try{text=local.translate("ja",Lang.input("ja",c.text));}catch(Exception ignored){}
                        if(text==null||text.trim().isEmpty())silent.add(c.a);
                        else{rank.put(c.a,own);sink.draft(c,text,null,deviceAt==0?"먼저 표시":open?"표시 임박":why(steps,null));}
                        continue;
                    }
                }
                if(clock!=null&&asking&&bare.isEmpty()&&at>=last-Math.round(8000*speed)&&DeadlineRouter.open.availablePermits()>=2){result.left=true;break;}
                Event got=Tick.poll(events,50);if(got!=null)events.add(got);
            }
        }finally{
            synchronized(left){left[1]=1;}
            for(Event x;(x=events.poll())!=null;)if(x.json!=null&&x.step.index<left[0])sink.late(x.json,x.by);
        }
        return result;
    }
    private static long until(Cue c,long at,double speed,DeadlineRouter.Clock clock){
        return c==null||clock==null?Long.MAX_VALUE/4:(long)((c.a-at)/speed);
    }
    /** A service above this one that may still answer the request it was sent. */
    private static Step higher(List<Step> steps,Step s){
        for(Step x:steps)if(x.index<s.index&&x.asking&&!x.capped)return x;
        return null;
    }
    private static String why(List<Step> steps,Step below){
        for(Step s:steps)if((below==null||s.index<below.index)&&!s.failure.isEmpty())return s.api.providerName()+" "+s.api.problem(s.failure);
        return "표시 임박";
    }
    private static boolean usable(List<Cue> bare,Set<Long> silent,Function<Cue,String> lang,TextTranslator local,int deviceAt){
        if(deviceAt<0||local==null)return false;
        for(Cue c:bare)if(!silent.contains(c.a)&&"ja".equals(lang.apply(c)))return true;
        return false;
    }
    /** Keeps the lines a service higher in the order has already translated. */
    private static void finish(DeadlineRouter.Result r,Step s,Map<Long,Integer> rank)throws JSONException{
        JSONArray in=s.json.getJSONArray("lines"),out=new JSONArray();
        for(int i=0;i<in.length();i++){
            JSONObject o=in.optJSONObject(i);
            if(o!=null&&rank.getOrDefault(o.optLong("id",-1),Integer.MAX_VALUE)>=s.index)out.put(o);
        }
        r.response=new JSONObject(s.json.toString()).put("lines",out);r.by=s.api;
    }
    private static JSONObject subset(JSONObject body,List<Cue> keep)throws JSONException{return DeadlineRouter.subset(body,keep);}
    private static boolean ask(OnlineTranslator main,Step s,JSONObject body,BlockingQueue<Event> events,int[] left,
            DeadlineRouter.Sink sink,long now,long until,DeadlineRouter.Clock clock){
        int gap=s.api.provider==5?DeadlineRouter.GROQ_SPACING:s.api.provider==3?DeadlineRouter.SPACING:0;
        if(s.api.sentAt!=0&&now-s.api.sentAt<gap&&(clock==null?s.api.limited:until>15000&&until<Long.MAX_VALUE/8))return false;
        boolean slot=s.index==0;
        if(slot&&!DeadlineRouter.open.tryAcquire())return false;
        s.api.sentAt=now;s.tries++;s.asking=true;s.retryAt=0;
        send(slot?DeadlineRouter.requests:DeadlineRouter.helpers,s,body,events,left,sink,slot);
        return true;
    }
    private static boolean buy(OnlineTranslator main,Step s,JSONObject body,List<Cue> need,long window,long at,double speed,
            DeadlineRouter.Clock clock,Function<Cue,String> lang,BlockingQueue<Event> events,int[] left,DeadlineRouter.Sink sink)throws JSONException{
        List<Cue> group=new ArrayList<>();
        for(Cue c:need)if(group.size()<50&&until(c,at,speed,clock)<=window&&main.share(group.size()+1))group.add(c);
        if(group.isEmpty())return false;
        main.paidLines+=group.size();s.tries++;s.asking=true;for(Cue c:group)s.flight.add(c.a);
        send(DeadlineRouter.drafts,s,subset(body,group),events,left,sink,false);
        return true;
    }
    private static void send(ExecutorService pool,Step s,JSONObject body,BlockingQueue<Event> events,int[] left,DeadlineRouter.Sink sink,boolean slot){
        OnlineTranslator api=s.api.fork();api.once=s.api.provider<2;
        pool.execute(()->{
            Event e=new Event();e.step=s;e.by=api;
            boolean gone;synchronized(left){gone=left[1]==1;}
            try{if(!gone||!s.capped)e.json=api.provider<2?sentences(api,body):api.sceneBatch(body);}
            catch(RuntimeException x){api.last="parse";}
            finally{
                if(slot)DeadlineRouter.open.release();
                s.api.absorb(api);
                synchronized(left){gone=left[1]==1;if(!gone)events.add(e);}
                // Never let a lower place overwrite the answer that was kept.
                if(gone&&e.json!=null&&s.index<left[0])sink.late(e.json,api);
            }
        });
    }
    /** DeepL and Google take plain sentences of one language. Their answer is put into the scene format. */
    static JSONObject sentences(OnlineTranslator api,JSONObject body){
        try{
            JSONArray in=body.getJSONArray("lines"),out=new JSONArray(),before=body.optJSONArray("before");
            Map<String,List<JSONObject>> groups=new LinkedHashMap<>();
            for(int i=0;i<in.length();i++){
                JSONObject o=in.getJSONObject(i);
                groups.computeIfAbsent(o.has("ja")?"ja":o.optString("lang","ja"),k->new ArrayList<>()).add(o);
            }
            String ctx=DeadlineRouter.context(before==null?new JSONArray():before);
            for(Map.Entry<String,List<JSONObject>> g:groups.entrySet()){
                List<String> src=new ArrayList<>();for(JSONObject o:g.getValue())src.add(o.optString("ja",o.optString("src")));
                String[] ko=api.batch(g.getKey(),src,"ja".equals(g.getKey())?ctx:"");
                if(ko==null)continue;
                for(int i=0;i<ko.length;i++)out.put(new JSONObject().put("id",g.getValue().get(i).getLong("id")).put("ko",ko[i]));
            }
            return out.length()==0?null:new JSONObject().put("lines",out);
        }catch(JSONException e){api.last="parse";return null;}
    }
}
