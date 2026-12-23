package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import org.json.*;
import static kr.moa.cine.Subs.*;

/** Host simulation only: real SceneBuilder, Scenes, DeadlineRouter, OnlineTranslator and SegmentCache SQL,
 *  with a mock network, a paced ASR and a 180 ms player loop sharing Tick's virtual clock. */
public class LiveSim {
    // scenario
    long first=0,gemMs=3000,deepMs=800,step=4500,length=3600000;double asr=.3,rate=1;int count=800,rpm=0,rpd=0;
    boolean sync=true,dual=true,local=true,charging=false;int gemCode=0;long failFrom=0,failTo=Long.MAX_VALUE;long seekAt=-1,seekTo;
    long asrStart=2500;int assist=0;String lang="ja";long remaining=1000000;boolean drop17,scenes;
    // state shared with the adapters
    volatile double position;volatile boolean playing=true,waiting;volatile long until,heard;
    final ConcurrentSkipListMap<Long,String> ko=new ConcurrentSkipListMap<>();
    SegmentCache cache;CaptionTranslator tr;OnlineTranslator gem;
    long pauses,pausedMs,firstKo=-1;double lastPause;
    // measurements
    final LongAdder gemReq=new LongAdder(),gem429=new LongAdder(),deepReq=new LongAdder(),deepChars=new LongAdder(),assistReq=new LongAdder();
    final Set<String> deepLines=ConcurrentHashMap.newKeySet(),gemTwice=ConcurrentHashMap.newKeySet();
    final Map<String,Integer> deepDup=new ConcurrentHashMap<>();
    final LongAdder deepPast=new LongAdder(),deepFar=new LongAdder();
    final Deque<Long> recent=new ArrayDeque<>();
    long wallStart;double originalMs;long[] shown;boolean[] passed;String[] by;
    volatile Session session;final ExecutorService queue=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r);t.setDaemon(true);return t;});
    long seekWall=-1,seekReady=-1;

    static String text(int i){return "それは第"+i+"話の大事な台詞ですね";}
    static int id(String s){return Integer.parseInt(s.replaceAll("[^0-9]",""));}
    // scenes=true adds a 2.6 s pause after every fourth line, the same 800 lines in 60 minutes
    long start(int i){return scenes?first+i*(step-650)+i/4*2600L:first+i*step;}
    int at(long p){int lo=0,hi=count-1,r=-1;while(lo<=hi){int m=(lo+hi)/2;if(start(m)<=p){r=m;lo=m+1;}else hi=m-1;}return r;}

    synchronized boolean limited(){
        long t=Tick.ms();while(!recent.isEmpty()&&t-recent.peek()>60000)recent.remove();
        if(rpm>0&&recent.size()>=rpm)return true;recent.add(t);return false;
    }
    static String answer(String text)throws Exception{
        return new JSONObject().put("candidates",new JSONArray().put(new JSONObject().put("content",OnlineTranslator.parts(text)))).toString();
    }
    String gemini(String url,String key,String body,int ms)throws Exception{
        gemReq.increment();long now=Tick.ms()-wallStart;
        boolean down=now>=failFrom&&now<failTo;
        if(limited()||rpd>0&&gemReq.sum()>rpd||gemCode==429&&down){
            gem429.increment();Tick.sleep(120);OnlineTranslator.HttpStatus e=new OnlineTranslator.HttpStatus(429);
            boolean day=rpd>0&&gemReq.sum()>rpd;
            e.parse(null,new JSONObject("{message:'You exceeded your current quota',details:[{violations:[{quotaId:'GenerateRequestsPer"+(day?"Day":"Minute")+"PerProjectPerModel-FreeTier'}]},{'@type':'type.googleapis.com/google.rpc.RetryInfo',retryDelay:'20s'}]}"));
            throw e;
        }
        if(gemCode!=0&&down){Tick.sleep(200);throw new OnlineTranslator.HttpStatus(gemCode);}
        if(gemMs>ms){Tick.sleep(ms);throw new java.net.SocketTimeoutException();}
        Tick.sleep(gemMs);
        JSONArray parts=new JSONObject(body).getJSONArray("contents").getJSONObject(0).getJSONArray("parts");
        return answer(lines(new JSONObject(parts.getJSONObject(0).getString("text")).getJSONArray("lines"),"제미"));
    }
    String lines(JSONArray in,String tag)throws Exception{
        JSONArray out=new JSONArray();
        for(int i=0;i<in.length();i++){JSONObject o=in.getJSONObject(i);if(drop17&&i>=17)continue;
            out.put(new JSONObject().put("id",o.getLong("id")).put("ko",tag+" 번역문 "+id(o.optString("ja",o.optString("src")))));}
        return new JSONObject().put("lines",out).toString();
    }
    final OnlineTranslator.Transport deep=new OnlineTranslator.Transport(){
        public String get(String u,String k,int ms){return "{character_limit:"+(1000000+1)+",character_count:"+(1000001-remaining)+"}";}
        public String post(String u,String k,String b,int ms)throws Exception{
            deepReq.increment();JSONArray in=new JSONObject(b).getJSONArray("text"),out=new JSONArray();
            for(int i=0;i<in.length();i++){
                String s=in.getString(i);int n=id(s);deepChars.add(s.codePointCount(0,s.length()));deepLines.add(s);deepDup.merge(s,1,Integer::sum);
                if(start(n)+3400<=position)deepPast.increment();
                if(start(n)-position>20000)deepFar.increment();
                out.put(new JSONObject().put("text","딥엘 번역문 "+n));
            }
            Tick.sleep(deepMs);return new JSONObject().put("translations",out).toString();
        }
    };
    final Map<String,String> store=new ConcurrentHashMap<>();
    OnlineTranslator api(int p){
        OnlineTranslator t=new OnlineTranslator(p,p==1?"mock:fx":"mock","",0,Collections.emptyMap(),()->false);
        t.store=new OnlineTranslator.Store(){public String get(String k){return store.getOrDefault(k,"");}public void put(String k,String v){store.put(k,v);}};
        if(p==3){t.transport=this::gemini;t.catalog=Collections.singleton(OnlineTranslator.PREFERRED[0]);}else if(p==1)t.transport=deep;
        else t.transport=(u,k,b,ms)->{assistReq.increment();Tick.sleep(1500);
            String user=new JSONObject(b).getJSONArray("messages").getJSONObject(1).getString("content");
            return new JSONObject().put("choices",new JSONArray().put(new JSONObject().put("message",new JSONObject().put("content",lines(new JSONObject(user).getJSONArray("lines"),"보조"))))).toString();};
        return t;
    }
    final TextTranslator onnx=new TextTranslator(){
        public String translate(String l,String s)throws Exception{Tick.sleep(150);return "기기 번역문 "+id(s);}
        public void close(){}
    };
    void show(List<Cue> rows){for(Cue c:rows)if(c.text.matches("(?s).*[가-힣].*"))ko.put(c.a,c.text);}

    /** One Live job. ASR thread decodes 3.5 s windows and the ordered reader owns translation, as Engine.Relay does. */
    class Session implements Runnable {
        final long from;volatile boolean retired;long resume;final Flow flow;
        Session(long f){from=f;flow=new Flow(LiveSim.this,this);}
        void retire(){retired=true;}
        public void run(){
            if(retired)return;
            List<long[]> gaps=cache.coverage(from,length);
            resume=gaps.isEmpty()?length:gaps.get(0)[0];
            ArrayList<Cue> cached=cache.range(0,Long.MAX_VALUE);show(cached);flow.cached(resume);
            if(gaps.isEmpty())return;
            flow.open(resume);
            ExecutorService reader=Executors.newSingleThreadExecutor();
            try{
                Tick.sleep(asrStart);
                double done=Tick.ms();
                int next=0;while(next<count&&start(next)+3400<=resume)next++;
                for(long t=resume;t<length&&!retired;){
                    // captions.cpp cuts at a quiet point, so a window ends just after a line
                    long end=Math.min(length,next<count&&start(next)-t<4000?start(next)+3400+200:t+3500);done+=(end-t)*asr;
                    double sleep=done-Tick.ms();if(sleep>1)Tick.sleep((long)sleep);
                    ArrayList<Cue> rows=new ArrayList<>();
                    while(next<count&&start(next)+3400<=end){rows.add(new Cue(start(next),start(next)+3400,text(next)));next++;}
                    while(!retired&&end-position>=90000&&!charging&&(playing||waiting))Tick.sleep(200);
                    done=Math.max(done,Tick.ms());
                    if(retired)break;
                    flow.preview(new ArrayList<>(rows),end);
                    final long edge=end;reader.submit(()->{try{flow.progress(rows,edge);}catch(Throwable e){e.printStackTrace();}});t=end;
                }
            }catch(InterruptedException ignored){}
            reader.shutdown();try{reader.awaitTermination(1,TimeUnit.HOURS);}catch(InterruptedException ignored){}
        }
    }
    void launch(long at){Session old=session;if(old!=null)old.retire();session=new Session(at);until=at;Session s=session;queue.execute(s);}
    void pause(){if(!waiting){waiting=true;playing=false;pauses++;lastPause=Tick.ms();}}
    void resume(){if(waiting){waiting=false;playing=true;pausedMs+=Tick.ms()-lastPause;}}

    LiveSim run()throws Exception{
        SegmentCache.db=null;SQLiteDatabase d=new SQLiteDatabase();SegmentCache.schema(d);SegmentCache.db=d;cache=new SegmentCache("m",0);
        gem=api(3);if(dual)gem.peer=api(1);Flow.assist(this);
        tr=new CaptionTranslator("ko",v->{},()->false,local?onnx:null,new TextTranslator(){public String translate(String l,String s){return null;}public void close(){}});
        tr.live=true;tr.online=gem;tr.memory=cache;
        shown=new long[count];Arrays.fill(shown,-1);by=new String[count];passed=new boolean[count];
        wallStart=Tick.ms();launch(0);if(sync){Flow.begin();pause();}
        double last=Tick.ms();boolean sought=false;
        while(position<length-200){
            Tick.sleep(180);double now=Tick.ms();
            if(playing)position=Math.min(length,position+(now-last)*rate);
            double dt=(now-last)*rate;last=now;
            session.flow.tick(sync);
            long p=(long)position;int i=at(p);
            if(i>=0&&p<start(i)+3400){
                String s=ko.get(start(i));passed[i]=true;
                if(s!=null){if(shown[i]<0){shown[i]=p;by[i]=s.substring(0,2);if(firstKo<0)firstKo=(long)now-wallStart;}}
                else if(playing)originalMs+=dt;
                if(sought&&s!=null&&seekReady<0&&start(i)>=seekTo)seekReady=(long)now-seekWall;
            }
            if(seekAt>=0&&!sought&&position>=seekAt){sought=true;position=seekTo;seekWall=(long)now;session.flow.seek(seekTo);}
            if(now-wallStart>length*4)break;
        }
        session.retire();return this;
    }
    String report(){
        ArrayList<Long> lag=new ArrayList<>();int missed=0;int[] n=new int[4];int seen=0;
        for(int i=0;i<count;i++){
            if(start(i)+3400>length||!passed[i])continue;seen++;   // lines a seek jumped over were never due
            if(shown[i]<0)missed++;else{lag.add(Math.max(0,shown[i]-start(i)));n["제미".equals(by[i])?0:"딥엘".equals(by[i])?1:"보조".equals(by[i])?2:3]++;}
        }
        Collections.sort(lag);
        int k=(int)Math.ceil(seen*.95)-1;String p95=k<lag.size()?lag.get(k)+"ms":"미달(누락)";
        int dup=0;for(int v:deepDup.values())if(v>1)dup++;
        return String.format("Gemini요청=%d(429=%d) DeepL요청=%d 고유대사=%d(%.1f%%) 글자=%d 지난대사=%d 20초이상미래=%d 중복=%d 보조=%d | 화면표시 Gemini=%d DeepL=%d 보조=%d 기기=%d 누락=%d(%.1f%%) | 지연p95=%s 원문만=%.1f초 | 정지=%d회/%.1f초 첫자막=%.1f초%s",
            gemReq.sum(),gem429.sum(),deepReq.sum(),deepLines.size(),100.*deepLines.size()/count,deepChars.sum(),deepPast.sum(),deepFar.sum(),dup,assistReq.sum(),n[0],n[1],n[2],n[3],missed,100.*missed/Math.max(1,seen),p95,originalMs/1000,pauses,pausedMs/1000.,firstKo/1000.,
            seekAt>=0?" 탐색후첫자막="+seekReady/1000.+"초":"");
    }
    public static void main(String[] a)throws Exception{
        Class.forName("org.sqlite.JDBC");LiveSim s=new LiveSim();String name=a[0];Tick.rate=60;
        // Class loading would otherwise look like seconds of waiting on the fast clock.
        LiveSim warm=new LiveSim();warm.length=60000;warm.count=13;warm.asr=.1;warm.gemMs=500;warm.run();
        for(int i=1;i<a.length;i++){
            String[] kv=a[i].split("=");if(kv[0].equals("tick")){Tick.rate=Integer.parseInt(kv[1]);continue;}
            java.lang.reflect.Field f=LiveSim.class.getDeclaredField(kv[0]);
            if(f.getType()==long.class)f.setLong(s,Long.parseLong(kv[1]));else if(f.getType()==int.class)f.setInt(s,Integer.parseInt(kv[1]));
            else if(f.getType()==double.class)f.setDouble(s,Double.parseDouble(kv[1]));else if(f.getType()==String.class)f.set(s,kv[1]);
            else f.setBoolean(s,Boolean.parseBoolean(kv[1]));
        }
        s.run();System.out.println(name+" :: "+s.report());System.exit(0);
    }
}
