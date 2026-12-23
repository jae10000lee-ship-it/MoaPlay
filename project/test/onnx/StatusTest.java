package kr.moa.cine;
import org.json.*;
import java.util.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.RoutingTest.*;
public class StatusTest {
    public static void main(String[] args)throws Exception{
        Indicator x=new Indicator();
        check(!x.show(0,1)&&x.show(1,1));x.touch(100);
        check(x.show(0,3099)&&!x.show(0,3100)&&!x.show(2,101));
        x.observe(4000,"daily");x.observe(6500,"daily");
        check(x.show(2,6550)&&!x.show(2,7001)&&!x.show(3,4100));
        SharedPreferences p=new SharedPreferences();
        p.edit().putString("liveMode198","auto").putBoolean("protect199",true).putInt("liveService198",1)
         .putBoolean("dualText198",true).putString("onlineSecret1","mock").putString("onlineSecret3","mock").apply();
        check(!OnlineKey.dual(p,true)&&OnlineKey.primary(p,true)==3);
        check(!DeadlineRouter.due(3500,0)&&DeadlineRouter.due(1500,0));
        // 503 now waits for a line 30 s ahead, so the router clock runs faster here.
        for(int code:new int[]{200,401,503,429}){
            Tick.rate=code==503?40:1;
            Deep d=new Deep();OnlineTranslator g=gem("");g.peer=deep(d);
            g.transport=(url,k,b,t)->{
                if(code!=200)throw new OnlineTranslator.HttpStatus(code);
                Thread.sleep(160);return answer("{lines:[{id:1,ko:'정상'}]}");
            };
            JSONObject body=new JSONObject("{lines:[{id:1,ja:'試験'}],before:[]}");
            List<Subs.Cue> lines=Collections.singletonList(new Subs.Cue(code==503?30000:1,35000,"試験"));
            DeadlineRouter.run(g,body,lines,()->0L,()->false,(row,text)->{},null);
            check(d.post==(code==429?1:0));
        }
        System.out.println("PASS 3s hide, errors, protected routing, Gemini grace, 401/503/429");
    }
}
