package kr.moa.cine;
import java.util.concurrent.*;
public class RelayTest extends Engine {
    final CountDownLatch next=new CountDownLatch(1);
    int drafts,processed;
    volatile long first;
    void draft(long a,long b,byte[] text){drafts++;}
    void preview(long t){if(t>4500)next.countDown();}
    void onText(long a,long b,byte[] text){processed++;}
    void onProgress(long t,long total){
        if(t>0&&first==0){
            first=t;
            try{if(!next.await(15,TimeUnit.SECONDS))throw new AssertionError("ASR blocked");}
            catch(InterruptedException e){throw new AssertionError(e);}
        }
    }
    public static void main(String[] args){
        RelayTest test=new RelayTest();
        int rc=test.transcribe(0,args[0],"live/ja",0,0,0,false,()->0);
        if(rc!=0||test.drafts==0||test.drafts!=test.processed||test.first<2500||test.first>4500)throw new AssertionError();
        System.out.println("PASS ASR ahead of blocked translation, drafts="+test.drafts);
    }
}
