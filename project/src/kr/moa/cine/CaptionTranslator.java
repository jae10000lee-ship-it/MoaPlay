package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;

final class CaptionTranslator implements AutoCloseable {
    interface Status {void set(String s);}
    interface Cancel {boolean stopped();}
    final String target;
    final Status status;
    final Cancel cancel;
    final TextTranslator primary,backup;
    int originals,directCount,backupCount,phraseCount;
    boolean assist=true;
    Map<String,String> personal=Collections.emptyMap();
    interface Partial {void publish(ArrayList<Cue> out,long until);}
    Partial partial;
    long setupMs;
    String engine="";
    CaptionTranslator(String target,Status status,Cancel cancel){
        this(target,status,cancel,null,new MlKitTranslator(target,status,cancel,false));
    }
    CaptionTranslator(String target,Status status,Cancel cancel,TextTranslator primary,TextTranslator backup){
        this.target=target;this.status=status;this.cancel=cancel;this.primary=primary;this.backup=backup;
    }
    SubtitleTimeline.Memory memory;
    String known(String text){
        String s=JaKoPhrases.lookup(text,personal,false);
        if(s==null&&memory!=null)s=SubtitleTimeline.shortLine(text);
        return s==null&&memory!=null?memory.recall(text):s;
    }
    TextTranslator online,llm;
    int onlineCount,llmCount,deepCount,lateLines,errorLines,gemLines,assistLines,cacheLines,replaced;
    // English and Chinese reach an online service only after a separate consent.
    java.util.function.BooleanSupplier foreign=()->false;
    boolean sends(String lang){return "ko".equals(target)&&("ja".equals(lang)||Lang.online(lang)&&foreign.getAsBoolean());}
    String lastSwitch="";
    boolean local=true;        // false: the user took the device model out of the order
    /** Lines by the service whose text was kept, for the usage sheet. */
    final Map<String,Integer> byEngine=new java.util.concurrent.ConcurrentHashMap<>();
    void tally(String engine){byEngine.merge(engine.matches("memory|dictionary|source|draft")?"저장·사전":engine,1,Integer::sum);}
    String shares(){
        StringJoiner s=new StringJoiner(" · ");
        byEngine.entrySet().stream().sorted((a,b)->b.getValue()-a.getValue()).forEach(x->s.add(x.getKey()+" "+x.getValue()+"줄"));
        return s.toString();
    }
    java.util.function.BooleanSupplier record=()->false;
    String fileHash="";
    void video(String key,long start){
        fileHash=key.substring(0,8);
        if(online instanceof OnlineTranslator)((OnlineTranslator)online).bind(key,start);
    }
    boolean deepContext(){return live&&online instanceof OnlineTranslator&&(((OnlineTranslator)online).provider==1||((OnlineTranslator)online).peer!=null);}
    String notice(){return online instanceof OnlineTranslator?((OnlineTranslator)online).notice():"";}
    final Deque<String> history=new ArrayDeque<>();
    String context(){
        String v=String.join("\n",history);
        if(deepContext())return v;
        return v.length()>400?v.substring(v.length()-400):v;
    }
    boolean live;
    String onlineFailure="",onlineName="",alternative="";
    String issue(){return onlineFailure.isEmpty()?"":"온라인 "+onlineName+" 실패("+onlineFailure+")";}
    String progress(String msg){
        if(onlineFailure.isEmpty()||alternative.isEmpty())return msg;
        return issue()+" → "+alternative+" 대체 중";
    }
    private List<Sentences.Group> windowGroups;
    private int cursor;
    private final Map<TextTranslator,Map<Sentences.Group,String>> results=new IdentityHashMap<>();
    private String fetch(TextTranslator tr,Sentences.Group g,String input)throws Exception{
        if(live||tr.capacity()<=1)return tr.translate(g.lang,input,tr==online?context():OnlineTranslator.contextLines(context(),4));
        Map<Sentences.Group,String> cache=results.computeIfAbsent(tr,k->new IdentityHashMap<>());
        if(!cache.containsKey(g)){
            List<String> inputs=new ArrayList<>();
            List<Sentences.Group> keys=new ArrayList<>();
            int size=0;
            for(int j=cursor;j<windowGroups.size()&&keys.size()<tr.capacity();j++){
                Sentences.Group next=windowGroups.get(j);
                if(!g.lang.equals(next.lang)||!keys.isEmpty()&&next.a-keys.get(keys.size()-1).b>2500)break;
                if(known(next.text)!=null)continue;
                String s=Lang.input(next.lang,next.text);
                if(s.isEmpty())continue;
                if(tr==llm&&online!=null&&j!=cursor){
                    Map<Sentences.Group,String> prior=results.get(online);
                    if(prior==null||!prior.containsKey(next)||prior.get(next)!=null)break;
                }
                if(tr==llm&&size+s.length()>200)break;
                size+=s.length();keys.add(next);inputs.add(s);
            }
            if(keys.size()<2)return tr.translate(g.lang,input,context());
            for(Sentences.Group k:keys)cache.put(k,null);
            String[] out=tr instanceof OnlineTranslator?((OnlineTranslator)tr).batch(g.lang,inputs,context()):tr.batch(inputs,context());
            if(out!=null&&out.length==keys.size())for(int i=0;i<out.length;i++)cache.put(keys.get(i),out[i]);
        }
        return cache.get(g);
    }
    String attempt(TextTranslator tr,String name,String input,Sentences.Group g,StringBuilder trace){
        if(tr==null||cancel.stopped())return null;
        if(tr==online)onlineName=tr.providerName();
        else if(!onlineFailure.isEmpty()){
            alternative=tr==llm?"Hy-MT2":tr==primary?"ONNX":"ML Kit";
            status.set(progress(""));
        }
        if(trace.length()>0)trace.append(" > ");
        trace.append(name).append(':');
        try{
            String v=fetch(tr,g,input);
            boolean empty=v==null||v.trim().isEmpty();
            String reason=empty&&"ok".equals(tr.reason())?"parse":tr.reason();
            trace.append(reason);
            if(tr==online&&!empty&&"ok".equals(reason)&&!onlineFailure.isEmpty()){
                onlineFailure="";alternative="";status.set("온라인 "+onlineName+" 연결 복구");
            }
            if(tr==online&&empty&&!cancel.stopped()&&!"unavailable".equals(reason)&&!"canceled".equals(reason)){
                onlineFailure="parse".equals(reason)?"응답 형식 오류":tr.problem();
                status.set(issue()+" · 기기 번역으로 전환");
            }
            return empty?null:v.trim().replaceAll("\\s+"," ");
        }catch(Exception|LinkageError|OutOfMemoryError e){trace.append("exception:").append(e.getClass().getSimpleName());return null;}
    }
    final Sentences sentences=new Sentences();
    long latest;
    String llmFailure="";
    String warning(){return (notice().isEmpty()?"":" · "+notice())+(onlineFailure.isEmpty()?"":" · "+issue()+" → "+(alternative.isEmpty()?"기기 번역":alternative+" 대체"))+(llmFailure.isEmpty()?"":" · Hy-MT2 로드 실패("+llmFailure+") → "+(directCount>0?"ONNX":backupCount>0?"ML Kit":phraseCount>0?"사전":"원문 유지"));}
    String usage(){
        String model=directCount>0&&backupCount>0?"혼합 ONNX + ML Kit":directCount>0?"ONNX":backupCount>0?"ML Kit":"";
        if(llmCount>0)model="LLM "+llmCount+" "+model;
        if(onlineCount>0)model="온라인 "+onlineCount+" "+model;
        model=model.trim();
        if(phraseCount>0)return model.isEmpty()?"회화 사전":model+" + 사전";
        return model.isEmpty()?engine:model;
    }
    void apply(ArrayList<Cue> rows,String lang){
        window(rows,lang,Long.MAX_VALUE,true);
    }
    // The published clock must stop at the first untranslated fragment, including checkpoints.
    long window(ArrayList<Cue> rows,String lang,long edge,boolean last){
        latest=edge;
        ArrayList<Sentences.Group> groups=sentences.collect(rows,lang,edge,last);
        rows.clear();
        windowGroups=groups;results.clear();
        if(online instanceof OnlineTranslator)((OnlineTranslator)online).advance(edge);
        for(cursor=0;cursor<groups.size();cursor++){
            Sentences.Group g=groups.get(cursor);
            if(cancel.stopped())break;
            if(target==null||target.equals("auto")||target.equals(g.lang)){
                history.clear();rows.add(new Cue(g.a,g.b,g.text));continue;
            }
            boolean pair="ja".equals(g.lang)&&"ko".equals(target);
            boolean net=sends(g.lang);
            if(!net)history.clear();
            long start=System.nanoTime();
            StringBuilder trace=new StringBuilder();
            String input=Lang.input(g.lang,g.text);
            String text=net?known(g.text):null;
            String used="original";
            if(input.isEmpty()){text=null;trace.append("filler");engine="원문 유지";}
            else if(net&&text==null&&(text=attempt(online,"online",input,g,trace))!=null){onlineCount++;used="online";engine="온라인";}
            else if(pair&&text==null&&(text=attempt(llm,"llm",input,g,trace))!=null){llmCount++;used="llm";engine="LLM";}
            else{
                if(pair&&text==null)text=JaKoPhrases.lookup(g.text,personal,assist);
                if(text!=null){phraseCount++;used="phrase";engine="회화 사전";}
                else{
                    if(pair&&local)text=attempt(primary,"onnx",input,g,trace);
                    if(text!=null){directCount++;used="onnx";engine="일한 ONNX";}
                    else if(local&&(text=attempt(backup,"mlkit",input,g,trace))!=null){backupCount++;used="mlkit";engine="ML Kit";}
                    else engine="원문 유지";
                    if(pair&&assist)text=JaKoPhrases.polish(g.text,text);
                }
            }
            if(!cancel.stopped()){
                if(!onlineFailure.isEmpty()&&!"online".equals(used))alternative="phrase".equals(used)?"회화 사전":"original".equals(used)?"원문":alternative;
                if(record.getAsBoolean())TranslationLog.add(fileHash,g.a,g.b,used,trace.length()==0?"ok":trace.toString(),(System.nanoTime()-start)/1000000,1);
                if(net&&text!=null){while(history.size()>=(deepContext()?4:2))history.removeFirst();history.addLast(g.text.replace('\n',' ')+"\n"+text.replace('\n',' '));}
            }
            if(llm!=null&&llm.reason().startsWith("load_"))llmFailure=llm.reason();
            setupMs=(llm==null?0:llm.setupMillis())+backup.setupMillis()+(primary==null?0:primary.setupMillis());
            if(cancel.stopped())break;
            if(text==null)originals+=g.parts.size();
            int before=rows.size();
            g.emit(rows,text);
            // Count by the service that answered, with or without a cache behind it.
            boolean gem="online".equals(used)&&online instanceof OnlineTranslator&&((OnlineTranslator)online).gemUsed();
            if(gem)gemLines++;
            else if("online".equals(used)&&online instanceof OnlineTranslator){
                OnlineTranslator api=(OnlineTranslator)online;int by=(api.usedPeer?api.peer:api).provider;
                if(by==1){
                    deepCount++;
                    if(api.usedPeer){errorLines++;lastSwitch=api.route;}
                }else assistLines++;
            }
            if(net&&memory!=null&&text!=null){
                memory.retain(g.a,g.b,g.text,text,gem?"Gemini":used,gem?2:1);
            }
            if(net&&text!=null&&rows.size()>before){
                Cue c=rows.get(before);
                rows.set(before,new Cue(c.a,c.b,c.text,g.text));
            }
            if(partial!=null&&g!=groups.get(groups.size()-1)&&!rows.isEmpty()){
                Speech.paginate(rows);
                partial.publish(new ArrayList<>(rows),g.b);
                rows.clear();
            }
        }
        results.clear();windowGroups=null;
        Speech.paginate(rows);
        return sentences.pending==null?edge:sentences.pending.a;
    }
    public void close(){
        for(TextTranslator t:new TextTranslator[]{online,llm,primary,backup})if(t!=null)try{t.close();}catch(RuntimeException ignored){}
    }
}
