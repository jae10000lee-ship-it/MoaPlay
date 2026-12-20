package kr.moa.cine;

// Visibility is driven by events, never by periodic progress updates.
final class Indicator {
    long touched,errorUntil;
    String error="";
    void touch(long now){touched=now+3000;}
    void observe(long now,String problem){
        if(!problem.isEmpty()&&!problem.equals(error))errorUntil=now+3000;
        error=problem;
    }
    boolean show(int mode,long now){
        return mode==1||mode==0&&(now<touched||now<errorUntil)||mode==2&&now<errorUntil;
    }
}
