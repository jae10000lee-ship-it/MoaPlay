package kr.moa.cine;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.*;
import org.json.JSONObject;

final class JaKoTokens implements AutoCloseable {
    private static native long open(String dir);
    private static native int[] segments(long handle,byte[] text);
    private static native void free(long handle);
    private long tagger;
    private final Map<String,Integer> vocab=new HashMap<>();
    private final String[] korean=new String[51200];
    static final int MAX_INPUT=512;
    JaKoTokens(File dir)throws Exception{
        System.loadLibrary("moamorph");
        int id=0;
        for(String line:Files.readAllLines(new File(dir,"vocab.txt").toPath(),StandardCharsets.UTF_8))vocab.put(line,id++);
        if(id!=32768)throw new IOException("vocabulary");
        JSONObject target=new JSONObject(new String(Files.readAllBytes(new File(dir,"tokenizer.json").toPath()),StandardCharsets.UTF_8));
        JSONObject table=target.getJSONObject("model").getJSONObject("vocab");
        for(Iterator<String> it=table.keys();it.hasNext();){
            String key=it.next();korean[table.getInt(key)]=key;
        }
        tagger=open(dir.getAbsolutePath());
        if(tagger==0)throw new IOException("MeCab");
    }
    long[] encode(String text)throws IOException{
        if(text.length()>2048||text.indexOf(0)>=0)throw new IOException("input");
        byte[] input=Normalizer.normalize(text,Normalizer.Form.NFKC).getBytes(StandardCharsets.UTF_8);
        int[] words=segments(tagger,input);
        if(words==null||words.length==0||words.length>2*(MAX_INPUT-2))throw new IOException("words");
        long[] ids=new long[MAX_INPUT];ids[0]=2;int n=1;
        for(int i=0;i<words.length;i+=2){
            String word=new String(input,words[i],words[i+1],StandardCharsets.UTF_8);
            int start=0,prev=n;
            while(start<word.length()){
                if(n>=MAX_INPUT-1)throw new IOException("tokens");
                int end=word.length();Integer t=null;
                if(word.codePointCount(0,word.length())<=100)while(end>start){
                    t=vocab.get((start==0?"":"##")+word.substring(start,end));
                    if(t!=null)break;
                    end=word.offsetByCodePoints(end,-1);
                }
                if(t==null){n=prev;ids[n++]=1;break;}
                ids[n++]=t;start=end;
            }
        }
        ids[n++]=3;return Arrays.copyOf(ids,n);
    }
    String piece(int id)throws IOException{
        String s=korean[id];
        if(s==null||id<=8||s.startsWith("<unused"))throw new IOException("special");
        return s.replace('▁',' ');
    }
    public void close(){if(tagger!=0){free(tagger);tagger=0;}}
}
