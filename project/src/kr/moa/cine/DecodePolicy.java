package kr.moa.cine;
import java.nio.FloatBuffer;
final class DecodePolicy {
    static final int MIN_STEPS_CAP=3;
    static final float REP=1.15f,CONF_MIN=-1.6f;
    final int[] ids=new int[256];
    double sum;
    int pick(FloatBuffer scores,int step,int length){
        for(int i=0;i<step;i++){
            int id=ids[i];boolean seen=false;
            for(int j=0;j<i;j++)if(id==ids[j]){seen=true;break;}
            if(!seen){float f=scores.get(id);scores.put(id,f>0?f/REP:f*REP);}
            if(i>=2&&ids[i-2]==ids[step-2]&&ids[i-1]==ids[step-1])scores.put(id,-1e9f);
        }
        int minSteps=Math.min(MIN_STEPS_CAP,Math.max(1,length/4));
        if(step<minSteps)scores.put(1,-1e9f);
        float max=-Float.MAX_VALUE;int best=-1;
        for(int i=0;i<scores.limit();i++)if(scores.get(i)>max){max=scores.get(i);best=i;}
        if(best<0)return -1;
        double z=0;
        for(int i=0;i<scores.limit();i++)z+=Math.exp(scores.get(i)-max);
        sum-=Math.log(z);
        return ids[step]=best;
    }
    static String check(String source,String s,double confidence){
        if(s.isEmpty())return "empty";
        if(s.matches("(?s).*(.{3,24})\\1{3,}.*"))return "repeated";
        if(s.equals(source))return "unchanged";
        int kana=0;for(char c:s.toCharArray())if(c>='ぁ'&&c<='ヿ')kana++;
        if(kana>s.length()*0.15)return "kana";
        double ratio=(double)s.codePointCount(0,s.length())/Math.max(1,source.codePointCount(0,source.length()));
        if(ratio<0.35||ratio>2.5)return "length_ratio";
        return confidence>=CONF_MIN?"ok":"low_confidence";
    }
}
