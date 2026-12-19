package kr.moa.cine;
// Windowed median rejects isolated stalls. Skip initialization, model downloads and the first decode.
final class Estimate {
    final double[] rates=new double[5];
    int samples;
    long lastTick,lastPos;
    double rate;
    void begin(long t,long pos){lastTick=t;lastPos=pos;}
    long progress(long tick,long pos,long total,long setup){
        long elapsed=tick-lastTick-setup,delta=pos-lastPos;
        begin(tick,pos);
        if(delta<=0||elapsed<=0)return 0;
        if(samples++==0)return 0;
        rates[(samples-2)%rates.length]=elapsed/(double)delta;
        int n=Math.min(samples-1,rates.length);
        double[] sorted=java.util.Arrays.copyOf(rates,n);
        java.util.Arrays.sort(sorted);
        double median=(sorted[n/2]+sorted[(n-1)/2])/2;
        rate=n<=2?median:0.55*rate+0.45*median;
        return total>pos?tick+Math.round(rate*(total-pos)):0;
    }
}
