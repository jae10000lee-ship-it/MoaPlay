package kr.moa.cine;
import static kr.moa.cine.AudioTest.check;
public class SilenceTest {
    public static void main(String[] args){
        OnlineTranslator client=RoutingTest.gem("");
        client.transport=(u,k,b,ms)->{throw new AssertionError("silence upload");};
        long[] margin={0};
        GeminiStream stream=new GeminiStream(client,0,(rows,edge)->{
            check(rows.isEmpty());
            if(!Lookahead.full(margin[0]+60000,0))margin[0]=edge;
        });
        check(stream.analyze(0,"gemini-ja","live/ja",0,0,0,false)==0);
        check(margin[0]>=30000&&margin[0]<34000&& !Lookahead.full(89999,0)&&Lookahead.full(90000,0));
        System.out.println("PASS silent prefetch margin="+margin[0]+"ms, zero uploads");
    }
}
