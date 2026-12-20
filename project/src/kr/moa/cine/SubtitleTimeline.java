package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;
final class SubtitleTimeline {
    interface Memory {
        String recall(String source);
        void retain(long a,long b,String ja,String ko,String engine,int state);
    }
    static String key(String s){return java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC).replaceAll("[\\p{Z}\\p{P}\\s]","");}
    static String shortLine(String s){
        switch(key(s)){
            case "はい":return "네";case "うん":return "응";case "ええ":return "네";
            case "えっ":return "어?";case "あっ":return "앗";case "ああ":return "아";
            case "おい":return "야";case "ねえ":return "있잖아";case "よし":return "좋아";
            case "うわ":return "우와";case "ほら":return "봐";case "え":return "어?";
            case "いや":return "아니";case "おお":return "오";default:return null;
        }
    }
    static ArrayList<long[]> gaps(long a,long b,List<long[]> spans){
        ArrayList<long[]> out=new ArrayList<>();
        for(long[] s:spans){if(s[0]>=b)break;if(s[0]>a)out.add(new long[]{a,s[0]});a=Math.max(a,s[1]);}
        if(b>a)out.add(new long[]{a,b});return out;
    }
    static void merge(ArrayList<Cue> rows,List<Cue> add){
        for(Cue c:add){
            int i=Collections.binarySearch(rows,c,Comparator.comparingLong(v->v.a));
            if(i>=0)rows.set(i,c);else rows.add(-1-i,c);
        }
    }
}
