package kr.moa.cine;
import java.util.*;
import java.text.SimpleDateFormat;
final class Limits {
    static String day(){
        SimpleDateFormat fmt=new SimpleDateFormat("yyyyMMdd",Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        return fmt.format(new Date());
    }
    static long number(OnlineTranslator.Store store,String k){try{return Long.parseLong(store.get(k));}catch(Exception e){return 0;}}
    static void add(OnlineTranslator.Store s,String k,long v){s.put(k,Long.toString(number(s,k)+v));}
    static synchronized void count(OnlineTranslator.Store store,String model){
        String date=day();add(store,"gemReq."+model+"."+date,1);add(store,"gemTotal."+date,1);
    }
    static synchronized boolean blocked(OnlineTranslator.Store s){
        String d=day();
        for(String prefix:new String[]{d,d.substring(0,6)}){
            long cap=number(s,prefix.length()==8?"dayWon":"monthWon");
            if(cap>0&&number(s,"wonMicros."+prefix)/1000000>=cap)return true;
        }
        return false;
    }
    static synchronized void charge(OnlineTranslator.Store s,double usd){
        long fx=number(s,"fx198");long value=Math.round(usd*(fx>0?fx:1400)*1e6);
        String date=day();add(s,"wonMicros."+date,value);add(s,"wonMicros."+date.substring(0,6),value);
    }
    static synchronized void deep(OnlineTranslator.Store s,long chars,long ms){
        long minute=System.currentTimeMillis()/60000;
        String k="dl198."+minute%60;
        if(number(s,k)!=minute){s.put(k,""+minute);s.put(k+"n","0");s.put(k+"ms","0");}
        add(s,k+"n",chars);add(s,k+"ms",ms);
    }
    static long hourly(OnlineTranslator.Store s){
        long n=0,ms=0;
        for(int i=0;i<60;i++){
            String k="dl198."+i;
            if(System.currentTimeMillis()/60000-number(s,k)<60){n+=number(s,k+"n");ms+=number(s,k+"ms");}
        }
        return ms<60000||n==0?12000:Math.max(1,n*3600000/ms);
    }
    static String remaining(long left,OnlineTranslator.Store s){
        return left<0?"DeepL 잔량 조회 전":String.format(Locale.KOREA,"DeepL 남은 %.1f만 자(약 %.1f시간)",left/10000.,(double)left/hourly(s));
    }
}
