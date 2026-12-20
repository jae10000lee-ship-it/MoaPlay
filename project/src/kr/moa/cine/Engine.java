package kr.moa.cine;
import java.util.ArrayList;
import java.util.concurrent.*;
abstract class Engine {
    private static native boolean canAccelerate();
    static {
        boolean used=false;
        try {
            System.loadLibrary("moallm");
            if(canAccelerate()){ System.loadLibrary("moafast"); used=true; }
        } catch(UnsatisfiedLinkError ignored) {}
        if(!used) System.loadLibrary("moacaption");
    }
    static native void interrupt(boolean cancel);
    static native void interruptLive(boolean cancel);
    native int recognizePcm(float[] pcm,String path,long start);
    native int analyze(int fd,String model,String language,int track,long from,long until,boolean careful);
    float pitch;
    void pitch(float value){pitch=value;}
    String names(){return "";}
    boolean async(){return false;}
    // ASR only queues immutable callbacks. A single ordered consumer owns translation state.
    private static final class Relay extends Engine {
        final Engine sink;
        final ExecutorService reader=Executors.newSingleThreadExecutor(r->new Thread(r,"Moa-sentences"));
        ArrayList<Runnable> events=new ArrayList<>();
        void pitch(float value){events.add(()->sink.pitch(value));}
        String names(){return sink.names();}
        final java.util.ArrayDeque<Future<?>> queue=new java.util.ArrayDeque<>();
        Future<?> pending;
        Throwable failure;
        byte[] samples(float[] pcm){return sink.samples(pcm);}
        final boolean combine;
        long previous=-1,edge,totalMs;
        Relay(Engine receiver,boolean batchSense){sink=receiver;combine=batchSense;}
        void join(){
            if(pending==null)return;
            boolean interrupted=false;
            for(;;)try{pending.get();break;}
            catch(InterruptedException e){interrupted=true;}
            catch(ExecutionException e){failure=e.getCause();break;}
            pending=null;
            if(interrupted)Thread.currentThread().interrupt();
        }
        void onLanguage(String code){events.add(()->sink.onLanguage(code));}
        void onText(long a,long b,byte[] bytes){sink.draft(a,b,bytes);events.add(()->sink.onText(a,b,bytes));}
        void onProgress(long pos,long total){
            if(combine){
                if(previous<0)previous=pos;
                edge=pos;totalMs=total;
                if(pos-previous<24000&&!(total>0&&pos>=total))return;
                previous=pos;
            }
            dispatch(pos,total);
        }
        void dispatch(long pos,long total){
            sink.preview(pos);
            if(!sink.async()||queue.size()>=40){
                if(!queue.isEmpty()){pending=queue.removeFirst();join();}
            }
            if(failure!=null)throw new IllegalStateException(failure);
            ArrayList<Runnable> ready=events;
            events=new ArrayList<>();
            queue.add(reader.submit(()->{
                for(Runnable e:ready)e.run();
                sink.onProgress(pos,total);
            }));
        }
        void finish(){
            try{
                if(combine&&edge>previous)dispatch(edge,totalMs);
                while(!queue.isEmpty()){pending=queue.removeFirst();join();}
            }finally{reader.shutdown();}
            if(failure!=null)throw new IllegalStateException(failure);
        }
    }
    void draft(long a,long b,byte[] text){}
    void preview(long t){}
    byte[] samples(float[] pcm){throw new UnsupportedOperationException();}
    boolean flushing;
    int transcribe(int fd,String model,String language,int track,long start,long end,boolean careful,java.util.function.LongSupplier flushAt){
        int rc;
        Relay r=new Relay(this,"sense-ja".equals(model)&&!language.startsWith("live/"));
        try{rc=r.analyze(fd,model,language,track,start,end,careful);}
        finally{r.finish();}
        long at=flushAt.getAsLong();
        if(rc==0&&at>0){
            flushing=true;
            onProgress(at,at);
        }
        return rc;
    }
    void onLanguage(String code){}
    abstract void onProgress(long position,long total);
    abstract void onText(long from,long to,byte[] text);
}
