package kr.moa.cine;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import com.sun.net.httpserver.*;
import static kr.moa.cine.Subs.*;
public class Faults {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static class Backup implements TextTranslator {
        int n;
        public String translate(String lang,String text){n++;return "예비 번역";}
        public void close(){}
    }
    static void fallback(File root,boolean valid,String s)throws Exception{
        Backup backup=new Backup();
        JaKoOnnxTranslator onnx=new JaKoOnnxTranslator(root,msg->{},()->false,false,false);
        try(CaptionTranslator tr=new CaptionTranslator("ko",msg->{},()->false,onnx,backup)){
            ArrayList<Cue> rows=new ArrayList<>();
            rows.add(new Cue(20,1200,s));
            tr.apply(rows,"ja");
            check(backup.n==1&&tr.originals==0&&rows.get(0).text.equals("예비 번역"));
            if(valid){
                rows.clear();rows.add(new Cue(1200,2600,"こんにちは。"));tr.apply(rows,"ja");
                check(tr.directCount==1&&backup.n==1);
            }
        }
    }
    static void range(Path folder,File pack)throws Exception{
        byte[] all=Files.readAllBytes(new File(pack,"vocab.txt").toPath());
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        boolean[] resumed={false};
        server.createContext("/v",ex->{
            resumed[0]="bytes=128-".equals(ex.getRequestHeaders().getFirst("Range"));
            ex.getResponseHeaders().add("Content-Range","bytes 128-"+(all.length-1)+"/"+all.length);
            ex.sendResponseHeaders(206,all.length-128);
            try(OutputStream out=ex.getResponseBody()){out.write(all,128,all.length-128);}
        });
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        for(int code:new int[]{404,410,503,200})server.createContext("/fail"+code,ex->{
            requests.incrementAndGet();
            ex.sendResponseHeaders(code,1);
            try(OutputStream out=ex.getResponseBody()){out.write(7);}
        });
        server.start();
        try{
            JaKoPack.Asset v=new JaKoPack.Asset("local",all.length,JaKoPack.MODELS[0].hash,"http://127.0.0.1:"+server.getAddress().getPort()+"/v");
            Files.write(folder.resolve("local.part"),Arrays.copyOf(all,128));
            JaKoPack.fetch(v,folder.toFile(),0,msg->{},()->false);
            for(int code:new int[]{404,410,503,200}){
                requests.set(0);
                JaKoPack.Asset broken=new JaKoPack.Asset("bad",1,"incorrect","http://127.0.0.1:"+server.getAddress().getPort()+"/fail"+code);
                try{JaKoPack.fetch(broken,folder.toFile(),0,msg->{},()->false);throw new AssertionError();}
                catch(IOException e){
                    check((e instanceof JaKoPack.Permanent)==(code!=503));
                    check(requests.get()==(code==404||code==410?1:3));
                }
            }
            System.out.println("PASS 404/410 permanent, three hash failures, transient 503");
            check(resumed[0]&&Arrays.equals(all,Files.readAllBytes(folder.resolve("local"))));
        }finally{server.stop(0);}
    }
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);Path stage=Files.createTempDirectory(dir.getParentFile().toPath(),"jako-check");
        try{
            range(stage,dir);
            fallback(stage.toFile(),false,"日本語。");
            for(File f:dir.listFiles())if(f.isFile()&&!f.getName().equals("vocab.txt"))Files.createLink(stage.resolve(f.getName()),f.toPath());
            byte[] broken=Files.readAllBytes(new File(dir,"vocab.txt").toPath());broken[0]^=1;
            Files.write(stage.resolve("vocab.txt"),broken);check(JaKoPack.ready(stage.toFile()));
            fallback(stage.toFile(),false,"確認です。");
            check(!JaKoPack.ready(stage.toFile()));
            try(JaKoTokens tokens=new JaKoTokens(dir)){
                check(Arrays.equals(tokens.encode("明日の朝9時に公園で会いましょう。"),new long[]{2,17363,896,2821,39,2754,893,11780,889,20944,24445,829,3}));
                check(tokens.encode("猫".repeat(510)).length==512);
                try{tokens.encode("猫".repeat(511));throw new AssertionError();}catch(IOException expected){}
            }
            fallback(dir,true,"猫".repeat(511));
            int beforeTimeout=JaKoOnnxTranslator.timeouts,beforeLoad=JaKoOnnxTranslator.loadTimeouts;
            int scans=JaKoPack.scans,loads=JaKoOnnxTranslator.loads,hits=JaKoOnnxTranslator.hits;
            for(int seek=0;seek<3;seek++){
                Backup backup=new Backup();
                JaKoOnnxTranslator ja=new JaKoOnnxTranslator(dir,msg->{},()->false,true,false);
                ja.warm();
                try(CaptionTranslator tr=new CaptionTranslator("ko",msg->{},()->false,ja,backup)){
                    ArrayList<Cue> list=new ArrayList<>();
                    ja.loadLimit=0;list.add(new Cue(0,800,"最初です。"));tr.apply(list,"ja");check(backup.n==1&&ja.reason().equals("load_timeout"));
                    ja.loadLimit=5000;ja.inferenceLimit=1;list.clear();list.add(new Cue(800,2000,"明日の朝9時に公園で会いましょう。"));tr.apply(list,"ja");check(backup.n==2&&ja.reason().equals("timeout"));
                    ja.inferenceLimit=4000;list.clear();list.add(new Cue(2000,4000,"こんにちは。"));tr.apply(list,"ja");check(backup.n==2&&tr.directCount==1&&tr.usage().contains("혼합"));
                }
            }
            check(JaKoOnnxTranslator.timeouts==beforeTimeout+3&&JaKoOnnxTranslator.loadTimeouts==beforeLoad+3);
            check(JaKoOnnxTranslator.loads==loads&&JaKoPack.scans==scans);
            check(JaKoOnnxTranslator.hits==hits+3);
            JaKoOnnxTranslator.trim();
            fallback(dir,true,"猫".repeat(511));check(JaKoOnnxTranslator.loads==loads+1&&JaKoPack.scans==scans);
            check(JaKoOnnxTranslator.hits==hits+3);
            System.out.println("PASS verified translation cache across restarts, cleared on trim");
            System.out.println("PASS 3 translator restarts, load and inference timeouts, ONNX recovery, trim without rehash");
            System.out.println("PASS HTTP Range, deleted/corrupt package, token parity, 512/513 token boundary and recovery");
        }finally{
            for(File f:stage.toFile().listFiles())Files.delete(f.toPath());
            Files.delete(stage);
        }
    }
}
