package kr.moa.cine;
public class VadHost extends Engine {
    int cuts,requests;
    byte[] samples(float[] pcm){
        if(pcm.length>320000)throw new AssertionError();
        int n=AudioVad.regions(pcm).size();
        if(n>0)requests++;
        cuts+=n;
        return new byte[0];
    }
    void onText(long a,long b,byte[] t){}
    void onProgress(long a,long b){}
    public static void main(String[] args){
        VadHost v=new VadHost();
        if(v.analyze(0,"scene-aac","live/ja",0,0,0,false)!=0||v.cuts<1)throw new AssertionError();
        System.out.println("PASS native audio windows="+v.requests+" local cuts="+v.cuts);
    }
}
