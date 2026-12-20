package kr.moa.cine;
import java.util.*;
import java.net.*;
import org.json.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.OnlineTranslator.*;

public class NetworkTest {
    static OnlineTranslator mock(String id,String... models){
        OnlineTranslator tr=new OnlineTranslator(3,"test-secret",id,0,Collections.emptyMap(),()->false);
        tr.transport=new Transport(){
            public String get(String u,String k,int ms)throws Exception{
                check(!u.contains(k)&&u.contains("pageSize=200"));
                JSONArray list=new JSONArray();
                for(String model:models)list.put(new JSONObject().put("name","models/"+model).put("supportedGenerationMethods",new JSONArray().put("generateContent")));
                return new JSONObject().put("models",list).toString();
            }
            public String post(String url,String k,String body,int ms)throws Exception{
                if(url.contains(PREFERRED[0]))throw new HttpStatus(404);
                return answer("성공");
            }
        };
        return tr;
    }
    public static void main(String[] args)throws Exception{
        check(mock("",PREFERRED).pickModel("").equals(PREFERRED[0]));
        check(mock("",PREFERRED[1]).pickModel("").equals(PREFERRED[1]));
        check(mock(PREFERRED[2],PREFERRED).pickModel("").equals(PREFERRED[2]));
        OnlineTranslator empty=mock("");check(empty.translate("ja","文")==null&&empty.reason().equals("no_model"));
        OnlineTranslator tr=mock("",PREFERRED);
        check("성공".equals(tr.translate("ja","文"))&&tr.modelUsed.equals(PREFERRED[1]));
        int[] n={0};
        tr.transport=(u,k,b,m)->{if(++n[0]==1){HttpStatus e=new HttpStatus(429);e.parse("2",new JSONObject());throw e;}return answer("성공");};
        long start=System.nanoTime();
        check("성공".equals(tr.translate("ja","文"))&&n[0]==2&&System.nanoTime()-start>=2000000000L);
        HttpStatus r=new HttpStatus(429);
        r.parse(null,new JSONObject().put("details",new JSONArray().put(new JSONObject().put("@type","google.rpc.RetryInfo").put("retryDelay","3s"))));
        check(r.retryAfterMs==3000);
        for(int code:new int[]{400,401,403}){
            OnlineTranslator a=mock("",PREFERRED);a.pickModel("");n[0]=0;
            a.transport=(u,k,b,m)->{n[0]++;throw new HttpStatus(code);};
            check(a.translate("ja","文")==null&&n[0]==1&&a.disabled==(code!=400));
        }
        tr.catalog=Collections.singleton(PREFERRED[1]);n[0]=0;tr.transport=(u,k,b,m)->{n[0]++;throw new SocketTimeoutException();};
        for(int i=0;i<4;i++)tr.translate("ja","文");
        check(tr.reason().equals("circuit")&&n[0]==3);
        tr.openUntil=System.nanoTime()-1;tr.transport=(u,k,b,m)->answer("성공");
        check("성공".equals(tr.translate("ja","文"))&&tr.openUntil==0);
        tr.transport=(u,k,b,m)->{HttpStatus h=new HttpStatus(429);h.message="requests per day";throw h;};
        tr.translate("ja","文");check(tr.stored("block198."+tr.modelUsed)>System.currentTimeMillis());
        check(header("https://translation.googleapis.com/v3/projects/",0).equals("Authorization"));
        OnlineTranslator basic=new OnlineTranslator(0,"fake-key","",0,Collections.emptyMap(),()->false);
        basic.transport=(u,k,b,m)->{
            check(header(u,0).equals("x-goog-api-key")&&!b.contains(k)&&!u.contains(k)&&k.equals("fake-key"));
            return new JSONObject().put("data",new JSONObject().put("translations",new JSONArray().put(new JSONObject().put("translatedText","성공")))).toString();
        };
        check("성공".equals(basic.translate("ja","文")));
        System.out.println("PASS model catalog, 404, 429 + Retry-After, daily limit, circuit recovery, Google v2/v3");
    }
}
