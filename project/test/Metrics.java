package kr.moa.cine;
import java.text.Normalizer;
import java.util.*;
import static kr.moa.cine.Subs.Cue;
final class Metrics {
    static final String REF="こんにちは、今日はとてもいい天気ですね。これから図書館に行きます。すみません、駅はどこですか？明日の朝九時に公園で会いましょう。";
    static String norm(String s){return Normalizer.normalize(s,Normalizer.Form.NFKC).replaceAll("[\\p{P}\\s]","");}
    static double cer(String hyp,String ref){
        int[] a=norm(hyp).codePoints().toArray(),b=norm(ref).codePoints().toArray();
        int[] row=new int[b.length+1];
        for(int i=0;i<row.length;i++)row[i]=i;
        for(int x:a){
            int diagonal=row[0]++;
            for(int j=1;j<=b.length;j++){
                int old=row[j];
                row[j]=Math.min(diagonal+(x==b[j-1]?0:1),1+Math.min(old,row[j-1]));
                diagonal=old;
            }
        }
        return (double)row[b.length]/Math.max(1,b.length);
    }
    final List<Cue> rows=new ArrayList<>();
    void check(boolean live){
        int duplicates=0;
        StringBuilder text=new StringBuilder();
        for(int i=0;i<rows.size();i++){
            Cue c=rows.get(i);text.append(c.text);
            for(int j=0;j<i;j++){
                Cue p=rows.get(j);
                long overlap=Math.min(c.b,p.b)-Math.max(c.a,p.a);
                if((2*overlap>=Math.min(c.b-c.a,p.b-p.a)||(overlap>=-150&&norm(c.text).length()>=12&&c.b-c.a<800))&&Math.min(cer(c.text,p.text),cer(p.text,c.text))<=0.4)duplicates++;
            }
        }
        double rate=cer(text.toString(),REF);
        System.out.printf(Locale.ROOT,"live=%s CER=%.2f%% duplicates=%d%n",live,100*rate,duplicates);
        if(duplicates>0||!live&&rate>0.10)throw new AssertionError(text.toString());
    }
}
