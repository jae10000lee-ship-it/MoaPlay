package kr.moa.cine;
import java.io.*;
import java.util.*;
public final class HyTest {
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);
        if(!JaKoPack.valid(LlamaPack.MODEL,new File(dir,LlamaPack.NAME),()->false))throw new AssertionError("model");
        try(LlamaTranslator tr=new LlamaTranslator(dir,1,JaKoPhrases.parse("図書館 = 도서관\n部長 = 부장님"),()->false,s->{})){
            String source="これから図書館に行きます。";
            String first=tr.prompt(source,"");
            if(first.contains("부장님")||!first.contains("도서관")||!first.contains("해요체"))throw new AssertionError();
            String context="";
            for(String t:new String[]{source,"一緒に行きませんか？","駅までどれくらいかかりますか？"}){
                long start=System.nanoTime();
                String out=tr.translate("ja",t,context);
                System.out.println(t+" -> "+out+" "+tr.reason()+" ms="+(System.nanoTime()-start)/1000000);
                if(out==null)throw new AssertionError();
                context=t+"\n"+out;
            }
        }
    }
}
