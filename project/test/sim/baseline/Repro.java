package kr.moa.cine;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
/** Shows the reported defects on untouched 1.9.9 sources. usage: sim.sh repro */
public class Repro {
    static AtomicInteger gemini=new AtomicInteger(),deep=new AtomicInteger();static int code;static boolean day;static long delay=10;
    static List<String> sent=Collections.synchronizedList(new ArrayList<>());
    static OnlineTranslator api(int p){
        Map<String,String> m=new java.util.concurrent.ConcurrentHashMap<>();
        OnlineTranslator t=new OnlineTranslator(p,p==1?"mock:fx":"mock","",0,Collections.emptyMap(),()->false);
        t.store=new OnlineTranslator.Store(){public String get(String k){return m.getOrDefault(k,"");}public void put(String k,String v){m.put(k,v);}};
        if(p==3)t.catalog=Collections.singleton(OnlineTranslator.PREFERRED[0]);
        t.transport=p==1?new OnlineTranslator.Transport(){
            public String get(String u,String k,int ms){return "{character_limit:1000000,character_count:100000}";}
            public String post(String u,String k,String b,int ms)throws Exception{
                deep.incrementAndGet();JSONArray in=new JSONObject(b).getJSONArray("text"),out=new JSONArray();
                for(int i=0;i<in.length();i++){sent.add(in.getString(i));out.put(new JSONObject().put("text","딥엘"));}
                return new JSONObject().put("translations",out).toString();
            }
        }:(u,k,b,ms)->{
            gemini.incrementAndGet();
            if(code!=0){OnlineTranslator.HttpStatus e=new OnlineTranslator.HttpStatus(code);
                e.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateRequestsPerMinutePerProjectPerModel-FreeTier'}]}]}"));throw e;}
            if(delay>ms){Tick.sleep(ms);throw new java.net.SocketTimeoutException();}Tick.sleep(delay);JSONArray in=new JSONObject(new JSONObject(b).getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")).getJSONArray("lines"),out=new JSONArray();
            for(int i=0;i<in.length();i++)out.put(new JSONObject().put("id",in.getJSONObject(i).getLong("id")).put("ko","제미"));
            return LiveSim.answer(new JSONObject().put("lines",out).toString());
        };
        return t;
    }
    static ArrayList<Cue> lines(long from,int n){ArrayList<Cue> r=new ArrayList<>();for(int i=0;i<n;i++)r.add(new Cue(from+i*3000,from+i*3000+2500,"大事な台詞その"+from+"の"+i+"番目です"));return r;}
    static Scenes open(long at,boolean[] retired){
        SegmentCache c=new SegmentCache("f"+System.nanoTime(),0);OnlineTranslator g=api(3);g.peer=api(1);
        CaptionTranslator tr=new CaptionTranslator("ko",v->{},()->false,null,null);tr.online=g;tr.memory=c;tr.live=true;tr.partial=(a,b)->{};
        Scenes s=Scenes.open(c,tr,0);s.clock=()->at;s.retired=()->retired[0];gemini.set(0);deep.set(0);sent.clear();return s;
    }
    static void say(String what,Object actual,boolean defect){System.out.println((defect?"재현됨    ":"재현 안 됨 ")+what+" → "+actual);}
    public static void main(String[] a)throws Exception{
        Class.forName("org.sqlite.JDBC");Tick.rate=8;SQLiteDatabase d=new SQLiteDatabase();SegmentCache.schema(d);SegmentCache.db=d;boolean[] no={false};
        OnlineTranslator.HttpStatus h=new OnlineTranslator.HttpStatus(429);
        h.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateContentInputTokens-FreeTier'}]}]}"));
        say("기간이 없는 FreeTier 한도를 하루 한도로 처리해 내일까지 차단","daily="+h.daily,h.daily);
        code=429;Scenes s=open(0,no);
        for(int i=0;i<3;i++)s.translate(new SceneBuilder.Scene(40000+i*20000,58000+i*20000,lines(40000+i*20000,5),Collections.emptyList()),new ArrayList<>());
        say("분당 429 한 번에 40초 뒤 장면들까지 DeepL 전송","15줄 중 "+sent.size()+"줄",sent.size()>0);code=0;
        delay=4000;s=open(100000,no);s.translate(new SceneBuilder.Scene(80000,92000,lines(80000,4),Collections.emptyList()),new ArrayList<>());
        say("이미 화면에서 지나간 대사를 DeepL에 전송",sent.size()+"줄",sent.size()>0);delay=10;
        OnlineTranslator g=api(3);g.peer=api(1);g.peer.batch(Collections.singletonList("確認"),"");
        say("Gemini만 일해도 상태줄에 DeepL 문구 고정","'"+g.notice()+"'",g.notice().contains("DeepL"));
        SegmentCache c=new SegmentCache("m",0);c.put(0,900,"もういい","이제 됐어","S1","Gemini",2);
        say("짧은 'もういい' 번역을 다른 장면에 재사용",c.recall("もういい"),c.recall("もういい")!=null);
        say("다른 오디오 트랙의 번역을 재사용",new SegmentCache("m",1).recall("もういい"),new SegmentCache("m",1).recall("もういい")!=null);
        for(long wait:new long[]{5000,25000}){
            boolean[] stop={false};long[] at={0};delay=wait;s=open(0,stop);
            Thread t=new Thread(()->{try{Tick.sleep(800);}catch(Exception e){}at[0]=Tick.ms();stop[0]=true;});t.start();
            long done=s.feed(lines(30000,20),92000,3600000,false,0),held=Tick.ms()-at[0];
            int raw=0;for(Cue row:s.cache.range(0,92000))if(!row.text.matches("(?s).*[가-힣].*"))raw++;
            say("탐색한 뒤에도 옛 작업이 새 작업을 막음(Gemini "+wait/1000+"초)",held/1000.+"초",held>1000);
            say("탐색으로 끊긴 장면을 번역 완료로 저장(Gemini "+wait/1000+"초)",done/1000+"초까지 완료 표시, 그중 원문 "+raw+"줄",raw>0);
        }
        System.exit(0);
    }
}
