package kr.moa.cine;
import org.json.JSONObject;
// Process totals, no price assumptions, no keys or audio.
final class CostMeter {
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
