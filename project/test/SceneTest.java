package kr.moa.cine;
import java.util.*;
public class SceneTest {
 public static void main(String[] args){
    float[] voice=new float[320000];assert AudioVad.regions(voice).isEmpty();
    Arrays.fill(voice,16000,32000,.1f);Arrays.fill(voice,160000,320000,.1f);
    List<int[]> cuts=AudioVad.regions(voice);assert cuts.size()==4&&cuts.get(0)[0]==16000&&cuts.get(0)[1]==32000&&cuts.get(1)[0]==160000;
    for(int[] c:cuts)assert c[1]-c[0]<=64000;
    SceneBuilder s=new SceneBuilder(0);int count=0,number=0;
    for(int i=0;i<800;i++){
        long a=i*4500L;
        for(SceneBuilder.Scene part:s.feed(Collections.singletonList(new Subs.Cue(a,a+3400,"文"+i)),a+4500,i==799,false)){
            count++;number+=part.lines.size();assert part.lines.size()<=20&&part.b-part.a<41000;
        }
    }
    assert count<=200&&number==800;
    List<Subs.Cue> sample=new ArrayList<>();
    for(int i=0;i<5;i++)sample.add(new Subs.Cue(i*2500,i*2500+1800,"日本語"+i));
    assert new SceneBuilder(0).feed(sample,12940,true,true).size()==1;
    System.out.println("PASS synthetic 800 lines / 60 min scenes="+count);
 }
}
