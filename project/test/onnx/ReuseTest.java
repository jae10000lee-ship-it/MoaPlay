package kr.moa.cine;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
public class ReuseTest {
    public static void main(String[] args)throws Exception{
        boolean[] done={false};
        try(OnlineTranslator tr=new OnlineTranslator(3,"local-test","",0,Collections.emptyMap(),()->done[0])){
            String url="https://localhost:"+args[0];
            Set<String> peers=new HashSet<>();
            for(int i=0;i<5;i++)peers.add(tr.exchange(url,"local-test","{}",3000));
            if(peers.size()>2)throw new AssertionError(peers);
            System.out.println("PASS TLS connections="+peers.size()+" for 5 requests");
            ExecutorService worker=Executors.newSingleThreadExecutor();
            try{
                Future<?> pending=worker.submit(()->{
                    try{tr.exchange(url+"/slow","local-test","{}",12000);throw new AssertionError();}
                    catch(java.io.IOException expected){}
                    catch(Exception problem){throw new RuntimeException(problem);}
                });
                Thread.sleep(300);done[0]=true;
                pending.get(4,TimeUnit.SECONDS);
                System.out.println("PASS cancel during HTTP read");
            }finally{worker.shutdownNow();}
        }
    }
}
