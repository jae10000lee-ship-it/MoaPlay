package kr.moa.cine;
import java.io.*;
import java.nio.file.*;
import static java.nio.charset.StandardCharsets.UTF_8;
final class TranslationLog {
    static File file;
    static synchronized void init(File dir){file=new File(dir,"translation-log.jsonl");}
    static String q(String s){
        StringBuilder b=new StringBuilder("\"");
        for(char c:s.toCharArray()){
            if(c=='"'||c=='\\')b.append('\\');
            if(c<32)b.append(String.format("\\u%04x",(int)c));else b.append(c);
        }
        return b.append('"').toString();
    }
    // Diagnostics may be shared. Number the jobs, never write dialogue, titles, addresses or content hashes.
    private static final java.util.Map<String,Integer> jobs=new java.util.HashMap<>();
    private static int job(String hash){
        Integer n=jobs.get(hash);if(n==null)jobs.put(hash,n=jobs.size()+1);
        return n;
    }
    static synchronized void add(String hash,long a,long b,String engine,String reason,long ms,int lines){
        if(file==null)return;
        try{
            String row="{\"usageTotal\":"+CostMeter.json()+",\"job\":"+job(hash)+",\"a\":"+a+",\"b\":"+b+",\"engine\":"+q(engine)+",\"reason\":"+q(reason)+",\"ms\":"+ms+",\"lines\":"+lines+"}\n";
            byte[] data=row.getBytes(UTF_8);
            if(data.length>1048576)return;
            if(file.length()+data.length>2097152){
                byte[] old=Files.readAllBytes(file.toPath());int i=old.length/2;
                while(i<old.length&&old[i++]!='\n'){}
                File tmp=new File(file+".tmp");
                try(FileOutputStream f=new FileOutputStream(tmp)){f.write(old,i,old.length-i);}
                Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }
            try(FileOutputStream f=new FileOutputStream(file,true)){f.write(data);}
        }catch(Exception ignored){}
    }
    static synchronized String dump(int max){
        try{String s=new String(Files.readAllBytes(file.toPath()),UTF_8);if(max<=0)return "";
            if(s.length()<=max)return s;
            int end=s.indexOf('\n',s.length()-max-1);
            return s.substring(end<0?s.length()-max:end+1);}
        catch(Exception e){return "";}
    }
    static synchronized void clear(){if(file!=null){file.delete();new File(file+".tmp").delete();}}
}
