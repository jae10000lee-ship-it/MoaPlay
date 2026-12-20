package kr.moa.cine;
import java.io.*;
import java.util.*;
public final class HyTest {
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);
        if(!JaKoPack.valid(LlamaPack.MODEL,new File(dir,LlamaPack.NAME),()->false))throw new AssertionError("model");
        try(LlamaTranslator tr=new LlamaTranslator(dir,1,JaKoPhrases.parse("図書館 = 도서관\n部長 = 부장님"),()->false,s->{})){
            String source="これから図書館に行きます。";
            String[] batch=tr.batch(Arrays.asList(source,"一緒に行きませんか？","これは本です。","お腹が空きました。","今日は晴れです。"),"");
            System.out.println("Hy batch "+Arrays.toString(batch)+" "+tr.reason());
            if(batch==null||batch.length!=5)throw new AssertionError("batch");
            String first=tr.prompt(source,"");
            if(first.contains("부장님")||!first.contains("도서관")||!first.contains("해요체"))throw new AssertionError();
            String both=tr.prompt(source,"前の発話");
            if(!both.contains("해요체")||!both.contains("[Background Information]")||!both.contains("taking the provided background information into consideration"))throw new AssertionError();
            if(tr.translate("ja",source,"背景です。".repeat(400))==null)throw new AssertionError("large context "+tr.reason());
            System.out.println("PASS overlength context + style");
            String context="";
            for(String t:new String[]{source,"一緒に行きませんか？","駅までどれくらいかかりますか？"}){
                long start=System.nanoTime();
                String out=tr.translate("ja",t,context);
                System.out.println(t+" -> "+out+" "+tr.reason()+" ms="+(System.nanoTime()-start)/1000000);
                if(out==null)throw new AssertionError();
                context=t+"\n"+out;
            }
            try(CaptionTranslator pipeline=new CaptionTranslator("ko",m->{},()->false,null,new Direct.NoBackup())){
                pipeline.llm=tr;
                ArrayList<Subs.Cue> cues=new ArrayList<>();
                cues.add(new Subs.Cue(0,2200,source));
                pipeline.apply(cues,"ja");
                if(pipeline.llmCount!=1||!pipeline.usage().equals("LLM 1"))throw new AssertionError();
                System.out.println("PASS "+pipeline.usage()+" "+cues.get(0).text);
            }
        }
        try(LlamaTranslator missing=new LlamaTranslator(new File(dir,"none"),0,Collections.emptyMap(),()->false,s->{})){
            if(missing.translate("ja","本文")!=null||!"load_missing".equals(missing.reason()))throw new AssertionError();
            if(missing.translate("ja","次")!=null||!"unavailable".equals(missing.reason()))throw new AssertionError();
        }
    }
}
