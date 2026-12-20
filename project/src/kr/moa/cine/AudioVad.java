package kr.moa.cine;
import java.util.*;

// All offsets in 16 kHz samples. Split sustained speech too, so local ASR can retry a single id.
final class AudioVad {
    static List<int[]> regions(float[] pcm){
        ArrayList<int[]> out=new ArrayList<>();
        int start=-1,end=0;
        for(int i=0;i<pcm.length;i+=320){
            int stop=Math.min(pcm.length,i+320);
            double power=0;
            for(int j=i;j<stop;j++)power+=pcm[j]*pcm[j];
            if(power>(stop-i)*0.000002){
                if(start<0)start=i;
                end=stop;
            }
            if(start>=0&&(stop-end>=3840||stop==pcm.length)){
                if(end-start>=1600){
                    int n=(end-start+63999)/64000;
                    for(int j=0;j<n;j++)out.add(new int[]{start+(end-start)*j/n,start+(end-start)*(j+1)/n});
                }
                start=-1;
            }
        }
        return out;
    }
}
