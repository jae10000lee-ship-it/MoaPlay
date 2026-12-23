package kr.moa.cine;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
/** One test per defect fixed after 1.9.9. Real router, scenes, cache SQL and settings; mocked network only.
 *  usage: Regress [name]. Every test also runs alone. */
public class Regress {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static class Net {
        final AtomicInteger gem=new AtomicInteger(),deep=new AtomicInteger(),help=new AtomicInteger();
        final List<String> deepLines=Collections.synchronizedList(new ArrayList<>()),bodies=Collections.synchronizedList(new ArrayList<>());
        volatile long gemMs=10,left=900000;volatile int code,helpCode;volatile String helpText="";volatile boolean day,bad,reverse;volatile int limit=99;
    }
    static class Rig implements AutoCloseable {
        final Net net=new Net();final Map<String,String> store=new java.util.concurrent.ConcurrentHashMap<>();
        volatile boolean stop,retired;volatile long at;volatile boolean paused,waiting;
        SegmentCache cache;OnlineTranslator gem;CaptionTranslator tr;Scenes scenes;
        final Map<Long,String> shown=new java.util.concurrent.ConcurrentHashMap<>();
        final List<Long> edges=Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger device=new AtomicInteger();
        Rig(boolean live)throws Exception{
            if(SegmentCache.db==null){SQLiteDatabase d=new SQLiteDatabase();SegmentCache.schema(d);SegmentCache.db=d;}
            cache=new SegmentCache("film"+System.nanoTime(),0);cache.cfg="0/0";open(live);
        }
        OnlineTranslator api(int p){
            OnlineTranslator t=new OnlineTranslator(p,p==1?"mock:fx":"mock","",0,Collections.emptyMap(),()->stop);
            t.store=new OnlineTranslator.Store(){public String get(String k){return store.getOrDefault(k,"");}public void put(String k,String v){store.put(k,v);}};
            if(p==3)t.catalog=Collections.singleton(OnlineTranslator.PREFERRED[0]);
            t.transport=p==1?new OnlineTranslator.Transport(){
                public String get(String u,String k,int ms){return "{character_limit:1000000,character_count:"+(1000000-net.left)+"}";}
                public String post(String u,String k,String b,int ms)throws Exception{
                    net.deep.incrementAndGet();net.bodies.add(b);JSONArray in=new JSONObject(b).getJSONArray("text"),out=new JSONArray();
                    for(int i=0;i<in.length();i++){net.deepLines.add(in.getString(i));out.put(new JSONObject().put("text","딥엘 "+i));}
                    return new JSONObject().put("translations",out).toString();
                }
            }:p==3?(u,k,b,ms)->{
                net.gem.incrementAndGet();net.bodies.add(b);
                if(net.code!=0){
                    Tick.sleep(20);OnlineTranslator.HttpStatus e=new OnlineTranslator.HttpStatus(net.code);
                    if(net.code==429)e.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateRequestsPer"+(net.day?"Day":"Minute")+"PerProjectPerModel-FreeTier'}]}]}"));
                    throw e;
                }
                if(net.gemMs>ms){Tick.sleep(ms);throw new java.net.SocketTimeoutException();}
                Tick.sleep(net.gemMs);
                if(net.bad)return LiveSim.answer("이 요청은 처리할 수 없습니다");
                JSONArray parts=new JSONObject(b).getJSONArray("contents").getJSONObject(0).getJSONArray("parts");
                return LiveSim.answer(reply(parts.getJSONObject(0).getString("text"),"제미"));
            }:(u,k,b,ms)->{
                net.help.incrementAndGet();net.bodies.add(b);
                if(net.helpCode!=0){OnlineTranslator.HttpStatus e=new OnlineTranslator.HttpStatus(net.helpCode);e.parse(null,new JSONObject().put("message",net.helpText));throw e;}
                String user=new JSONObject(b).getJSONArray("messages").getJSONObject(1).getString("content");
                return new JSONObject().put("choices",new JSONArray().put(new JSONObject().put("message",new JSONObject().put("content",reply(user,"보조"))))).toString();
            };
            return t;
        }
        String reply(String text,String tag)throws JSONException{
            JSONArray in=new JSONObject(text).getJSONArray("lines"),out=new JSONArray();int n=Math.min(net.limit,in.length());
            for(int j=0;j<n;j++){int i=net.reverse?n-1-j:j;out.put(new JSONObject().put("id",in.getJSONObject(i).getLong("id")).put("ko",tag+" "+in.getJSONObject(i).getLong("id")));}
            return new JSONObject().put("lines",out).toString();
        }
        void open(boolean live){
            gem=api(3);gem.peer=api(1);gem.peer.once=live;gem.batchMode=!live;
            TextTranslator onnx=new TextTranslator(){public String translate(String l,String s){device.incrementAndGet();return "기기 번역";}public void close(){}};
            tr=new CaptionTranslator("ko",v->{},()->stop,onnx,new TextTranslator(){public String translate(String l,String s){return "언어팩 "+l;}public void close(){}});
            tr.live=live;tr.online=gem;tr.memory=cache;tr.fileHash="비밀파일";
            tr.partial=(rows,edge)->{for(Cue c:rows)shown.put(c.a,c.text);if(edge!=Long.MIN_VALUE)edges.add(edge);};
            scenes=Scenes.open(cache,tr,0);scenes.retired=()->retired;
            if(live)scenes.clock=new DeadlineRouter.Clock(){
                public long at(){return at;}public boolean paused(){return paused;}public boolean waiting(){return waiting;}
            };
        }
        ArrayList<Cue> lines(long from,int n,long gap){ArrayList<Cue> r=new ArrayList<>();for(int i=0;i<n;i++)r.add(new Cue(from+i*gap,from+i*gap+gap-500,"大事な台詞その"+from+"の"+i+"番目です"));return r;}
        ArrayList<Cue> scene(ArrayList<Cue> rows,long end){ArrayList<Cue> out=new ArrayList<>();scenes.translate(new SceneBuilder.Scene(rows.get(0).a,end,rows,Collections.emptyList()),out);return out;}
        public void close(){stop=true;}
    }
    interface Test {void run()throws Exception;}
    static final Map<String,Test> TESTS=new LinkedHashMap<>();
    static {
        TESTS.put("분당 FreeTier 429는 하루 한도가 아님",()->{
            OnlineTranslator.HttpStatus m=new OnlineTranslator.HttpStatus(429),d=new OnlineTranslator.HttpStatus(429);
            m.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateRequestsPerMinutePerProjectPerModel-FreeTier'}]}]}"));
            d.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateRequestsPerDayPerProjectPerModel-FreeTier'}]}]}"));
            OnlineTranslator.HttpStatus x=new OnlineTranslator.HttpStatus(429);x.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateContentInputTokens-FreeTier'}]}]}"));
            check(!x.daily,"plan name is not a period");check(m.minute&&!m.daily,"minute");check(d.daily&&!d.minute,"day");
            try(Rig r=new Rig(true)){
                r.net.code=429;Thread t=new Thread(()->r.scene(r.lines(60000,5,3000),75000));t.start();Tick.sleep(2000);r.net.code=0;t.join();
                for(String k:r.store.keySet())check(!k.startsWith("block198"),"blocked until tomorrow");
                check(r.net.deep.get()==0,"60 s ahead went to DeepL");check(r.net.gem.get()>=2,"no retry");
            }
        });
        TESTS.put("분당 429에서도 임박한 줄만 DeepL",()->{
            try(Rig r=new Rig(true)){
                r.net.code=429;ArrayList<Cue> rows=r.lines(1000,1,3000);rows.addAll(r.lines(60000,4,3000));
                Thread t=new Thread(()->r.scene(rows,75000));t.start();Tick.sleep(6000);
                check(r.net.deepLines.size()==1,"DeepL lines "+r.net.deepLines.size());r.net.code=0;t.join();
                check(r.net.deepLines.size()==1,"after recovery");
            }
        });
        TESTS.put("하루 한도는 20초 앞까지만 DeepL",()->{
            try(Rig r=new Rig(true)){
                r.net.code=429;r.net.day=true;ArrayList<Cue> rows=r.lines(3000,2,4000);rows.addAll(r.lines(50000,3,3000));
                Thread t=new Thread(()->r.scene(rows,62000));t.start();Tick.sleep(5000);
                check(r.net.deepLines.size()==2,"DeepL lines "+r.net.deepLines.size());r.stop=true;t.join();
            }
        });
        TESTS.put("Gemini가 오래 멈추면 DeepL 상한 후 기기 번역",()->{
            try(Rig r=new Rig(true)){
                r.net.code=503;AtomicBoolean end=new AtomicBoolean();r.at=0;
                Thread t=new Thread(()->{while(!end.get())try{Tick.sleep(50);r.at+=50*6;}catch(Exception e){}});t.start();
                for(int i=0;i<4;i++)r.scene(r.lines(3000+i*24000,16,1500),27000+i*24000);end.set(true);t.join();
                check(r.net.deepLines.size()<=20,"DeepL lines "+r.net.deepLines.size());check(r.device.get()>=20,"device "+r.device.get());
            }
        });
        TESTS.put("이미 지난 줄은 DeepL에 보내지 않음",()->{
            try(Rig r=new Rig(true)){
                r.at=100000;r.net.gemMs=4000;r.scene(r.lines(80000,4,4000),96000);
                check(r.net.deep.get()==0,"past lines were bought");
            }
        });
        TESTS.put("DeepL 쓰지 않음이면 번역 요청 0회",()->{
            SharedPreferences p=new SharedPreferences();
            for(int n:new int[]{1,3})OnlineKey.encrypt(p,n,"mock","").apply();
            p.edit().putBoolean("online19",true).putBoolean("textLive198",true).putString("liveMode198","auto").putInt("liveService198",3)
                .putBoolean("dualText198",true).putInt("order198",1).apply();
            check(OnlineKey.route(p,true,()->false,new HashMap<>()).peer!=null,"pair expected");
            p.edit().putBoolean("protect199",true).apply();
            OnlineTranslator only=OnlineKey.route(p,true,()->false,new HashMap<>());
            check(only.provider==3&&only.peer==null,"peer attached");
            for(int code:new int[]{0,429,503,401,403,404,-1})try(Rig r=new Rig(true)){
                r.gem.peer=only.peer;r.net.code=Math.max(0,code);r.net.bad=code==-1;if(code==0)r.net.gemMs=30000;
                AtomicBoolean end=new AtomicBoolean();Thread t=new Thread(()->{while(!end.get())try{Tick.sleep(100);r.at+=100;}catch(Exception e){}});t.start();
                r.scene(r.lines(2000,3,3000),11000);end.set(true);t.join();
                check(r.net.deep.get()==0&&r.shown.size()+r.device.get()>0,"code "+code+" deep="+r.net.deep.get());
            }
        });
        TESTS.put("401·403·404·잘못된 JSON은 DeepL로 넘기지 않고 기기 번역",()->{
            for(int code:new int[]{401,403,404,-1})try(Rig r=new Rig(true)){
                r.net.code=Math.max(0,code);r.net.bad=code==-1;r.scene(r.lines(1000,3,3000),10000);
                check(r.net.deep.get()==0,"deep "+code);check(r.device.get()>0,"device "+code);
                check(!r.tr.issue().isEmpty(),"reason "+code);
            }
        });
        TESTS.put("영구 오류에서 키를 반복 호출하지 않음",()->{
            try(Rig r=new Rig(true)){
                r.net.code=401;for(int i=0;i<4;i++)r.scene(r.lines(30000+i*20000,3,3000),39000+i*20000);
                check(r.net.gem.get()==1,"401 requests "+r.net.gem.get());
            }
        });
        TESTS.put("503은 짧게 기다려 Gemini로 재시도",()->{
            try(Rig r=new Rig(true)){
                r.net.code=503;Thread t=new Thread(()->r.scene(r.lines(60000,5,3000),75000));t.start();Tick.sleep(1500);r.net.code=0;t.join();
                check(r.net.deep.get()==0&&r.tr.gemLines==5,"gemini lines "+r.tr.gemLines);check(r.gem.retries>0,"retries");
                check(r.tr.issue().isEmpty(),"stale warning "+r.tr.issue());
            }
        });
        TESTS.put("DeepL 잔량 0이면 번역 요청 0회",()->{
            try(Rig r=new Rig(true)){r.net.left=0;r.net.code=429;Thread t=new Thread(()->r.scene(r.lines(1000,1,3000),4000));t.start();Tick.sleep(4000);r.stop=true;t.join();check(r.net.deep.get()==0,"deep");}
            // 4 % of a one-time credit left is still usable as a fallback, and the user is warned once.
            try(Rig r=new Rig(true)){r.net.left=40000;r.net.code=429;Thread t=new Thread(()->r.scene(r.lines(1000,1,3000),4000));t.start();Tick.sleep(4000);r.stop=true;t.join();
                check(r.net.deep.get()==1,"40k deep "+r.net.deep.get());check("1".equals(r.store.get("deepAlert198")),"alert");}
        });
        TESTS.put("답 순서가 뒤바뀌어도 id로 맞춤",()->{
            try(Rig r=new Rig(true)){r.net.reverse=true;ArrayList<Cue> out=r.scene(r.lines(30000,6,3000),48000);
                for(Cue c:out)check(c.text.equals("제미 "+c.a),c.text);}
        });
        TESTS.put("동의 철회 즉시 전송 중지",()->{
            try(Rig r=new Rig(true)){r.stop=true;r.scene(r.lines(1000,3,3000),10000);check(r.net.gem.get()+r.net.deep.get()==0,"sent after stop");}
            SharedPreferences p=new SharedPreferences();
            for(int n:new int[]{1,3,5})OnlineKey.encrypt(p,n,"mock","").apply();
            p.edit().putBoolean("online19",true).putBoolean("textLive198",true).putString("liveMode198","auto").putInt("liveService198",3)
                .putBoolean("dualText198",true).putInt("order198",1).putBoolean("assist200.5",true).apply();
            OnlineTranslator t=OnlineKey.route(p,true,()->false,new HashMap<>());
            check(t.helpers.size()==1&&t.helpers.get(0).provider==5&&!t.cancel.stopped(),"open");
            String before=OnlineKey.revision(p);p.edit().putBoolean("assist200.5",false).apply();
            check(t.helpers.get(0).cancel.stopped()&&!t.cancel.stopped()&&!before.equals(OnlineKey.revision(p)),"helper consent");
            p.edit().putBoolean("textLive198",false).apply();check(t.cancel.stopped()&&t.peer.cancel.stopped(),"live consent");
            OnlineKey.removeKey(p,5);check(!OnlineKey.has(p,5)&&!OnlineKey.assists(p,5),"key 5");
            OnlineKey.clear(p);for(int n=0;n<6;n++)check(!OnlineKey.has(p,n),"clear "+n);
        });
        TESTS.put("1.9.9 이하 설정과 암호화 키 이전",()->{
            SharedPreferences p=new SharedPreferences();
            for(int n:new int[]{1,3})OnlineKey.encrypt(p,n,"old-key-"+n,"").apply();
            p.edit().putBoolean("online19",true).putBoolean("dualLive196",true).putInt("provider19",1).putBoolean("liveOnline192",true).apply();
            OnlineKey.upgrade(p);
            // Kept on purpose: 1.9.7 had DeepL first, so the mode stays "빠르게" until the user agrees to change it.
            check("fast".equals(p.getString("liveMode198",""))&&OnlineKey.primary(p,true)==1,"mode changed silently");
            check("old-key-3".equals(OnlineKey.decrypt(p,3,false)),"key lost");
            check(OnlineKey.route(p,true,()->false,new HashMap<>()).helpers.isEmpty(),"helper without consent");
        });
        TESTS.put("병행 AI가 DeepL보다 먼저 받음",()->{
            try(Rig r=new Rig(true)){
                r.gem.helpers=new ArrayList<>(Collections.singletonList(r.api(5)));r.net.code=503;
                ArrayList<Cue> out=r.scene(r.lines(8000,4,3000),20000);
                check(r.net.help.get()==1&&r.net.deep.get()==0,"help="+r.net.help.get()+" deep="+r.net.deep.get());
                check(out.size()==4||r.shown.size()==4,"lines");check(r.tr.assistLines==4&&r.tr.gemLines==0,"count "+r.tr.assistLines);
            }
        });
        TESTS.put("병행 AI 요청 형식",()->{
            try(Rig r=new Rig(true)){
                r.api(4).sceneBatch(new JSONObject("{lines:[{id:1,ja:'試験です'}]}"));JSONObject b=new JSONObject(r.net.bodies.get(0));
                check(!b.has("disable_search")&&b.getString("model").equals("perplexity/glm-5.3-flash")&&b.getJSONObject("response_format").getString("type").equals("json_object")&&OnlineTranslator.chatUrl(4).endsWith("/orchestrator/v1/chat/completions"),"perplexity");
                r.api(5).sceneBatch(new JSONObject("{lines:[{id:1,ja:'試験です'}]}"));b=new JSONObject(r.net.bodies.get(1));
                check(b.getString("reasoning_effort").equals("low")&&b.getJSONObject("response_format").getString("type").equals("json_object"),"groq");
                for(String s:r.net.bodies)check(!s.contains("mock"),"key in body");
            }
        });
        TESTS.put("장면 도중 멈춰도 빈 구간을 완료로 표시하지 않음",()->{
            try(Rig r=new Rig(true)){
                r.net.gemMs=5000;ArrayList<Cue> rows=r.lines(30000,20,2000);long t0=Tick.ms();
                Thread t=new Thread(()->{try{Tick.sleep(800);}catch(Exception e){}r.retired=true;});t.start();
                long done=r.scenes.feed(rows,72000,3600000,false,0),end=Tick.ms();t.join();
                check(end-t0<2500,"the next job waited "+(end-t0));
                check(done<30001,"covered to "+done);
                check(r.net.deep.get()==0,"a retired job must not buy lines");
            }
        });
        TESTS.put("첫 대사 전 무음은 번역을 기다리지 않고 재생",()->{
            try(Rig r=new Rig(true)){
                r.scenes.feed(new ArrayList<>(),4000,3600000,false,0);check(Collections.max(r.edges)==4000,"silent start "+r.edges);
                r.net.gemMs=3000;ArrayList<Cue> rows=r.lines(8000,1,2000);
                Thread t=new Thread(()->r.scenes.feed(rows,11000,3600000,false,0));t.start();Tick.sleep(500);
                check(Collections.max(r.edges)==8000,"up to the first line, before the reply "+r.edges);t.join();
            }
        });
        TESTS.put("한국어가 이어진 곳까지만 준비됨, 무음은 통과",()->{
            try(Rig r=new Rig(true)){
                r.cache.put(1000,2500,"固有の長い台詞その一","확정 하나","S1","Gemini",2);r.cache.put(9000,10500,"固有の長い台詞その三","확정 셋","S1","Gemini",2);
                r.net.gemMs=3000;r.paused=true;ArrayList<Cue> rows=new ArrayList<>(Arrays.asList(new Cue(1000,2500,"固有の長い台詞その一"),new Cue(5000,6500,"固有の長い台詞その二"),new Cue(9000,10500,"固有の長い台詞その三")));
                Thread t=new Thread(()->r.scene(rows,14000));t.start();Tick.sleep(600);
                check(!r.edges.isEmpty()&&Collections.max(r.edges)==5000,"edge "+r.edges);check(r.shown.containsKey(9000L),"known line is shown early");t.join();
                check(r.net.gem.get()==1&&new JSONObject(new JSONObject(r.net.bodies.get(0)).getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")).getJSONArray("lines").length()==1,"only the unknown line is sent");
            }
        });
        TESTS.put("자막 맞춰 재생 판정",()->{
            SyncGate g=new SyncGate();
            check(!g.hold(false,false,false,true,5000,5000,60000,0),"'바로 재생' never waits");
            check(!g.hold(true,false,false,false,5000,5000,60000,0),"user pause");
            check(!g.hold(true,false,true,true,5000,5000,60000,0),"finished job");
            check(g.hold(true,false,false,true,5000,5000,60000,100),"hold");
            check(!g.release(false,5000,6000,60000,1,200)&&g.release(false,5000,7000,60000,1,300),"needs 2 s of Korean");
            check(g.release(false,59000,60000,60000,1,400),"end of film");
            g.begin(1000);check(!g.release(false,5000,5000,60000,1,20999)&&g.release(false,5000,5000,60000,1,21000)&&g.timedOut,"20 s cap");
            check(!g.hold(true,false,false,true,5000,5000,60000,30000)&&g.hold(true,false,false,true,5000,5000,60000,51001),"no pause loop");
        });
        TESTS.put("짧은 대답과 다른 트랙·말투·사전의 번역을 재사용하지 않음",()->{
            try(Rig r=new Rig(true)){
                SegmentCache c=r.cache;c.put(0,900,"もういい","이제 됐어","S1","Gemini",2);c.put(1000,3000,"それは長い台詞ですよね","긴 대사죠","S1","Gemini",2);
                check(c.recall("もういい")==null,"short");check("긴 대사죠".equals(c.recall("それは長い台詞ですよね")),"long");
                SegmentCache other=new SegmentCache(c.media,1);other.cfg=c.cfg;check(other.recall("それは長い台詞ですよね")==null,"track");
                SegmentCache tone=new SegmentCache(c.media,0);tone.cfg="2/0";check(tone.recall("それは長い台詞ですよね")==null,"tone");
                check("이제 됐어".equals(tone.confirmed(new Cue(100,900,"もういい"))),"the same line stays free");
                check(tone.confirmed(new Cue(60000,61000,"もういい"))==null,"same words elsewhere");
            }
        });
        TESTS.put("20줄 중 17줄 응답 후 나머지만 한 번 더",()->{
            try(Rig r=new Rig(true)){
                r.net.limit=17;r.scene(r.lines(40000,20,1500),70000);check(r.scenes.carry.size()==3,"carry");
                r.net.limit=99;r.scene(r.lines(70000,20,1500),100000);
                check(r.scenes.carry.isEmpty()||r.scenes.carry.size()==3,"carry "+r.scenes.carry.size());
                r.scenes.feed(new ArrayList<>(),100000,100000,true,0);check(r.scenes.carry.isEmpty(),"flushed at the end");
                int rows=0;for(Cue c:r.cache.sources(0,200000,true))rows++;check(rows==0,"unconfirmed "+rows);
            }
        });
        TESTS.put("전부 누락된 답은 끝에서도 무한 반복하지 않음",()->{
            try(Rig r=new Rig(true)){r.net.limit=0;ArrayList<Cue> rows=r.lines(0,6,1500);r.at=0;r.paused=true;r.scenes.feed(rows,9000,9000,true,0);
                check(r.net.gem.get()<=3,"requests "+r.net.gem.get());check(r.cache.range(0,9000).size()>=5,"every line has a fallback");}
        });
        TESTS.put("다시 열거나 다른 주소로 열면 추가 번역 0회",()->{
            try(Rig r=new Rig(true)){
                r.scene(r.lines(30000,20,3000),90000);int n=r.net.gem.get();r.open(true);r.net.gem.set(0);
                r.scene(r.lines(30000,20,3000),90000);check(n==1&&r.net.gem.get()==0&&r.net.deep.get()==0,"again "+r.net.gem.get());check(r.tr.cacheLines==20,"cache "+r.tr.cacheLines);
            }
        });
        TESTS.put("영어·중국어는 별도 동의 후에만 전송, 언어별 규칙",()->{
            try(Rig r=new Rig(true)){
                r.net.gemMs=5;ArrayList<Cue> rows=new ArrayList<>(Collections.singletonList(new Cue(30000,32000,"I never said that.")));
                r.scenes.feed(rows,"en",60000,60000,true,0);check(r.net.gem.get()+r.net.deep.get()==0&&rows.get(0).text.equals("언어팩 en"),"no consent "+rows);
            }
            for(String[] v:new String[][]{{"en","I never said that.","[영어]","EN"},{"zh","我从来没说过这句话","[중국어]","ZH"}})try(Rig r=new Rig(true)){
                r.tr.foreign=()->true;ArrayList<Cue> rows=new ArrayList<>(Collections.singletonList(new Cue(30000,32000,v[1])));
                r.scenes.feed(rows,v[0],60000,60000,true,0);String b=r.net.bodies.get(0);
                check(b.contains(v[2])&&!b.contains("[일본어]")&&b.contains(v[1]),"prompt "+v[0]);check(rows.get(0).text.startsWith("제미"),"translated");
                r.gem.peer.batch(v[0],Collections.singletonList(v[1]),"");check(r.net.bodies.get(1).contains("\"source_lang\":\""+v[3]+"\""),"deepl language");
            }
            check(Lang.media("abc","ja").equals("abc")&&!Lang.media("abc","en").equals(Lang.media("abc","zh")),"cache keys");
            check(Lang.guess("もういい").equals("ja")&&Lang.guess("我知道了").equals("zh")&&Lang.guess("OK, go").equals("en"),"guess");
        });
        TESTS.put("DeepL 문맥은 원문 언어로",()->{
            JSONArray before=new JSONArray("[{ko:'번역',ja:'前の台詞'},{ko:'옛 자막'}]");check(DeadlineRouter.context(before).equals("前の台詞"),"context");
        });
        TESTS.put("Gemini가 정상이면 DeepL 잔량을 상태에 붙이지 않음",()->{
            try(Rig r=new Rig(true)){r.gem.peer.batch("ja",Collections.singletonList("確認です"),"");r.scene(r.lines(30000,3,3000),39000);
                check(r.gem.notice().isEmpty()&&r.tr.warning().isEmpty(),r.gem.notice());}
        });
        TESTS.put("Groq 먼저 모드의 키·동의·대체 순서",()->{
            SharedPreferences p=new SharedPreferences();
            for(int n:new int[]{1,3,5})OnlineKey.encrypt(p,n,"mock","").apply();
            p.edit().putBoolean("online19",true).putBoolean("textLive198",true).putString("liveMode198","groq").putInt("liveService198",5).putBoolean("dualText198",false).apply();
            OnlineTranslator t=OnlineKey.route(p,true,()->false,new HashMap<>());
            check(t.provider==5&&t.peer==null&&t.helpers.isEmpty(),"Gemini or DeepL without consent");
            p.edit().putBoolean("back201",true).apply();t=OnlineKey.route(p,true,()->false,new HashMap<>());
            check(t.provider==5&&t.peer==null&&t.helpers.size()==1&&t.helpers.get(0).provider==3,"Gemini backup");
            // Choosing Automatic again keeps Gemini first and needs Groq's own consent.
            p.edit().putString("liveMode198","auto").putInt("liveService198",3).putBoolean("dualText198",true).putInt("order198",1).apply();
            t=OnlineKey.route(p,true,()->false,new HashMap<>());check(t.provider==3&&t.peer.provider==1&&t.helpers.isEmpty(),"auto");
            p.edit().putBoolean("assist200.5",true).apply();t=OnlineKey.route(p,true,()->false,new HashMap<>());
            check(t.helpers.size()==1&&t.helpers.get(0).provider==5,"Groq helper");
            OnlineKey.removeKey(p,3);check(!OnlineKey.backed(p),"consent outlived the key");
        });
        TESTS.put("Groq 먼저 · 확정과 사용량 표시",()->{
            try(Rig r=new Rig(true)){
                r.gem=r.api(5);r.tr.online=r.gem;r.scenes=Scenes.open(r.cache,r.tr,0);
                r.scenes.clock=()->r.at;r.scene(r.lines(30000,3,3000),39000);
                check(r.net.help.get()==1&&r.net.gem.get()==0&&r.net.deep.get()==0,"requests");
                check(r.tr.gemLines==3&&r.tr.assistLines==0,"main lines "+r.tr.gemLines);
                check(OnlineTranslator.today(r.store.get("chatDay.5"))==1,"today");check(OnlineTranslator.today("20200101:9")==0,"old day");
            }
        });
        TESTS.put("Groq 하루 한도 뒤에는 Gemini가 맡고 다시 묻지 않음",()->{
            try(Rig r=new Rig(true)){
                r.gem=r.api(5);r.gem.helpers=Collections.singletonList(r.api(3));r.tr.online=r.gem;r.scenes=Scenes.open(r.cache,r.tr,0);
                r.scenes.clock=()->r.at;r.net.helpCode=429;r.net.helpText="Rate limit reached on requests per day (RPD): Limit 100, Used 100";
                for(int i=0;i<3;i++)r.scene(r.lines(30000+i*20000,3,3000),39000+i*20000);
                check(r.net.help.get()==1,"Groq asked "+r.net.help.get());check(r.net.gem.get()==3,"Gemini "+r.net.gem.get());
                check(r.net.deep.get()==0&&r.tr.assistLines==9,"lines "+r.tr.assistLines);
            }
            try(Rig r=new Rig(true)){
                OnlineTranslator g=r.api(5);r.net.helpCode=429;r.net.helpText="Rate limit reached on tokens per minute (TPM)";
                g.sceneBatch(new JSONObject("{lines:[]}"));check(g.last.equals("http_429")&&!r.store.containsKey("chatBlocked.5"),"minute is not a day");
            }
        });
        TESTS.put("진단 기록에 대사·키·파일 정보 없음",()->{
            java.io.File dir=java.nio.file.Files.createTempDirectory("log").toFile();TranslationLog.init(dir);
            try(Rig r=new Rig(true)){r.tr.record=()->true;r.scene(r.lines(30000,3,3000),39000);r.tr.record=()->false;}
            String log=TranslationLog.dump(100000);TranslationLog.clear();dir.delete();
            check(log.contains("\"job\":")&&log.contains("Gemini"),"empty log");
            for(String s:new String[]{"台詞","제미","mock","비밀파일","http"})check(!log.contains(s),"leak "+s+" in "+log);
        });
        TESTS.put("1.9.9 데이터베이스에 열만 추가하고 자막 유지",()->{
            SQLiteDatabase d=new SQLiteDatabase();
            d.execSQL("CREATE TABLE seg(media TEXT,track INTEGER,t0 INTEGER,t1 INTEGER,ja TEXT,ko TEXT,speaker TEXT,engine TEXT,conf REAL,state INTEGER,updated INTEGER,norm TEXT,PRIMARY KEY(media,track,t0))");
            d.execSQL("INSERT INTO seg VALUES('m',0,0,1500,'古い台詞です','옛 자막','S1','Gemini',NULL,2,1,?)",new Object[]{SubtitleTimeline.key("古い台詞です")});
            SegmentCache.schema(d);SegmentCache.schema(d);SQLiteDatabase keep=SegmentCache.db;SegmentCache.db=d;
            try{SegmentCache c=new SegmentCache("m",0);check(c.range(0,9999).get(0).text.equals("옛 자막"),"row");check("옛 자막".equals(c.confirmed(new Cue(0,1500,"古い台詞です"))),"reuse");
                check(c.recall("古い台詞です")==null,"unknown settings are not spread");}finally{SegmentCache.db=keep;}
        });
    }
    public static void main(String[] a)throws Exception{
        Class.forName("org.sqlite.JDBC");Tick.rate=8;int bad=0;
        for(Map.Entry<String,Test> t:TESTS.entrySet()){
            if(a.length>0&&!t.getKey().contains(a[0]))continue;
            long s=System.nanoTime();
            try{t.getValue().run();System.out.println("PASS "+t.getKey()+" ("+(System.nanoTime()-s)/1000000+"ms)");}
            catch(Throwable e){bad++;System.out.println("FAIL "+t.getKey()+" · "+e);if(!(e instanceof AssertionError))e.printStackTrace(System.out);}
        }
        System.out.println(TESTS.size()+" tests, failed "+bad);System.exit(bad==0?0:1);
    }
}
