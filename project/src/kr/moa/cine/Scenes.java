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
    final TreeMap<Long,String> speakers=new TreeMap<>();
    java.util.function.LongSupplier clock;
    java.util.function.BooleanSupplier retired=()->false;
    final Set<Long> shown=new HashSet<>();
    int who=1;long prev;float pitch;
    static Scenes open(SegmentCache c,CaptionTranslator t,long from){
        if(c==null||!(t.online instanceof OnlineTranslator)||((OnlineTranslator)t.online).provider!=3)return null;
        return new Scenes(c,t,from);
    }
    Scenes(SegmentCache c,CaptionTranslator t,long from){
        cache=c;tr=t;gem=(OnlineTranslator)t.online;story=new StoryState(c.story());builder=new SceneBuilder(from);
    }
    String speaker(Cue c,float hz){
        if(!speakers.containsKey(c.a)){
            if(prev>0&&(c.a-prev>950||c.a-prev>150&&pitch>0&&hz>0&&Math.abs(hz-pitch)>45))who=3-who;
            if(hz>0)pitch=hz;prev=c.b;speakers.put(c.a,"S"+who);
        }
        return speakers.get(c.a);
    }
    long feed(ArrayList<Cue> rows,long edge,long total,boolean end,float hz){
        for(Cue c:rows)speaker(c,hz);
        List<SceneBuilder.Scene> ready=builder.feed(rows,edge,end,total>0&&total<=15000);rows.clear();
        for(SceneBuilder.Scene s:ready){
            if(tr.cancel.stopped())break;
            translate(s,rows);
        }
        Speech.paginate(rows);return builder.edge;
    }
    void translate(SceneBuilder.Scene s,ArrayList<Cue> out){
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
        for(Cue c:all){
            String k=SubtitleTimeline.key(c.text),known=tr.known(c.text);
            if(known!=null)result.put(c.a,known);
            else if(!Japanese.translationInput(c.text).isEmpty()&&!k.isEmpty())unique.putIfAbsent(k,c);
        }
        Map<Long,String> answer=new HashMap<>();
        List<Cue> send=new ArrayList<>(unique.values());
        if(!send.isEmpty())try{
            JSONArray lines=new JSONArray(),after=new JSONArray();
            for(Cue c:send)lines.put(new JSONObject().put("id",c.a).put("s",speaker(c,0)).put("ja",Japanese.translationInput(c.text)));
            for(Cue c:s.after)after.put(new JSONObject().put("s",speaker(c,0)).put("ja",c.text));
            JSONObject body=new JSONObject().put("story",story.confirmed(tr.personal)).put("before",cache.before(s.a,8)).put("lines",lines).put("after",after);
            JSONObject response=DeadlineRouter.run(gem,body,send,clock,()->tr.cancel.stopped()||retired.getAsBoolean(),(c,text)->{
                result.put(c.a,text);
                boolean deep=!gem.draftReason.isEmpty();
                if(deep){
                    tr.deepCount++;tr.lastSwitch=gem.draftReason;
                    if("표시 임박".equals(gem.draftReason))tr.lateLines++;else tr.errorLines++;
                    gem.route="DeepL 대신 번역 중";
                }else tr.directCount++;
                cache.put(c.a,c.b,c.text,text,speaker(c,0),deep?"DeepL":"ONNX",1);
                if(clock!=null&&tr.partial!=null){
                    ArrayList<Cue> draft=new ArrayList<>();draft.add(new Cue(c.a,c.b,text,c.text));Speech.paginate(draft);
                    shown.add(c.a);tr.partial.publish(draft,c.b);
                }
            },tr.primary);
            if(response!=null){
                answer=OnlineTranslator.accept(response,lines);
                story.merge(response.optJSONObject("story"));cache.story(story.data.toString());
                tr.onlineFailure="";gem.route="";
            }else{tr.onlineFailure=gem.problem();tr.onlineName="Gemini";}
        }catch(Exception ignored){tr.onlineFailure="장면 응답 확인 필요";}
        gem.advance(s.b);if(retired.getAsBoolean()&&answer.isEmpty())return;
        for(Cue c:all){
            String k=SubtitleTimeline.key(c.text);
            Cue first=unique.get(k);String ko=result.get(c.a);
            boolean confirmed=first==null&&ko!=null;
            if(first!=null){
                if(answer.containsKey(first.a)){ko=answer.get(first.a);confirmed=true;}
                else if(ko==null)ko=result.get(first.a);
                if(!confirmed&&first==c&&c.a>=s.a&&!answer.isEmpty())carry.add(c);
            }
            if(ko==null&&first!=null){
                try{if(tr.primary!=null)ko=tr.primary.translate("ja",Japanese.translationInput(c.text));}catch(Exception ignored){}
                if(ko!=null)tr.directCount++;
                else if(tr.backup!=null&&!tr.cancel.stopped())try{ko=tr.backup.translate("ja",Japanese.translationInput(c.text));if(ko!=null)tr.backupCount++;}catch(Exception ignored){}
            }
            if(ko==null){ko=c.text;tr.originals++;}
            if(confirmed&&first!=null){tr.onlineCount++;tr.gemLines++;}
            cache.put(c.a,c.b,c.text,ko,speaker(c,0),confirmed?(first==null?"memory":"Gemini"):"draft",confirmed?2:1);
            if(clock==null||DeadlineRouter.replace(c.a,clock.getAsLong(),shown.contains(c.a)))SubtitleTimeline.merge(out,Collections.singletonList(new Cue(c.a,c.b,ko,c.text)));
        }
    }
}
