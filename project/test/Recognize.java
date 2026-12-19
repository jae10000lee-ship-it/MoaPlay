package kr.moa.cine;
import java.nio.charset.StandardCharsets;
public class Recognize extends Engine {
    void onLanguage(String code){System.out.println("detected "+code);}
    void onProgress(long now,long total){System.out.println("progress "+now+"/"+total);}
    void onText(long a,long b,byte[] text){System.out.println("cue "+a+" - "+b+" "+new String(text,StandardCharsets.UTF_8));}
    public static void main(String[] args){
        int result=new Recognize().analyze(0,args[0],args[1],0,Long.parseLong(args[2]),Long.parseLong(args[3]),false);
        System.out.println("code "+result);
        System.exit(result);
    }
}
