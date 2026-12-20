package kr.moa.cine;
import java.util.*;
import java.net.SocketTimeoutException;
import org.json.*;
import static kr.moa.cine.AudioTest.*;
import static kr.moa.cine.OnlineTranslator.*;
import static kr.moa.cine.RoutingTest.*;

public class OrderTest {
    public static void main(String[] args)throws Exception{
        for(int i=0;i<5;i++){
            SharedPreferences m=new SharedPreferences();
            m.edit().putBoolean("online19",i!=3).putBoolean("liveOnline192",true).putBoolean("liveGenAi194",i==0)
                .putInt("provider19",3).putBoolean("dualLive196",i==1||i==2).putInt("dualLiveOrder197",i==1?1:0).apply();
            OnlineKey.upgrade(m);m.edit().putBoolean("ok198.voice.true",true).apply();
            OnlineKey.save(m,1,"fake:fx","",true);OnlineKey.upgrade(m);
            check(m.getString("liveMode198","").equals(new String[]{"voice","auto","fast","offline","auto"}[i]));
            check(m.getBoolean("ok198.voice.true",false)&&m.getBoolean("liveGenAi194",false)==(i==0));
        }
        SharedPreferences p=new SharedPreferences();
        OnlineKey.save(p,1,"fake:fx","",true);
        p.edit().putInt("dualLiveOrder197",1).apply();
        OnlineKey.save(p,3,"dummy","",true);
        check(OnlineKey.order(p)==1&&!OnlineKey.dual(p,true));
        p.edit().putBoolean("dualLive196",true).putBoolean("liveGenAi194",true).apply();
        String rev=OnlineKey.revision(p);
        for(int code:new int[]{200,503,500,502,504,429,400,401,403,404,0,418,-1,-2}){
            OnlineTranslator g=OnlineKey.route(p,true,()->false,Collections.emptyMap());
            check(g.provider==3&&g.peer.provider==1);
            g.catalog=Collections.singleton(PREFERRED[0]);
            Deep d=new Deep();int[] calls={0};g.peer.transport=d;
            g.transport=(u,k,b,ms)->{
                calls[0]++;check(ms==6000&&b.contains("新しい話"));
                if(code==0)throw new SocketTimeoutException();
                if(code!=200)throw new HttpStatus(code);
                return answer("성공");
            };
            if(code==-1)g.openUntil=System.nanoTime()+1000000000L;
            if(code==-2)g.store.put("geminiBlockedUntil",""+(System.currentTimeMillis()+DAY));
            String out=g.translate("ja","新しい話");
            check(calls[0]==(code<0?0:1));
            if(code==200||code==418)check(d.get==0&&d.post==0&&(code==200?"성공".equals(out):out==null));
            else{
                check("딥엘".equals(out)&&d.post==1&&d.text.equals("新しい話")&&g.notice().contains("DeepL 성공"));
                check(g.notice().contains("설정 확인 필요")==settingsError("http_"+code));
            }
            p.edit().remove("geminiBlockedUntil").remove("deepUsageAt").apply();
        }
        p.edit().putInt("dualLiveOrder197",0).apply();
        check(!rev.equals(OnlineKey.revision(p)));
        OnlineTranslator first=OnlineKey.route(p,true,()->false,Collections.emptyMap());
        check(first.provider==1&&first.peer.provider==3);
        Deep normal=new Deep();first.transport=normal;
        first.peer.transport=(u,k,b,ms)->{throw new AssertionError();};
        check("딥엘".equals(first.translate("ja","原文"))&&first.notice().contains("잔량 주의"));
        Deep zero=new Deep();zero.count=10000;OnlineTranslator exhausted=deep(zero);
        check(exhausted.translate("ja","原文")==null&&zero.post==0&&exhausted.notice().contains("남은 0자"));
        OnlineTranslator dev=new OnlineTranslator(1,"dummy","",0,Collections.emptyMap(),()->false);
        int[] hosts={0};
        dev.transport=(u,k,b,ms)->{
            if(++hosts[0]==1){check(u.startsWith("https://api.deepl.com/"));throw new HttpStatus(403);}
            check(u.startsWith("https://api-free.deepl.com/"));return normal.post(u,k,b,ms);
        };
        check("딥엘".equals(dev.translate("ja","原文"))&&"딥엘".equals(dev.translate("ja","原文"))&&hosts[0]==3);
        check(FREE.equals(dev.store.get("deeplHost")));
        OnlineTranslator audio=gem("");int[] count={0};
        audio.transport=(u,k,b,ms)->{
            if(++count[0]==1)throw new HttpStatus(503);
            return answer(new JSONObject().put("ja","次").put("ko","복귀").toString());
        };
        OnlineTranslator backup=OnlineKey.audioBackup(p,()->false,Collections.emptyMap());
        check(backup.provider==1&&backup.peer==null);
        Deep local=new Deep();backup.transport=local;
        CaptionTranslator cap=new CaptionTranslator("ko",s->{},()->false,null,new Faults.Backup());
        cap.live=true;cap.online=backup;
        List<String> output=new ArrayList<>();
        GeminiStream stream=new GeminiStream(audio,0,(rows,end)->output.add(rows.get(0).text));
        stream.local=(pcm,a,b)->{
            check(a==0&&b==3500);
            ArrayList<Subs.Cue> rows=new ArrayList<>();
            rows.add(new Subs.Cue(a,b,"新しい話です。"));cap.apply(rows,"ja");return rows;
        };
        for(int i=0;i<2;i++){
            stream.samples(new float[56000]);stream.onText(3500*i,3500*(i+1),null);stream.onProgress(3500*(i+1),7000);
        }
        check(output.equals(Arrays.asList("딥엘","복귀"))&&local.post==1&&count[0]==2);
        p.edit().remove("dualLive196").apply();
        check(OnlineKey.audioBackup(p,()->false,Collections.emptyMap())==null);
        System.out.println("PASS order save/revision, DeepL call counts, statuses, zero credit, host switch and one audio fallback + recovery");
    }
}
