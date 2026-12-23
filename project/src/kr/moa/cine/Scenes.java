package kr.moa.cine;
import java.util.*;
import org.json.*;
import static kr.moa.cine.Subs.*;
final class Scenes {
    final SceneBuilder builder;
    final SegmentCache cache;
    final CaptionTranslator tr;
    final OnlineTranslator gem;
    final StoryState story;
    final ArrayList<Cue> carry=new ArrayList<>();
    final Map<Long,String> speakers=new java.util.concurrent.ConcurrentHashMap<>();
    final Map<Long,String> langs=new HashMap<>();
    DeadlineRouter.Clock clock;
    java.util.function.BooleanSupplier retired=()->false;
    final Set<Long> shown=new HashSet<>();
    int who=1;long prev;float pitch;
    long done;          // every line before this has a result
    static Scenes open(SegmentCache c,CaptionTranslator t,long from){
        // Any service that can follow the scene format. DeepL and Google Cloud stay on the sentence path.
        if(c==null||!(t.online instanceof OnlineTranslator)||((OnlineTranslator)t.online).provider<2&&((OnlineTranslator)t.online).chain==null)return null;
        return new Scenes(c,t,from);
    }
    Scenes(SegmentCache c,CaptionTranslator t,long from){
        cache=c;tr=t;gem=(OnlineTranslator)t.online;story=new StoryState(c.story());builder=new SceneBuilder(from);done=from;
    }
    String speaker(Cue c,float hz){
        if(!speakers.containsKey(c.a)){
            if(prev>0&&(c.a-prev>950||c.a-prev>150&&pitch>0&&hz>0&&Math.abs(hz-pitch)>45))who=3-who;
            if(hz>0)pitch=hz;prev=c.b;speakers.put(c.a,"S"+who);
        }
        return speakers.get(c.a);
    }
    String lang(Cue c){String v=langs.getOrDefault(c.a,"ja");return "auto".equals(v)?Lang.guess(c.text):v;}
    boolean stopped(){return tr.cancel.stopped()||retired.getAsBoolean();}
    long feed(ArrayList<Cue> rows,long edge,long total,boolean end,float hz){return feed(rows,"ja",edge,total,end,hz);}
    long feed(ArrayList<Cue> rows,String lang,long edge,long total,boolean end,float hz){
        for(Cue c:rows){speaker(c,hz);if(!"ja".equals(lang))for(int j=0,n=(c.text.length()+599)/600;j<n;j++)langs.put(c.a+(c.b-c.a)*j/n,lang);}
        List<SceneBuilder.Scene> ready=builder.feed(rows,edge,end,total>0&&total<=15000,
            ()->clock==null||builder.edge-clock.at()>25000*Math.max(1,clock.speed()));
        rows.clear();
        for(SceneBuilder.Scene s:ready){
            if(stopped())break;
            quiet(s.lines.isEmpty()?s.b:s.lines.get(0).a);
            if(!translate(s,rows))break;
            done=s.b;
        }
        // The next scene is still open, but nothing is spoken before its first line.
        if(!stopped()&&done>=builder.edge)quiet(builder.pending.isEmpty()?edge:builder.pending.get(0).a);
        // The movie is over: ask once more for lines an earlier reply had left out.
        if(end&&!carry.isEmpty()&&!stopped()&&done>=builder.edge)
            translate(new SceneBuilder.Scene(builder.edge,builder.edge,Collections.emptyList(),Collections.emptyList()),rows);
        // Report finished scenes only. A seek in the middle must leave the rest open for the next job.
        Speech.paginate(rows);return done;
    }
    // Silence needs no Korean, so the video may run on while the next lines are translated.
    private void quiet(long to){if(clock!=null&&tr.partial!=null&&to>done)tr.partial.publish(new ArrayList<>(),to);}
    private void show(Cue c,String ko,TreeSet<Long> open,long end){
        if(clock==null||tr.partial==null)return;
        ArrayList<Cue> draft=new ArrayList<>();draft.add(new Cue(c.a,c.b,ko,c.text));Speech.paginate(draft);
        shown.add(c.a);
        // Ready means contiguous: up to the first line without Korean. Silence in between is ready too.
        tr.partial.publish(draft,Math.max(done,open.isEmpty()?end:open.first()));
    }
    boolean translate(SceneBuilder.Scene s,ArrayList<Cue> out){
        gem.route="";
        List<Cue> all=new ArrayList<>();
        int chars=0;
        for(Cue c:carry){
            if(all.size()+s.lines.size()>=20||chars+c.text.length()+s.lines.stream().mapToInt(x->x.text.length()).sum()>600)break;
            all.add(c);chars+=c.text.length();
        }
        carry.removeAll(all);all.addAll(s.lines);
        Map<String,Cue> unique=new LinkedHashMap<>();
        Map<Long,String> result=new HashMap<>();
        Map<Long,String> origin=new HashMap<>();
        TreeSet<Long> open=new TreeSet<>();
        for(Cue c:all){
            String k=SubtitleTimeline.key(c.text),lang=lang(c);
            if(lang.equals(tr.target)){result.put(c.a,c.text);origin.put(c.a,"source");continue;}
            boolean own=JaKoPhrases.lookup(c.text,tr.personal,false)!=null;
            String known=own?null:cache.confirmed(c);
            if(known==null)known=tr.known(c.text);
            if(known!=null){result.put(c.a,known);origin.put(c.a,own?"dictionary":"memory");}
            else if(tr.sends(lang)&&!Lang.input(lang,c.text).isEmpty()&&!k.isEmpty()){
                // Ambiguous short replies are asked one by one: the same words can mean yes or no.
                unique.putIfAbsent(k.codePointCount(0,k.length())<8?k+"@"+c.a:k,c);if(c.a>=s.a)open.add(c.a);
            }
        }
        for(Cue c:s.lines)if(result.containsKey(c.a))show(c,result.get(c.a),open,s.b);
        Map<Long,String> answer=new HashMap<>();
        String[] by={gem.providerName()};
        List<Cue> send=new ArrayList<>(unique.values());
        long started=Tick.ms();
        if(!send.isEmpty())try{
            JSONArray lines=new JSONArray(),after=new JSONArray();
            for(Cue c:send)lines.put(line(c).put("id",c.a));
            for(Cue c:s.after)after.put(line(c));
            JSONObject body=new JSONObject().put("story",story.confirmed(tr.personal)).put("before",cache.before(s.a,8)).put("lines",lines).put("after",after);
            DeadlineRouter.Sink sink=new DeadlineRouter.Sink(){
                public void draft(Cue c,String text,OnlineTranslator api,String why){
                    result.put(c.a,text);open.remove(c.a);
                    boolean deep=api!=null&&api.provider==1;
                    if(deep){
                        tr.deepCount++;tr.lastSwitch=why;
                        if("표시 임박".equals(why))tr.lateLines++;else tr.errorLines++;
                        gem.route="DeepL 대신 번역 중";
                    }else if(api!=null){tr.assistLines++;tr.lastSwitch=why+" → "+api.providerName();}
                    else tr.directCount++;
                    origin.put(c.a,api==null?"ONNX":api.providerName());
                    cache.put(c.a,c.b,c.text,text,speaker(c,0),origin.get(c.a),1);
                    show(c,text,open,s.b);
                }
                public void late(JSONObject response,OnlineTranslator api){
                    // Runs on a network thread after the scene was left. Same film and track, never the live screen's position.
                    try{
                        Map<Long,String> ko=OnlineTranslator.accept(response,lines);
                        ArrayList<Cue> rows=new ArrayList<>();
                        for(Cue c:send)if(ko.containsKey(c.a)){
                            cache.put(c.a,c.b,c.text,ko.get(c.a),speakerOf(c),api.providerName(),2);
                            rows.add(new Cue(c.a,c.b,ko.get(c.a),c.text));
                        }
                        Speech.paginate(rows);
                        if(clock!=null&&!stopped()&&tr.partial!=null&&!rows.isEmpty()){
                            rows.removeIf(c->c.a<=clock.at()&&c.b>clock.at());
                            tr.partial.publish(rows,Long.MIN_VALUE);
                        }
                    }catch(JSONException ignored){}
                }
            };
            DeadlineRouter.Result reply=gem.chain==null?DeadlineRouter.route(gem,body,send,this::lang,clock,this::stopped,sink,tr.primary):
                ChainRouter.route(gem,body,send,this::lang,clock,this::stopped,sink,tr.primary);
            if(reply.response!=null){
                answer=OnlineTranslator.accept(reply.response,lines);by[0]=reply.by.providerName();
                story.merge(reply.response.optJSONObject("story"));cache.story(story.data.toString());
                tr.onlineFailure="";gem.route="";
            }else if(!reply.failure.isEmpty()){tr.onlineFailure=gem.problem(reply.failure);tr.onlineName=gem.providerName();}
            if(tr.record.getAsBoolean())TranslationLog.add(tr.fileHash,s.a,s.b,reply.response==null?reply.left?"late":"draft":by[0],
                reply.failure.isEmpty()?"ok":reply.failure,Tick.ms()-started,send.size());
        }catch(Exception e){tr.onlineFailure="장면 응답 확인 필요";tr.onlineName=gem.providerName();}
        gem.advance(s.b);if(stopped()&&answer.isEmpty()&&!send.isEmpty())return false;
        for(Cue c:all){
            Cue first=null;
            for(String k:new String[]{SubtitleTimeline.key(c.text)+"@"+c.a,SubtitleTimeline.key(c.text)})if(first==null&&!origin.getOrDefault(c.a,"").matches("source|dictionary|memory"))first=unique.get(k);
            String ko=result.get(c.a),engine=origin.getOrDefault(c.a,"draft"),lang=lang(c);
            boolean confirmed=first==null&&ko!=null;
            if(confirmed)tr.cacheLines++;
            if(first!=null){
                if(answer.containsKey(first.a)){
                    if("DeepL".equals(origin.get(c.a)))tr.replaced++;
                    ko=answer.get(first.a);confirmed=true;engine=by[0];
                }
                else if(ko==null)ko=result.get(first.a);
                if(!confirmed&&first==c&&c.a>=s.a&&!s.lines.isEmpty()&&!answer.isEmpty()
                    &&!(gem.chain!=null&&"DeepL".equals(origin.get(c.a))))carry.add(c);
            }
            // Fillers have nothing to translate. Other languages use the device pack, never the paid route.
            boolean device=ko==null&&(first!=null||!lang.equals("ja")&&!tr.sends(lang));
            if(device&&tr.local){
                try{if("ja".equals(lang)&&tr.primary!=null)ko=tr.primary.translate("ja",Lang.input(lang,c.text));}catch(Exception ignored){}
                if(ko!=null){tr.directCount++;engine="ONNX";}
                else if(tr.backup!=null&&!tr.cancel.stopped())try{ko=tr.backup.translate(lang,Lang.input(lang,c.text));if(ko!=null){tr.backupCount++;engine="ML Kit";}}catch(Exception ignored){}
            }
            if(ko==null){ko=c.text;tr.originals++;engine="원문";}
            if(c.a>=s.a)tr.tally(engine);
            if(confirmed&&first!=null){tr.onlineCount++;if(reply(by[0]))tr.gemLines++;else tr.assistLines++;}
            cache.put(c.a,c.b,c.text,ko,speaker(c,0),engine,confirmed?2:1);
            if(clock==null||DeadlineRouter.replace(c.a,clock.at(),shown.contains(c.a)))SubtitleTimeline.merge(out,Collections.singletonList(new Cue(c.a,c.b,ko,c.text)));
        }
        return true;
    }
    private boolean reply(String name){return gem.providerName().equals(name);}
    private String speakerOf(Cue c){return speakers.getOrDefault(c.a,"");}
    private JSONObject line(Cue c)throws JSONException{
        String lang=lang(c);JSONObject o=new JSONObject().put("s",speaker(c,0));
        // Japanese keeps its field name, so prompts and saved behaviour match 1.9.9.
        return "ja".equals(lang)?o.put("ja",Lang.input(lang,c.text)):o.put("lang",lang).put("src",Lang.input(lang,c.text));
    }
}
