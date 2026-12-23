package kr.moa.cine;
import java.util.*;
import org.json.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.RoutingTest.*;
import static kr.moa.cine.Subs.*;
class SegmentCache implements SubtitleTimeline.Memory {
    Map<String,String> memo=new HashMap<>();
    String story(){return "{}";}
    void story(String value){}
    JSONArray before(long t,int n){return new JSONArray();}
    public String recall(String text){return memo.get(SubtitleTimeline.key(text));}
    public void retain(long a,long b,String ja,String ko,String engine,int state){if(state==2)memo.put(SubtitleTimeline.key(ja),ko);}
    String confirmed(Cue c){return recall(c.text);}
    void put(long a,long b,String ja,String ko,String s,String engine,int state){retain(a,b,ja,ko,engine,state);}
}
public class SceneFlow {
    public static void main(String[] args)throws Exception{
        SegmentCache db=new SegmentCache();
        OnlineTranslator g=gem("");
        CaptionTranslator tr=new CaptionTranslator("ko",v->{},()->false,null,null);
        tr.online=g;tr.memory=db;
        int[] hits={0};
        g.transport=(url,key,b,ms)->{
            JSONObject msg=new JSONObject(b).getJSONArray("contents").getJSONObject(0);
            JSONArray input=new JSONObject(msg.getJSONArray("parts").getJSONObject(0).getString("text")).getJSONArray("lines");
            JSONArray out=new JSONArray();
            int n=++hits[0];
            if(n==1)check(input.length()==20);
            if(n==2)check(input.length()==4);
            for(int i=0;i<(n==1?17:input.length());i++){
                long id=input.getJSONObject(i).getLong("id");
                out.put(new JSONObject().put("id",id).put("ko","결과"+id));
            }
            return answer(new JSONObject().put("lines",out).toString());
        };
        Scenes s=Scenes.open(db,tr,0);
        ArrayList<Cue> items=new ArrayList<>(),out=new ArrayList<>();
        for(int i=0;i<20;i++)items.add(new Cue(i*1000,i*1000+900,"発話番号"+i));
        SceneBuilder.Scene a=new SceneBuilder.Scene(0,20000,items,Collections.emptyList());
        s.translate(a,out);check(s.carry.size()==3&&hits[0]==1);
        s.translate(new SceneBuilder.Scene(20000,21000,Collections.singletonList(new Cue(20000,20900,"次の発話")),Collections.emptyList()),out);
        check(hits[0]==2&&s.carry.isEmpty()&&db.memo.size()==21);
        s.translate(a,out);check(hits[0]==2);
        items.clear();items.add(new Cue(22000,22900,"うん！"));items.add(new Cue(23000,23400,"えーと、"));
        s.translate(new SceneBuilder.Scene(22000,24000,items,Collections.emptyList()),out);
        check(hits[0]==2);
        int before=hits[0];s=Scenes.open(db,tr,0);
        for(int i=0;i<800;i++){
            long t=4500L*i;items.clear();items.add(new Cue(t,t+3400,"固有の台詞番号"+i));
            s.feed(items,t+4500,3600000,i==799,120);
        }
        check(hits[0]>before&&hits[0]-before<=200&&db.memo.size()>=821);
        System.out.println("PASS 17+3 partial replay, memory, fillers, 800 synthetic lines mock transport requests="+(hits[0]-before));
    }
}
