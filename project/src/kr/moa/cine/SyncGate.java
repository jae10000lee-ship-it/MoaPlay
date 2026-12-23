package kr.moa.cine;
// "자막 맞춰 재생". Decides on Korean readiness only; the recognizer's own progress never opens the gate.
final class SyncGate {
    static final long BUFFER=2000,MAX_WAIT=20000,COOLDOWN=30000;
    private long since,coolUntil;
    boolean timedOut;
    void begin(long now){since=now;timedOut=false;}
    // A user pause, a finished job or the end of the movie never starts a wait.
    boolean hold(boolean sync,boolean waiting,boolean done,boolean playing,long position,long ready,long duration,long now){
        if(!sync||waiting||done||!playing||position<ready||now<coolUntil||duration>0&&position>=duration-180)return false;
        begin(now);return true;
    }
    boolean release(boolean done,long position,long ready,long duration,double speed,long now){
        long need=Math.round(BUFFER*Math.max(1,speed));
        if(done||ready-position>=need||duration>0&&ready>=duration-180&&ready>position)return true;
        if(now-since<MAX_WAIT)return false;
        // Never wait forever. Let the video run, and do not pause again right away.
        timedOut=true;coolUntil=now+COOLDOWN;return true;
    }
    void reset(){coolUntil=0;timedOut=false;}
}
