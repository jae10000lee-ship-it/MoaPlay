package kr.moa.cine;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import static java.nio.charset.StandardCharsets.*;
final class Subs {
    static String safeName(String title){
        String t=title.replaceFirst("\\.[^.]+$","").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_").trim().replaceFirst("[. ]+$","");
        if(t.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$"))t="_"+t;
        if(t.isEmpty())return "subtitles";
        return t.substring(0,t.offsetByCodePoints(0,Math.min(60,t.codePointCount(0,t.length()))));
    }
    static final class Cue {
        final long a,b; final String text,source;
        Cue(long a,long b,String s){this(a,b,s,"");}
        Cue(long a,long b,String s,String jp){this.a=a;this.b=b;this.text=s.trim();this.source=jp;}
    }
    // If an AI line ends just after a sentence boundary, keep the new phrase together.
    static void appendSpeech(ArrayList<Cue> lines,Cue current){
        if(!lines.isEmpty()){
            int i=lines.size()-1;
            Cue prior=lines.get(i);
            String t=prior.text;
            int split=Math.max(Math.max(t.lastIndexOf(". "),t.lastIndexOf("? ")),Math.max(t.lastIndexOf("! "),t.lastIndexOf("。 ")));
            if(split>=6 && current.a-prior.b>=0 && current.a-prior.b<200 && prior.b-prior.a>1500){
                String tail=t.substring(split+1).trim();
                if(tail.length()>0 && tail.length()<=6 && current.text.length()+tail.length()<=52 &&
                   tail.matches(".*[가-힣].*") && !tail.matches(".*[.!?。]$")){
                    long delta=Math.min(1050,(prior.b-prior.a)*(t.length()-1-split)/t.length());
                    long cut=prior.b-delta;
                    if(cut>prior.a+900 && current.b-cut<=8000){
                        lines.set(i,new Cue(prior.a,cut,t.substring(0,split+1)));
                        current=new Cue(cut,current.b,tail+" "+current.text);
                    }
                }
            }
        }
        lines.add(current);
    }
    static String id(String uri){
        try{
            byte[] h=MessageDigest.getInstance("SHA-256").digest(uri.getBytes(UTF_8));
            StringBuilder s=new StringBuilder();
            for(int i=0;i<16;i++)s.append(String.format(Locale.US,"%02x",h[i]));
            return s.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    static String clock(long t){
        long s=Math.max(0,t/1000);
        return s>=3600 ? String.format(Locale.US,"%d:%02d:%02d",s/3600,s/60%60,s%60) : String.format(Locale.US,"%02d:%02d",s/60,s%60);
    }
    static String stamp(long t,boolean vtt){
        t=Math.max(0,t);
        return String.format(Locale.US,"%02d:%02d:%02d%s%03d",t/3600000,t/60000%60,t/1000%60,vtt?".":",",t%1000);
    }
    static String format(List<Cue> rows,boolean vtt,long delay){
        StringBuilder s=new StringBuilder(vtt?"WEBVTT\n\n":"");int n=0;
        for(Cue c:rows){
            if(c.b+delay<=0 || c.text.isEmpty())continue;
            if(!vtt)s.append(++n).append('\n');
            s.append(stamp(c.a+delay,vtt)).append(" --> ").append(stamp(c.b+delay,vtt)).append('\n')
             .append(c.text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replaceAll("\\n\\s*\\n","\n")).append("\n\n");
        }
        return s.toString();
    }
    // The public SRT stays standard. The optional private transcript must match the exact SRT.
    static File companion(File f){return new File(f.getPath()+".jp");}
    static boolean remove(File f){
        if(f.exists()&&!f.delete())return false;
        companion(f).delete();return true;
    }
    static void save(File f,List<Cue> list) throws IOException {
        File tmp=File.createTempFile("sub",".new",f.getParentFile()),pair=null;
        try {
            String body=format(list,false,0);
            Files.write(tmp.toPath(),body.getBytes(UTF_8));
            boolean any=false;
            for(Cue c:list)if(!c.source.isEmpty()){any=true;break;}
            if(any){
                pair=File.createTempFile("src",".new",f.getParentFile());
                try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(pair)))){
                    out.writeUTF(id(body));out.writeInt(list.size());
                    for(Cue c:list)out.writeUTF(c.source);
                }
            }
            if(pair!=null)Files.move(pair.toPath(),companion(f).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            else companion(f).delete();
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } finally {tmp.delete();if(pair!=null)pair.delete();}
    }
    static ArrayList<Cue> load(File f) {
        if(!f.isFile()||f.length()>8388608)return new ArrayList<>();
        ArrayList<Cue> rows;
        try{
            byte[] bytes=Files.readAllBytes(f.toPath());
            rows=read(new ByteArrayInputStream(bytes));
            File aux=companion(f);
            if(aux.isFile()&&aux.length()<=8388608){
                try(DataInputStream src=new DataInputStream(new BufferedInputStream(new FileInputStream(aux)))){
                    if(src.readUTF().equals(id(new String(bytes,UTF_8)))&&src.readInt()==rows.size()){
                        ArrayList<Cue> paired=new ArrayList<>();
                        for(Cue c:rows)paired.add(new Cue(c.a,c.b,c.text,src.readUTF()));
                        return paired;
                    }
                }catch(IOException ignored){}
            }
        }catch(Exception e){return new ArrayList<>();}
        return rows;
    }
    static final Pattern TC=Pattern.compile("(?:(\\d{1,4}):)?(\\d{1,2}):(\\d{2})[,.:](\\d{1,3})");
    static long time(String s){
        Matcher m=TC.matcher(s.trim());
        if(!m.find())return -1;
        return (m.group(1)==null?0:Long.parseLong(m.group(1))*3600000)+Integer.parseInt(m.group(2))*60000L+Integer.parseInt(m.group(3))*1000L+Integer.parseInt((m.group(4)+"00").substring(0,3));
    }
    static String clean(String s){
        return s.replaceAll("(?i)<br\\s*/?>","\n").replaceAll("<[^>\\n]{1,300}>","").replaceAll("\\{\\\\[^}]*\\}","")
            .replace("&nbsp;"," ").replace("&lt;","<").replace("&gt;",">").replace("&quot;","\"").replace("&#39;","'").replace("&amp;","&").trim();
    }
    static ArrayList<Cue> read(InputStream in) throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        byte[] part=new byte[32768];int n;
        while((n=in.read(part))!=-1){if(buf.size()+n>8388608)throw new IOException("8MB 이하의 텍스트 자막을 선택해 주세요.");buf.write(part,0,n);}
        byte[] bytes=buf.toByteArray();
        String s=new String(bytes,UTF_8);
        if(bytes.length>=2 && ((bytes[0]==-1&&bytes[1]==-2)||(bytes[0]==-2&&bytes[1]==-1)))s=new String(bytes,UTF_16);
        else if(s.indexOf('\ufffd')>=0){
            try{s=new String(bytes,Charset.forName("MS949"));}catch(Exception e){s=new String(bytes,Charset.forName("EUC-KR"));}
        }
        return parse(s);
    }
    static ArrayList<Cue> parse(String source){
        ArrayList<Cue> items=new ArrayList<>();
        String s=source.replace("\ufeff","").replace("\r\n","\n").replace('\r','\n');
        Matcher sync=Pattern.compile("(?i)<sync\\s+[^>]*?start\\s*=\\s*[\"']?(\\d{1,12})[^>]*>").matcher(s);
        if(sync.find()){
            do{
                long t=Long.parseLong(sync.group(1));int i=sync.end();boolean next=sync.find();
                String txt=clean(s.substring(i,next?sync.start():s.length()));
                long end=next?Long.parseLong(sync.group(1)):t+4000;
                if(!txt.isEmpty()&&end>t)items.add(new Cue(t,end,txt));
                if(!next)break;
            }while(items.size()<50000);
        } else {
            String[] lines=s.split("\n");
            for(int i=0;i<lines.length && items.size()<50000;i++){
                String line=lines[i];
                if(line.startsWith("Dialogue:")){
                    String[] f=line.split(",",10);
                    if(f.length==10){
                        long t=time(f[1]),e=time(f[2]);String txt=clean(f[9].replace("\\N","\n").replace("\\n","\n"));
                        if(t>=0 && e>t && !txt.isEmpty())items.add(new Cue(t,e,txt));
                    }
                    continue;
                }
                int sep=line.indexOf("-->");
                if(sep<0)continue;
                long a=time(line.substring(0,sep)),b=time(line.substring(sep+3));
                if(a<0 || b<=a)continue;
                StringBuilder txt=new StringBuilder();
                while(i+1<lines.length && !lines[i+1].trim().isEmpty() && !lines[i+1].contains("-->")){
                    if(i+2<lines.length && lines[i+1].trim().matches("[0-9]+") && lines[i+2].contains("-->"))break;
                    txt.append(lines[++i].trim()).append('\n');
                }
                String clean=clean(txt.toString());
                if(!clean.isEmpty())items.add(new Cue(a,b,clean));
            }
        }
        Collections.sort(items,Comparator.comparingLong(c->c.a));
        return items;
    }
    static int active(List<Cue> cues,long t){
        int lo=0,hi=cues.size()-1;
        while(lo<=hi){int m=(lo+hi)>>>1;if(cues.get(m).a<=t)lo=m+1;else hi=m-1;}
        for(int i=hi;i>=Math.max(0,hi-10);i--)if(cues.get(i).b>t)return i;
        return -1;
    }
}
