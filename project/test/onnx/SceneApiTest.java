package kr.moa.cine;
import java.util.*;
import org.json.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.RoutingTest.*;
import static kr.moa.cine.OnlineTranslator.*;
public class SceneApiTest {
 public static void main(String[] args)throws Exception{
    StoryState story=new StoryState("{}");
    JSONObject update=new JSONObject("{names:[{ja:'花子',ko:'하나코'}]}");
    story.merge(update);check(story.prompt().isEmpty());story.merge(update);check(story.prompt().contains("花子"));
    JSONArray req=new JSONArray(),res=new JSONArray();
    for(int i=1;i<=20;i++){
        req.put(new JSONObject().put("id",i).put("ja","話"+i));
        if(i<=17)res.put(new JSONObject().put("id",i).put("ko","대화"+i));
    }
    JSONObject payload=new JSONObject().put("lines",req).put("before",new JSONArray());
    OnlineTranslator g=gem("");int[] calls={0};
    g.transport=(url,key,b,ms)->{check(ms==20000&&b.contains("responseSchema")&&!b.contains("temperature"));calls[0]++;return answer(new JSONObject().put("lines",res).toString());};
    check(accept(g.sceneBatch(payload),req).size()==17&&calls[0]==1);
    check(g.stored("gemTotal."+Limits.day())==1);
    OnlineTranslator audio=gem("");
    audio.transport=(url,key,b,ms)->{check(ms==20000&&b.contains("audio/aac")&&b.contains("responseSchema")&&b.contains("inlineData"));return answer("{lines:[]}");};
    check(audio.audioScene(payload,new byte[]{1,2,3})!=null);
    g.catalog=Collections.singleton(PREFERRED[0]);
    g.transport=(url,key,b,ms)->{
        HttpStatus e=new HttpStatus(429);
        e.parse(null,new JSONObject("{details:[{violations:[{quotaId:'GenerateRequestsPerDayPerProjectPerModel-FreeTier'}]}]}"));throw e;
    };
    check(g.sceneBatch(payload)==null&&"daily".equals(g.last)&&g.stored("block198."+PREFERRED[0])>System.currentTimeMillis());
    check(!DeadlineRouter.replace(5000,6000,true)&&DeadlineRouter.replace(8000,6000,true));
    for(int wait:new int[]{3000,6000,30000}){
        int deep=0;long[] lag=new long[800];
        for(int i=0;i<800;i++){
            long start=8000+i*4500L,requestAt=Math.max(0,start-28000);
            boolean draft=DeadlineRouter.due(start,requestAt+wait);
            if(draft)deep++;
            lag[i]=Math.max(0,(draft?start-1500+800:requestAt+wait)-start);
        }
        Arrays.sort(lag);check(lag[759]<=300&&(wait==30000?deep==800:deep<=80));
        System.out.println("SIMULATED lead up to 28s, DeepL latency 800ms, Gemini "+wait+"ms, drafts "+deep+" p95 "+lag[759]+"ms");
    }
    System.out.println("PASS scene schema, partial acceptance, story, daily quota");
 }
}
