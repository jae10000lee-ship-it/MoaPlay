package kr.moa.cine;
import java.util.*;
import java.net.SocketTimeoutException;
import org.json.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.OnlineTranslator.*;

public class RoutingTest {
    static OnlineTranslator gem(String id){
        OnlineTranslator tr=NetworkTest.mock(id,PREFERRED);
        tr.catalog=new HashSet<>(Arrays.asList(PREFERRED));
        tr.catalog.add(BATCH);return tr;
    }
    static class Deep implements Transport {
        int get,post,status,count;String ctx,text;
        public String get(String u,String auth,int t)throws Exception{
            check(u.endsWith("/v2/usage")&&auth.equals("DeepL-Auth-Key fake:fx"));get++;
            return new JSONObject().put("character_limit",10000).put("character_count",count).toString();
        }
        public String post(String u,String k,String b,int ms)throws Exception{
            post++;text=new JSONObject(b).getJSONArray("text").getString(0);ctx=new JSONObject(b).optString("context");
            if(status!=0)throw new HttpStatus(status);
            return new JSONObject().put("translations",new JSONArray().put(new JSONObject().put("text","딥엘"))).toString();
        }
    }
    static OnlineTranslator deep(Deep d){
        OnlineTranslator t=new OnlineTranslator(1,"fake:fx","",0,Collections.emptyMap(),()->false);t.transport=d;return t;
    }
    public static void main(String[] args)throws Exception{
        check(gem("").pickModel("").equals(PREFERRED[0]));
        OnlineTranslator batch=gem("");batch.batchMode=true;check(batch.pickModel("").equals(BATCH));
        for(boolean mode:new boolean[]{true,false})for(int code:new int[]{500,502,503,504,0}){
            OnlineTranslator t=gem(BATCH);t.batchMode=mode;int[] n={0};
            t.transport=(u,k,b,ms)->{
                if(++n[0]==1){if(code==0)throw new SocketTimeoutException();throw new HttpStatus(code);}
                check(u.endsWith("/"+(n[0]==2?PREFERRED[0]:BATCH)+":generateContent"));return answer("정상");
            };
            check("정상".equals(t.translate("ja","文"))&&t.notice().contains("일시 오류")&&!t.modelChanged);
            check("정상".equals(t.translate("ja","文"))&&n[0]==3&&t.notice().isEmpty());
        }
        OnlineTranslator gone=NetworkTest.mock(PREFERRED[0],PREFERRED);
        check("성공".equals(gone.translate("ja","文"))&&gone.notice().contains("HTTP 404"));
        OnlineTranslator one=gem(BATCH);one.testOnly=true;int[] calls={0};
        one.transport=(u,k,b,ms)->{calls[0]++;check(u.contains(BATCH));throw new HttpStatus(503);};
        check(one.translate("ja","文")==null&&calls[0]==1&&one.httpCode==503);
        Deep d=new Deep();d.status=456;d.count=7000;
        OnlineTranslator t=deep(d);t.peer=gem("");t.peer.transport=(u,k,b,ms)->answer("제미나이");
        check("제미나이".equals(t.translate("ja","話","0\n1\n2\n3\n4\n5\n6\n7\n8"))&&d.get==2&&d.post==1&&d.ctx.equals("1\n2\n3\n4\n5\n6\n7\n8"));
        check(t.notice().contains("456")&&t.notice().contains("3,000자"));
        check("제미나이".equals(t.translate("ja","話"))&&d.get==2&&d.post==1);
        Deep low=new Deep();low.count=9501;t=deep(low);t.peer=gem("");t.peer.transport=(u,k,b,ms)->answer("전환");
        check("전환".equals(t.translate("ja","話"))&&low.get==1&&low.post==0);
        for(int code:new int[]{429,503}){
            Deep backup=new Deep();OnlineTranslator g=gem(BATCH);g.batchMode=true;g.peer=deep(backup);
            g.transport=(u,k,b,ms)->{throw new HttpStatus(code);};
            check("딥엘".equals(g.translate("ja","話"))&&backup.post==1);
        }
        CostMeter m=new CostMeter(t.store,"test",0);
        m.record(PREFERRED[0],new JSONObject().put("promptTokenCount",1000000).put("candidatesTokenCount",500000).put("thoughtsTokenCount",500000),false);
        m.advance(1800000);m.advance(1800000);
        check(CostMeter.report(t.store.get("bill196.test")).contains("$5.6000"));
        check(t.store.get("bill196.other").isEmpty());
        System.out.println("PASS temporary warning + restore, model test, DeepL 456, quota, eight lines, scene fallback and USD/hour");
    }
}
