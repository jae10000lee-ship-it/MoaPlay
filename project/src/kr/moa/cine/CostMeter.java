package kr.moa.cine;
import org.json.JSONObject;
// Persist only per-video aggregate counters and accrued estimates.
final class CostMeter {
    final OnlineTranslator.Store store;
    final String name;
    long edge;
    CostMeter(OnlineTranslator.Store s,String video,long from){store=s;name="bill196."+video;edge=from;}
    static final String[] MODELS={"gemini-3.5-flash-lite","gemini-3.6-flash","gemini-3.1-flash-lite","DeepL","gpt-4.1-mini","Google Cloud"};
    static String defaults(int i){
        switch(i){
            case 0:return "0.30 0.30 2.50 0.03";
            case 1:return System.currentTimeMillis()<1798761600000L?"0.75 0.75 3.75 0.075":"1.5 1.5 7.5 0.15";
            case 2:return "0.25 0.50 1.50 0.025";
            default:return "";
        }
    }
    static double[] prices(int i,String custom){
        String value=custom.isEmpty()?defaults(i):custom;
        if(value.isEmpty())return null;
        String[] cells=value.trim().split("\\s+");
        if(cells.length!=(i==3||i==5?1:4))throw new IllegalArgumentException();
        double[] out=new double[4];
        for(int k=0;k<cells.length;k++){
            out[k]=Double.parseDouble(cells[k]);
            if(!Double.isFinite(out[k])||out[k]<0||out[k]>1000000)throw new IllegalArgumentException();
        }
        return out;
    }
    static JSONObject read(String s){try{return new JSONObject(s);}catch(Exception ignored){return new JSONObject();}}
    void advance(long to){
        if(to<=edge||to==Long.MAX_VALUE)return;
        synchronized(CostMeter.class){
            try{
                JSONObject root=read(store.get(name));
                root.put("ms",root.optLong("ms")+to-edge);edge=to;store.put(name,root.toString());
            }catch(org.json.JSONException ignored){}
        }
    }
    void record(String model,JSONObject usage,boolean audio){
        long total=usage.optLong("promptTokenCount"),cache=Math.min(total,usage.optLong("cachedContentTokenCount"));
        long sound=audio?total-cache:0;
        org.json.JSONArray parts=usage.optJSONArray("promptTokensDetails");
        if(parts!=null)for(int j=0;j<parts.length();j++){
            JSONObject part=parts.optJSONObject(j);
            if(part!=null&&"AUDIO".equals(part.optString("modality")))sound=Math.min(total-cache,part.optLong("tokenCount"));
        }
        charge(model,total-cache-sound,sound,usage.optLong("candidatesTokenCount")+usage.optLong("thoughtsTokenCount"),cache);
    }
    void characters(String model,long chars){charge(model,chars,0,0,0);}
    void charge(String model,long in,long audio,long out,long cache){
        synchronized(CostMeter.class){
            try{
                JSONObject root=read(store.get(name)),row=root.optJSONObject(model);
                if(row==null)row=new JSONObject();
                long[] counts={in,audio,out,cache};
                for(int k=0;k<4;k++)row.put("n"+k,row.optLong("n"+k)+counts[k]);
                int i=0;
                while(i<MODELS.length&&!model.equals(MODELS[i])&&!model.startsWith(MODELS[i]+"-"))i++;
                double[] price=i<MODELS.length?prices(i,store.get("rate196."+i)):null;
                if(price==null)row.put("unknown",true);
                else{
                    double cost=0;
                    for(int k=0;k<4;k++)cost+=counts[k]*price[k]/1000000;
                    if(model.startsWith("gemini-"))Limits.charge(store,cost);
                    row.put("usd",row.optDouble("usd",0)+cost);
                }
                root.put(model,row);store.put(name,root.toString());
            }catch(org.json.JSONException|IllegalArgumentException ignored){}
        }
    }
    static String report(String saved){
        JSONObject root=read(saved);
        long ms=root.optLong("ms");
        StringBuilder s=new StringBuilder();double all=0;boolean missing=false,priced=false;
        java.util.Iterator<String> keys=root.keys();
        while(keys.hasNext()){
            String m=keys.next();JSONObject r=root.optJSONObject(m);if(r==null)continue;
            double usd=r.optDouble("usd",0);all+=usd;
            boolean chars=m.equals("DeepL")||m.equals("Google Cloud");
            s.append("\n").append(m).append(" · ").append(r.optLong("n0")+r.optLong("n1")+r.optLong("n2")+r.optLong("n3")).append(chars?"자":"토큰");
            if(r.optBoolean("unknown")){s.append(" · 미산정분 있음");missing=true;}
            if(r.has("usd")){
                priced=true;
                s.append(String.format(java.util.Locale.US," · $%.6f",usd));
                if(ms>0)s.append(String.format(java.util.Locale.US," (1시간 $%.4f)",usd*3600000/ms));
            }
        }
        if(s.length()==0)return "이 영상의 온라인 사용 기록이 없습니다.";
        if(!priced)return "비용 미산정 · 단가 설정 필요"+s;
        return String.format(java.util.Locale.US,"누적 $%.6f%s · 처리 %.1f분",all,missing?" (단가 미설정분 제외)":"",ms/60000.0)
            +(ms>0?String.format(java.util.Locale.US,"\n영상 1시간 환산 $%.4f",all*3600000/ms):"")+s;
    }
    static long input,output,thoughts,cached;
    static synchronized void add(JSONObject usage){
        input+=usage.optLong("promptTokenCount");
        output+=usage.optLong("candidatesTokenCount");
        thoughts+=usage.optLong("thoughtsTokenCount");
        cached+=usage.optLong("cachedContentTokenCount");
    }
    static synchronized String json(){return "["+input+","+output+","+thoughts+","+cached+"]";}
    static synchronized String summary(){
        return "Gemini 사용량 · 앱 실행 이후 응답 기준\n입력 "+input+" · 출력 "+output+" · 추론 "+thoughts+" · 캐시 "+cached+" 토큰";
    }
}
