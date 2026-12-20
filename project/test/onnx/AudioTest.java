package kr.moa.cine;

import java.util.*;
import java.nio.*;
import java.net.SocketTimeoutException;
import org.json.*;

public class AudioTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static String answer(String text)throws Exception{
        return new JSONObject().put("modelVersion","gemini-mock").put("candidates",
            new JSONArray().put(new JSONObject().put("content",OnlineTranslator.parts(text)))).toString();
    }
    public static void main(String[] args)throws Exception{
        boolean[] cancel={false};
        OnlineTranslator tr=new OnlineTranslator(3,"mock-secret","",1,Collections.emptyMap(),()->cancel[0]);
        check(!OnlineTranslator.config("gemini-2.5-pro",true,null).has("thinkingConfig"));
        check(OnlineTranslator.config("gemini-2.5-flash",false,null).getJSONObject("thinkingConfig").getInt("thinkingBudget")==0);
        tr.catalog=new HashSet<>(Arrays.asList(OnlineTranslator.PREFERRED));
        StringBuilder localText=new StringBuilder();
        Engine fallbackAsr=new Engine(){
            void onText(long a,long b,byte[] bytes){
                check(a>=5000&&b<=9000);localText.append(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
            }
            void onProgress(long a,long b){}
        };
        int[] calls={0},published={0};
        tr.transport=(url,auth,body,ms)->{
            check(ms==12000&&!body.contains(auth)&&!url.contains(auth));
            JSONObject obj=new JSONObject(body),cfg=obj.getJSONObject("generationConfig");
            check(!cfg.has("temperature")&&cfg.has("responseSchema")&&cfg.getJSONObject("thinkingConfig").getString("thinkingLevel").equals("minimal"));
            check(cfg.getString("responseMimeType").equals("application/json"));
            JSONArray parts=obj.getJSONArray("contents").getJSONObject(0).getJSONArray("parts");
            JSONObject audio=parts.getJSONObject(1).getJSONObject("inlineData");
            check(audio.getString("mimeType").equals("audio/wav"));
            ByteBuffer b=ByteBuffer.wrap(Base64.getDecoder().decode(audio.getString("data"))).order(ByteOrder.LITTLE_ENDIAN);
            check(b.getInt(0)==0x46464952&&b.getInt(4)==b.limit()-8&&b.getShort(20)==1&&b.getShort(22)==1);
            check(b.getInt(24)==16000&&b.getShort(34)==16&&b.getInt(40)==b.limit()-44&&b.limit()<=128044);
            if(calls[0]==0){
                check(b.limit()>=112044);
                float[] pcm=new float[(b.limit()-44)/2];
                for(int j=0;j<pcm.length;j++)pcm[j]=b.getShort(44+2*j)/32768f;
                check(fallbackAsr.recognizePcm(pcm,"downloads/ggml-base-q5_1.bin",5000)==0);
                check(localText.length()>0);
            }
            String ctx=parts.getJSONObject(0).getString("text");
            if(calls[0]>0)check(ctx.contains("시험"+calls[0]));
            if(calls[0]>2)check(!ctx.contains("시험1"));
            int n=++calls[0];
            return answer(new JSONObject().put("ja","テスト"+n).put("ko","시험"+n).toString());
        };
        GeminiStream stream=new GeminiStream(tr,0,(rows,t)->{
            for(Subs.Cue c:rows){
                int n=++published[0];
                check(c.source.equals("テスト"+n)&&c.text.equals("시험"+n)&&c.a<c.b&&c.b<=t);
            }
        });
        check(stream.analyze(0,"gemini-ja","live/ja",0,0,0,false)==0);
        check(published[0]>=2&&calls[0]==published[0]);
        System.out.println("PASS native WAV windows / context / paired captions "+published[0]);
        calls[0]=0;tr.batchMode=true;
        tr.transport=(url,auth,body,ms)->{
            check(ms==25000);
            if(++calls[0]<=2)throw new OnlineTranslator.HttpStatus(503);
            check(url.contains(calls[0]==3?"3.1-flash-lite:":"3.5-flash-lite:"));
            return answer("성공");
        };
        check("성공".equals(tr.translate("ja","成功"))&&tr.modelUsed.equals(OnlineTranslator.PREFERRED[1]));
        check("성공".equals(tr.translate("ja","成功"))&&calls[0]==4&&tr.resolved.equals("gemini-mock"));
        calls[0]=0;tr.batchMode=false;tr.catalog=Collections.singleton(OnlineTranslator.PREFERRED[0]);
        tr.transport=(url,auth,body,ms)->{check(ms==12000);calls[0]++;throw new SocketTimeoutException();};
        int[] local={0},remote={0};
        GeminiStream recovery=new GeminiStream(tr,0,(rows,t)->{if(!rows.isEmpty()&&rows.get(0).text.equals("복구"))remote[0]++;});
        recovery.local=(pcm,a,b)->{local[0]++;check(a==14000&&b==17500);return new ArrayList<>();};
        recovery.samples(new float[56000]);recovery.onText(14000,17500,null);recovery.onProgress(17500,22000);
        check(local[0]==1&&calls[0]==1&&tr.reason().equals("timeout"));
        tr.transport=(url,auth,body,ms)->answer(new JSONObject().put("ja","復帰").put("ko","복구").toString());
        recovery.samples(new float[56000]);recovery.onText(17500,21000,null);recovery.onProgress(21000,22000);
        check(remote[0]==1&&tr.transportFailures==0);
        tr.transport=(url,auth,body,ms)->{calls[0]++;cancel[0]=true;throw new OnlineTranslator.HttpStatus(503);};
        check(tr.translate("ja","確認")==null&&calls[0]==2);
        System.out.println("PASS 503, Lite, timeout, cancellation, segment fallback and recovery");
    }
}
