package kr.moa.cine;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static kr.moa.cine.CaptionTranslator.*;

final class JaKoPack {
    static final String HF="https://huggingface.co/sappho192/aihub-ja-ko-translator/resolve/68c1d2703c8f2c3c05be2da32a1559759b6b08b0/";
    static final class Asset {
        final String name,hash,url;
        final long bytes;
        Asset(String n,long b,String h,String u){name=n;bytes=b;hash=h;url=u;}
    }
    static final Asset[] MODELS={
        new Asset("vocab.txt",236001L,"e21d5c1dbce89cc21bf82a9940656214d5313035f7d567f9654aefa320cf64d5",HF+"src_tokenizer/vocab.txt"),
        new Asset("tokenizer.json",2245821L,"f59aec8f149f6c8265b7fa147b7297e97e9bcbf45a7c90d95d69876fa4cba6b1",HF+"trg_tokenizer/tokenizer.json"),
        new Asset("encoder.onnx",111923966L,"576e648583182827867a24302dbbeef1aa8002bd92a6efd09e10ee6f2d273fd1",HF+"onnxq/encoder_model.onnx"),
        new Asset("decoder.onnx",159578955L,"89483106eccf5fc934e82dee77f198a2fc6616725da2ebf67462d31337f35a31",HF+"onnxq/decoder_model_merged.onnx")
    };
    static final Asset ARCHIVE=
        new Asset("uni.tgz",47356746L,"db9d4572d9fdd4d00a97949d4b0741ec480ee05a7e7e2e32f547500dae27b245","https://files.pythonhosted.org/packages/55/2b/8cf7514cb57d028abcef625afa847d60ff1ffbf0049c36b78faa7c35046f/unidic-lite-1.0.8.tar.gz");
    static final Asset[] DIC={
        new Asset("dicrc",1444L,"fcd17f35752de1417859a15e2e1f043d666da03f36dc632e8c0ed46887883a59",null),
        new Asset("sys.dic",187680870L,"122c4c91f026bf4b65bbe2dfd8b9f8eeb6ab56d8eb2a7287a68bca75708ba513",null),
        new Asset("unk.dic",5475L,"e3b92803feeb6c2712c796b905317ec192a59729d2c1e92b2728d454169541c4",null),
        new Asset("char.bin",262496L,"dd31396563d8924645b80fd3c9aa7b13ca089d7748f25553a1d6bc3f9b511ae8",null),
        new Asset("matrix.bin",71544726L,"88fb99efe1075d9b8b40e01bb2751e4095f1612618f2490af776eb5ed39190a9",null)
    };
    static final long TOTAL=ARCHIVE.bytes+MODELS[0].bytes+MODELS[1].bytes+MODELS[2].bytes+MODELS[3].bytes;
    static volatile String progress="";
    static volatile boolean running;
    static File directory(File root){return new File(root,"jako-68c1d27");}
    static boolean ready(File dir){
        if(!new File(dir,"ready").isFile())return false;
        for(Asset[] list:new Asset[][]{MODELS,DIC})
            for(Asset a:list)if(new File(dir,a.name).length()!=a.bytes)return false;
        return true;
    }
    static void check(Cancel cancel)throws InterruptedException{
        if(cancel.stopped()||Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
    static boolean valid(Asset a,File f,Cancel cancel)throws Exception{
        if(f.length()!=a.bytes)return false;
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new BufferedInputStream(new FileInputStream(f))){
            byte[] buf=new byte[131072];int n;
            while((n=in.read(buf))!=-1){check(cancel);md.update(buf,0,n);}
        }
        StringBuilder hex=new StringBuilder();
        for(byte b:md.digest())hex.append(Integer.toHexString(256+(b&255)).substring(1));
        return hex.toString().equals(a.hash);
    }
    static int scans;
    static String signature(File dir){
        StringBuilder key=new StringBuilder("68c1d27");
        for(Asset[] list:new Asset[][]{MODELS,DIC})for(Asset a:list){
            File f=new File(dir,a.name);
            key.append('/').append(f.length()).append('@').append(f.lastModified());
        }
        return key.toString();
    }
    static synchronized void verify(File dir,Cancel cancel)throws Exception{
        String sig=signature(dir);
        File marker=new File(dir,"ready");
        if(ready(dir)&&marker.length()==sig.length()&&sig.equals(new String(Files.readAllBytes(marker.toPath()),"US-ASCII")))return;
        scans++;

        for(Asset[] list:new Asset[][]{MODELS,DIC})for(Asset a:list){
            if(!valid(a,new File(dir,a.name),cancel)){
                new File(dir,"ready").delete();
                throw new IOException("corrupt "+a.name);
            }
        }
        if(!sig.equals(signature(dir)))throw new IOException("model changed");
        File temp=new File(dir,"verified.tmp");
        Files.write(temp.toPath(),sig.getBytes("US-ASCII"));
        move(temp,marker);
    }
    static void move(File src,File dest)throws IOException{
        Files.move(src.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static final class Permanent extends IOException{
        Permanent(String reason){super(reason);}
    }
    static int percent(File dir){
        if(ready(dir))return 100;
        long n=0;
        for(Asset[] list:new Asset[][]{MODELS,new Asset[]{ARCHIVE}})for(Asset a:list)
            n+=Math.min(a.bytes,Math.max(new File(dir,a.name).length(),new File(dir,a.name+".part").length()));
        return (int)Math.min(99,n*100/TOTAL);
    }
    static void fetch(Asset a,File dir,long offset,Status status,Cancel cancel)throws Exception{
        fetch(a,dir,offset,status,cancel,TOTAL,"일본어 번역 모델 준비");
    }
    static void fetch(Asset a,File dir,long offset,Status status,Cancel cancel,long total,String label)throws Exception{
        fetch(a,dir,offset,status,cancel,total,label,()->false);
    }
    static void fetch(Asset a,File dir,long offset,Status status,Cancel cancel,long total,String label,java.util.function.BooleanSupplier metered)throws Exception{
        File dest=new File(dir,a.name),tmp=new File(dir,a.name+".part");
        if(valid(a,dest,cancel))return;
        if(dest.exists())dest.delete();
        int hashes=0;
        for(int retry=0;retry<3;retry++){
            check(cancel);
            if(tmp.length()>a.bytes)tmp.delete();
            long pos=tmp.length();
            HttpURLConnection conn=null;
            try{
                if(pos<a.bytes){
                    if(metered.getAsBoolean())throw new Permanent("metered");
                    conn=(HttpURLConnection)new URL(a.url).openConnection();
                    conn.setReadTimeout(25000);conn.setConnectTimeout(12000);
                    conn.setRequestProperty("Accept-Encoding","identity");
                    if(pos>0)conn.setRequestProperty("Range","bytes="+pos+"-");
                    int code=conn.getResponseCode();
                    if(code==404||code==410)throw new Permanent("HTTP "+code);
                    if(code==200)pos=0;
                    else if(code!=206||!String.valueOf(conn.getHeaderField("Content-Range")).startsWith("bytes "+pos+"-")){
                        if(code==416||code==206)tmp.delete();
                        throw new IOException("HTTP "+code);
                    }
                    try(InputStream in=conn.getInputStream();OutputStream out=new FileOutputStream(tmp,pos!=0)){
                        byte[] buf=new byte[65536];int n;long last=-1,nextCheck=pos;
                        while((n=in.read(buf))!=-1){
                            check(cancel);
                            if(pos>=nextCheck){
                                if(metered.getAsBoolean())throw new Permanent("metered");
                                nextCheck=pos+1048576;
                            }
                            if((pos+=n)>a.bytes)throw new IOException("oversize");
                            out.write(buf,0,n);
                            long percent=Math.min(99,(offset+pos)*100/total);
                            if(last!=percent){last=percent;status.set(label+" "+percent+"%");}
                        }
                    }
                    if(pos!=a.bytes)throw new EOFException();
                }
                check(cancel);
                if(!valid(a,tmp,cancel)){tmp.delete();if(++hashes==3)throw new Permanent("검증 3회 실패");throw new IOException("hash");}
                check(cancel);move(tmp,dest);return;
            }catch(IOException e){if(e instanceof Permanent||retry==2)throw e;Thread.sleep(500L*(1+retry));}
            finally{if(conn!=null)conn.disconnect();}
        }
    }
    // Extract only the five pinned, regular dictionary entries. Never use archive paths as destinations.
    static void unpack(File dir,Cancel cancel)throws Exception{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(new File(dir,ARCHIVE.name)))))){
            byte[] header=new byte[512],buf=new byte[65536];
            while(true){
                check(cancel);in.readFully(header);if(header[0]==0)break;
                String name=new String(header,0,100,"UTF-8").trim();
                long size=Long.parseLong(new String(header,124,12,"US-ASCII").trim(),8);
                Asset found=null;
                for(Asset a:DIC)if(name.equals("unidic-lite-1.0.8/unidic_lite/dicdir/"+a.name)&&size==a.bytes&&header[156]=='0')found=a;
                File tmp=found==null?null:new File(dir,found.name+".part");
                try(OutputStream out=tmp==null?null:new FileOutputStream(tmp)){
                    for(long left=size;left>0;){
                        check(cancel);int n=(int)Math.min(buf.length,left);in.readFully(buf,0,n);
                        if(out!=null)out.write(buf,0,n);left-=n;
                    }
                }
                if(found!=null){
                    if(!valid(found,tmp,cancel))throw new Permanent("dictionary");
                    move(tmp,new File(dir,found.name));
                }
                in.readFully(header,0,(int)((512-size%512)%512));
            }
        }
    }
    static void install(File dir,Status status,Cancel cancel)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("space");
        new File(dir,"ready").delete();
        long required=32L<<20;
        for(Asset[] list:new Asset[][]{MODELS,DIC,new Asset[]{ARCHIVE}})for(Asset a:list)
            required+=Math.max(0,a.bytes-Math.max(new File(dir,a.name).length(),new File(dir,a.name+".part").length()));
        if(dir.getUsableSpace()<required)throw new IOException("space");
        long offset=0;
        for(Asset a:MODELS){fetch(a,dir,offset,status,cancel);offset+=a.bytes;}
        boolean missing=false;
        for(Asset a:DIC)if(!valid(a,new File(dir,a.name),cancel)){missing=true;break;}
        if(missing){
            fetch(ARCHIVE,dir,offset,status,cancel);
            status.set("일본어 사전 설치 중");unpack(dir,cancel);
            new File(dir,ARCHIVE.name).delete();
        }
        status.set("일본어 모델 검증 중");verify(dir,cancel);check(cancel);
        
        status.set("일본어 번역 모델 준비 100%");
    }
}
