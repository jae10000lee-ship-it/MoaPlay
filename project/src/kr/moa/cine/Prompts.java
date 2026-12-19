package kr.moa.cine;
import java.util.*;
final class Prompts {
    static String style(int s){return s==0?"":"The translation style must strictly conform to ["+(s==1?"해요체":"반말")+"].\n";}
    static String terms(String t,Map<String,String> dict){
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,String> e:dict.entrySet()){
            String k=e.getKey();
            if(k.length()>32||!JaKoPhrases.key(t).contains(k))continue;
            String line=k+" translates to "+e.getValue()+"\n";
            if(b.length()+line.length()<=250)b.append(line);
        }
        return b.length()==0?"":"\nReference the following translations:\n"+b+"\n";
    }
}
