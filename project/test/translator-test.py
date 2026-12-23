"""Compile the real translator against isolated fault-injection doubles, not packaged in the app."""
import pathlib,tempfile,subprocess
with tempfile.TemporaryDirectory() as temp:
 d=pathlib.Path(temp)
 def mock(pkg,cls,body):
  (d/(cls+'.java')).write_text("package "+pkg+"; public class "+cls+body)
 t="com.google.android.gms.tasks"
 m="com.google.mlkit.nl.translate"
 common="com.google.mlkit.common.model"
 mock(t,'Task','<T>{public T v; public boolean isComplete(){return true;} public Task(T v){this.v=v;}}')
 mock(t,'Tasks','''{public static <T>T await(Task<T> task,int n,java.util.concurrent.TimeUnit unit)throws Exception{
    if("fail".equals(task.v))throw new java.util.concurrent.TimeoutException();return task.v;
 }}''')
 mock(common,'DownloadConditions','{public static class Builder{public DownloadConditions build(){return null;}}}')
 mock(m,'TranslateLanguage','{ public static String fromLanguageTag(String s){return java.util.Arrays.asList("ja","en","ko","zh","de").contains(s)?s:null;} }')
 mock(m,'TranslatorOptions','''{String src;public static class Builder{TranslatorOptions o=new TranslatorOptions();
 public Builder setSourceLanguage(String s){o.src=s;return this;}public Builder setTargetLanguage(String s){return this;}
 public TranslatorOptions build(){return o;}}}''')
 mock(m,'Translation','{public static Translator getClient(TranslatorOptions o){return new Translator(o.src);}}')
 mock(m,'Translator','''{String src;Translator(String s){src=s;}
 public void close(){}
 public com.google.android.gms.tasks.Task<String> downloadModelIfNeeded(com.google.mlkit.common.model.DownloadConditions d){
 return new com.google.android.gms.tasks.Task<>(src.equals("de")?"fail":"ok");}
 public com.google.android.gms.tasks.Task<String> translate(String s){
 if(s.equals("明日は図書館に行きます。"))return new com.google.android.gms.tasks.Task<>("내일은 도서관에 가려고 합니다.");
 return new com.google.android.gms.tasks.Task<>(s.equals("empty")?" ":s.equals("timeout")?"fail":src+"."+s);}
 }''')
 mock("kr.moa.cine","TranslatorCheck",'''{
 static void truth(boolean ok){if(!ok)throw new AssertionError();}
 static class Primary implements TextTranslator{
  int calls; boolean closed;
  public String translate(String lang,String text)throws Exception{
   calls++;
   switch(text){
     case "missing":return null;
     case "error":throw new java.io.IOException();
     case "load":throw new UnsatisfiedLinkError();
     case "late":throw new java.util.concurrent.TimeoutException();
     case "timeout":case "empty":case "blank":return "  ";
     default:return "직접 번역";
   }
  }
  public void close(){closed=true;}
 }
 static String use(CaptionTranslator tr,String lang,String t){
  java.util.ArrayList<Subs.Cue> rows=new java.util.ArrayList<>();rows.add(new Subs.Cue(42,1700,t));tr.apply(rows,lang);
  if(rows.isEmpty())return "";
  truth(rows.size()==1&&rows.get(0).a==42&&rows.get(0).b==1700);return rows.get(0).text;
 }
 public static void main(String[] args)throws Exception{
 TranslationLog.init(new java.io.File(TranslatorCheck.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
 OnlineTranslator gem=new OnlineTranslator(3,"mock-secret","gemini-flash-latest",0,java.util.Collections.emptyMap(),()->false);
 gem.catalog=new java.util.HashSet<>(java.util.Arrays.asList("gemini-flash-latest"));
 int[] requests={0};
 gem.transport=(url,auth,body,timeoutMs)->{
   requests[0]++;
   truth(url.endsWith("/gemini-flash-latest:generateContent")&&auth.equals("mock-secret")&&!body.contains(auth)&&!url.contains(auth));
   String prompt=new org.json.JSONObject(body).getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text");
   truth(prompt.contains("[12] ")&&!prompt.contains("[13] "));
   StringBuilder response=new StringBuilder();
   for(int j=1;j<=12;j++)response.append("[").append(j).append("] 번역 ").append(j).append((char)10);
   return new org.json.JSONObject().put("candidates",new org.json.JSONArray().put(new org.json.JSONObject().put("content",OnlineTranslator.parts(response.toString())))).toString();
 };
 try(CaptionTranslator grouped=new CaptionTranslator("ko",m->{},()->false,new Primary(),new Primary())){
   grouped.online=gem;
   java.util.ArrayList<Subs.Cue> source=new java.util.ArrayList<>();
   for(int j=0;j<12;j++)source.add(new Subs.Cue(j*2000,j*2000+1600,"確認"+j+"です。"));
   grouped.apply(source,"ja");
   truth(requests[0]==1&&grouped.onlineCount==12&&source.size()==12);
   for(int j=0;j<12;j++)truth(source.get(j).a==2000*j&&source.get(j).text.equals("번역 "+(j+1)));
   truth(TextTranslator.parse("[1] 하나"+(char)10+"[1] 둘",2)==null);
   truth(TextTranslator.parse("[1] 하나",2)==null);
   grouped.live=true;
   gem.transport=(url,auth,body,timeoutMs)->{requests[0]++;throw new OnlineTranslator.HttpStatus(429);};
   use(grouped,"ja","予定の確認です。");
   truth(grouped.progress("처리 중").contains("Gemini 실패(HTTP 429")&&grouped.progress("처리 중").endsWith("ONNX 대체 중"));
   truth(grouped.warning().contains("HTTP 429")&&grouped.directCount==1&&requests[0]==2);
   gem.retry=0;
   gem.transport=(url,auth,body,ms)->new org.json.JSONObject().put("candidates",new org.json.JSONArray().put(new org.json.JSONObject().put("content",OnlineTranslator.parts("복구 확인")))).toString();
   use(grouped,"ja","もう一度確認です。");
   truth(grouped.warning().isEmpty()&&grouped.onlineCount==13);
 }
 System.out.println("PASS Gemini native 12:1 ordering, malformed numbering, 429 fallback");
 OnlineTranslator net=new OnlineTranslator(1,"test","",0,java.util.Collections.emptyMap(),()->false);
 net.transport=(url,auth,body,timeoutMs)->{
   org.json.JSONObject obj=new org.json.JSONObject(body);
   truth(obj.length()==4&&obj.getJSONArray("text").getString(0).equals("今")&&obj.getString("context").equals("前")&&!body.contains("test"));
   return new org.json.JSONObject().put("translations",new org.json.JSONArray().put(new org.json.JSONObject().put("text","지금"))).toString();
 };
 truth("지금".equals(net.translate("ja","今","前")));
 net.transport=(url,auth,body,timeoutMs)->{throw new java.net.SocketTimeoutException();};
 try(CaptionTranslator routed=new CaptionTranslator("ko",m->{},()->false,new Primary(),new Primary())){
    routed.record=()->true;routed.online=net;routed.llm=new Primary();
    truth(use(routed,"ja","最初の発話").equals("직접 번역")&&routed.llmCount==1&&routed.onlineCount==0);
    truth(use(routed,"ja","次の発話").equals("직접 번역")&&routed.context().contains("最初の発話"));
    use(routed,"ja","三番目の発話");truth(!routed.context().contains("最初の発話")&&routed.context().length()<=400);
    truth(TranslationLog.dump(200000).contains("online:timeout > llm:ok"));
 }
 DecodePolicy dp=new DecodePolicy();
 truth(dp.pick(java.nio.FloatBuffer.wrap(new float[]{0,10,3}),3,20)==1);
 int[] calls={0};
 OnlineTranslator auth=new OnlineTranslator(1,"private","",0,java.util.Collections.emptyMap(),()->false);
 auth.transport=(url,secret,body,timeoutMs)->{calls[0]++;throw new OnlineTranslator.HttpStatus(401);};
 try(CaptionTranslator route=new CaptionTranslator("ko",m->{},()->false,new Primary(),new Primary())){
   route.record=()->true;route.online=auth;use(route,"ja","明日の予定");truth(auth.reason().equals("http_401"));
   use(route,"ja","今の時間");truth(calls[0]==1&&route.directCount==2);
   String log=TranslationLog.dump(200000);
   truth(log.contains("online:http_401")&&log.indexOf("http_401")==log.lastIndexOf("http_401")&&!log.contains("private"));
 }
 System.out.println("PASS short EOS, HTTP 401 once, local recovery and secret exclusion");
 Primary p=new Primary();boolean[] stop={false};
 MlKitTranslator fallback=new MlKitTranslator("ko",m->{},()->stop[0],false);
 try(CaptionTranslator direct=new CaptionTranslator("ko",m->{},()->stop[0],p,fallback)){
  String old=TranslationLog.dump(200000);
  truth(use(direct,"ja","えーと、").equals("えーと、")&&p.calls==0&&old.equals(TranslationLog.dump(200000)));
  direct.originals=0;direct.record=()->true;
  truth(use(direct,"ja","first").equals("직접 번역")&&fallback.source==null);
  for(String word:"missing error late load blank".split(" "))truth(use(direct,"ja",word).equals("ja."+word));
  truth(use(direct,"ja","timeout").equals("timeout")&&use(direct,"ja","empty").equals("empty")&&direct.originals==2);
  truth(use(direct,"ja","again").equals("직접 번역"));
  truth(TranslationLog.dump(200000).contains("mlkit:timeout"));
  System.out.println("PASS mock HTTP payload and reason log");
  int prior=p.calls;truth(use(direct,"en","hi").equals("en.hi")&&p.calls==prior);
  direct.personal=JaKoPhrases.parse("はい = 예.");
  java.util.ArrayList<Subs.Cue> emitted=new java.util.ArrayList<>(), queue=new java.util.ArrayList<>();
  direct.partial=(part,edge)->{truth(part.size()==1&&part.get(0).b==edge);emitted.addAll(part);};
  queue.add(new Subs.Cue(0,1200,"はい。"));queue.add(new Subs.Cue(1200,3400,"大丈夫ですか？"));queue.add(new Subs.Cue(3400,5000,"またね。"));
  truth(direct.window(queue,"ja",5000,true)==5000&&direct.phraseCount==3&&p.calls==prior);
  truth(emitted.size()==2&&emitted.get(0).text.equals("예.")&&emitted.get(0).source.equals("はい。")&&emitted.get(1).text.equals("괜찮으세요?"));
  truth(queue.size()==1&&queue.get(0).text.equals("또 봐.")&&queue.get(0).a==3400);
  direct.assist=false;truth(use(direct,"ja","はい").equals("예.")&&use(direct,"ja","またね。").equals("직접 번역"));
  prior=p.calls;
  System.out.println("PASS ordered partial publication, dictionary precedence and optional assistance");
  stop[0]=true;truth(use(direct,"ja","skip").isEmpty()&&p.calls==prior);
 }
 truth(p.closed&&fallback.translator==null);
 Primary skip=new Primary();
 try(CaptionTranslator en=new CaptionTranslator("en",m->{},()->false,skip,new MlKitTranslator("en",m->{},()->false,true))){
  truth(use(en,"ja","test").equals("ja.test")&&skip.calls==0);
 }
 java.io.File dir=java.nio.file.Files.createTempDirectory("test-jako").toFile();
 truth(!JaKoPack.ready(dir));
 try{JaKoPack.verify(dir,()->false);throw new AssertionError();}catch(java.io.IOException ok){}
 try{JaKoPack.check(()->true);throw new AssertionError();}catch(InterruptedException ok){}
 dir.delete();
 System.out.println("PASS ONNX routing, language isolation, cancellation, missing pack, load failure, timeout, empty output and double failure");
 CaptionTranslator tr=new CaptionTranslator("ko",s->{},()->false);
 for(String lang:"ko zh ja en yue nn jw la my km de ja".split(" ")){
 java.util.ArrayList<Subs.Cue> l=new java.util.ArrayList<>();
 for(String t:"head empty timeout tail".split(" "))l.add(new Subs.Cue(0,1000,t));
 tr.apply(l,lang);
 String prefix=java.util.Arrays.asList("zh","ja","en").contains(lang)?lang+".":"";
 if(!l.get(0).text.equals(prefix+"head")||!l.get(1).text.equals("empty")||!l.get(2).text.equals("timeout")||!l.get(3).text.equals(prefix+"tail"))throw new AssertionError(lang);
 }
 java.util.ArrayList<Subs.Cue> joined=new java.util.ArrayList<>();
 joined.add(new Subs.Cue(0,1500,"明日は"));
 if(tr.window(joined,"ja",1500,false)!=0||!joined.isEmpty())throw new AssertionError("premature emission");
 joined.add(new Subs.Cue(1500,4300,"図書館に行きます。"));
 if(tr.window(joined,"ja",4300,true)!=4300||joined.size()!=1||joined.get(0).a!=0||joined.get(0).b!=4300||
    !joined.get(0).text.equals("내일은 도서관에 가려고 합니다."))throw new AssertionError("group timing");
 System.out.println("PASS cross-window translation using a Korean fixture");
 tr.close();System.out.println("PASS mock language switches, unsupported codes, model timeout, empty result, single cue timeout and recovery");
 }}''')
 src=pathlib.Path('project/src/kr/moa/cine')
 subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp','build/onnx-qa/json.jar','-d',d,*d.glob('*.java'),*[src/(n+'.java') for n in ['Tick','Lang','Limits','StoryState','SubtitleTimeline','Subs','Japanese','JaKoPhrases','Speech','Sentences','CaptionTranslator','TextTranslator','MlKitTranslator','JaKoPack','TranslationLog','OnlineTranslator','CostMeter','Prompts','DecodePolicy']]],check=True)
 subprocess.run(['java','-cp',str(d)+':build/onnx-qa/json.jar','kr.moa.cine.TranslatorCheck'],check=True)
