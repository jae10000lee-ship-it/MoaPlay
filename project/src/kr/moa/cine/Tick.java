package kr.moa.cine;
import java.util.concurrent.*;
// One time base for deadlines and waits. Only host simulations change the rate.
final class Tick {
    static volatile double rate=1;
    private static final long ORIGIN=System.nanoTime();
    static long nano(){return ORIGIN+(long)((System.nanoTime()-ORIGIN)*rate);}
    static long ms(){return nano()/1000000;}
    static void sleep(long ms)throws InterruptedException{
        long n=(long)(ms*1000000/rate);Thread.sleep(n/1000000,(int)(n%1000000));
    }
    static <T>T get(Future<T> f,long ms)throws InterruptedException,ExecutionException,TimeoutException{
        return f.get((long)(ms*1000000/rate),TimeUnit.NANOSECONDS);
    }
    static <T>T poll(BlockingQueue<T> q,long ms)throws InterruptedException{
        return q.poll((long)(ms*1000000/rate),TimeUnit.NANOSECONDS);
    }
}
