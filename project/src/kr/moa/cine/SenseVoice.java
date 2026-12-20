package kr.moa.cine;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;
import static java.nio.charset.StandardCharsets.UTF_8;

final class SenseVoice implements AutoCloseable {
    static final String URL="https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07/";
    static final JaKoPack.Asset[] files={
        new JaKoPack.Asset("model.int8.onnx",239233841,"c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",URL+"model.int8.onnx"),
        new JaKoPack.Asset("tokens.txt",315894,"f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",URL+"tokens.txt")
    };
    static boolean ready(File dir){
        for(JaKoPack.Asset a:files)if(new File(dir,a.name).length()!=a.bytes)return false;
        return true;
    }
    static File dir(File root){return new File(root,"sense-ja-2365bae");}
    static SenseVoice open(File root,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel,BooleanSupplier metered)throws Exception{
        File dir=dir(root);dir.mkdirs();
        if(!ready(dir)){
            if(dir.getUsableSpace()+new File(dir,files[0].name+".part").length()<260000000L)throw new IOException("space");
            long offset=0;
            for(JaKoPack.Asset a:files){
                JaKoPack.fetch(a,dir,offset,status,cancel,239549735,"SenseVoice",metered);
                offset+=a.bytes;
            }
        }
        if(cancel.stopped())throw new InterruptedIOException();
        return new SenseVoice(dir);
    }
    final OrtEnvironment env=OrtEnvironment.getEnvironment();
    final OrtSession session;
    final String[] tokens;
    final float[] mean=new float[560],scale=new float[560];
    final int ja,itn;
    SenseVoice(File dir)throws Exception{
        List<String> entries=Files.readAllLines(new File(dir,"tokens.txt").toPath(),UTF_8);
        tokens=new String[entries.size()];
        for(String line:entries){int at=line.lastIndexOf(' ');tokens[Integer.parseInt(line.substring(at+1))]=line.substring(0,at);}
        try(OrtSession.SessionOptions opt=new OrtSession.SessionOptions()){
            opt.setIntraOpNumThreads(2);opt.setInterOpNumThreads(1);
            opt.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT);
            session=env.createSession(new File(dir,"model.int8.onnx").getPath(),opt);
        }
        try{
            Map<String,String> m=session.getMetadata().getCustomMetadata();
            ja=Integer.parseInt(m.get("lang_ja"));itn=Integer.parseInt(m.get("with_itn"));
            String[] a=m.get("neg_mean").split(","),b=m.get("inv_stddev").split(",");
            for(int i=0;i<560;i++){mean[i]=Float.parseFloat(a[i]);scale[i]=Float.parseFloat(b[i]);}
        }catch(Exception e){session.close();throw e;}
    }
    // 16 kHz signed PCM, Kaldi fbank, 25 ms Hamming window with a 10 ms stride.
    static void fft(double[] r,double[] im){
        for(int i=0;i<512;i++){
            int j=Integer.reverse(i)>>>23;
            if(j>i){double a=r[i];r[i]=r[j];r[j]=a;}
        }
        for(int h=1;h<512;h*=2){
            for(int k=0;k<h;k++){
                double c=Math.cos(Math.PI*k/h),s=-Math.sin(Math.PI*k/h);
                for(int i=k;i<512;i+=2*h){
                    int j=i+h;double x=c*r[j]-s*im[j],y=s*r[j]+c*im[j];
                    r[j]=r[i]-x;im[j]=im[i]-y;r[i]+=x;im[i]+=y;
                }
            }
        }
    }
    static double mel(double f){return Math.log1p(f/700);}
    float[] features(float[] pcm){
        int n=(pcm.length-400)/160+1;
        float[][] bank=new float[n][80];
        double[] r=new double[512],im=new double[512],win=new double[400],bins=new double[256];
        for(int i=0;i<400;i++)win[i]=.54-.46*Math.cos(2*Math.PI*i/399);
        for(int i=1;i<256;i++)bins[i]=81*(mel(i*31.25)-mel(20))/(mel(8000)-mel(20));
        for(int i=0;i<n;i++){
            Arrays.fill(r,0);Arrays.fill(im,0);
            double dc=0;
            for(int j=0;j<400;j++)dc+=pcm[i*160+j];
            dc/=400;
            double prev=pcm[i*160]-dc;
            for(int j=0;j<400;j++){
                double x=pcm[i*160+j]-dc;
                r[j]=(x-.97*prev)*win[j]*32768;prev=x;
            }
            fft(r,im);
            for(int j=1;j<256;j++){
                double e=r[j]*r[j]+im[j]*im[j];int k=(int)bins[j];double frac=bins[j]-k;
                if(k>0)bank[i][k-1]+=e*(1-frac);
                if(k<80)bank[i][k]+=e*frac;
            }
            for(int j=0;j<80;j++)bank[i][j]=(float)Math.log(Math.max(1.192093e-7,bank[i][j]));
        }
        int frames=(n+5)/6;
        float[] f=new float[frames*560];
        for(int i=0;i<frames;i++)for(int j=0;j<560;j++)
            f[i*560+j]=(bank[Math.min(n-1,Math.max(0,6*i+j/80-3))][j%80]+mean[j])*scale[j];
        return f;
    }
    byte[] recognize(float[] pcm){
        float[] f=features(pcm);int n=f.length/560;
        try(OnnxTensor x=OnnxTensor.createTensor(env,FloatBuffer.wrap(f),new long[]{1,n,560});
            OnnxTensor len=OnnxTensor.createTensor(env,new int[]{n});
            OnnxTensor language=OnnxTensor.createTensor(env,new int[]{ja});
            OnnxTensor norm=OnnxTensor.createTensor(env,new int[]{itn})){
            Map<String,OnnxTensor> in=new HashMap<>();
            in.put("x",x);in.put("x_length",len);in.put("language",language);in.put("text_norm",norm);
            try(OrtSession.Result out=session.run(in)){
                OnnxTensor y=(OnnxTensor)out.get(0);
                int width=(int)y.getInfo().getShape()[2];
                FloatBuffer scores=y.getFloatBuffer();
                StringBuilder text=new StringBuilder();int prev=-1;
                for(int offset=4*width;offset<scores.limit();offset+=width){
                    int best=0;
                    for(int j=1;j<width;j++)if(scores.get(offset+j)>scores.get(offset+best))best=j;
                    if(best!=prev&&best>2&&best<tokens.length&&!tokens[best].startsWith("<|"))text.append(tokens[best]);
                    prev=best;
                }
                return text.toString().replace('▁',' ').trim().getBytes(UTF_8);
            }
        }catch(OrtException e){throw new IllegalStateException(e);}
    }
    public void close()throws OrtException{session.close();}
}
