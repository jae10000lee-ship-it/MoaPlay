package kr.moa.cine;
import java.io.*;
final class LlamaPack {
    static final String NAME="Hy-MT2-1.8B-Q4_K_M.gguf";
    static final JaKoPack.Asset MODEL=new JaKoPack.Asset(NAME,1133080448L,"dc5f44fcf1fa496ee7ad725982c0c8c553a4de00259b53af84c4b89fb0c06699",
        "https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/"+NAME);
    static File directory(File root){return new File(root,"llm-hymt2-6c541cd");}
    static boolean ready(File dir){return new File(dir,NAME).length()==MODEL.bytes;}
    static synchronized void get(File dir,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("space");
        if(dir.getUsableSpace()<MODEL.bytes-Math.min(MODEL.bytes,new File(dir,NAME+".part").length())+33554432L)throw new IOException("space");
        JaKoPack.fetch(MODEL,dir,0,status,cancel,MODEL.bytes,"Hy-MT2");
        status.set("Hy-MT2 준비 100%");
    }
}
