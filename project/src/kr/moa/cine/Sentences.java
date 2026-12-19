package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;
import static kr.moa.cine.Speech.*;

// A sentence carries the source time anchors, even when it crosses a decoder window.
final class Sentences {
    static final long PAUSE=600;
    static final String ENDS="。！？.!?";
    static boolean terminal(String s){return s.matches("(?s).*[。！？.!?][」』）)\\]”’\"']*$");}
    static boolean finished(String s,String lang){
        if(terminal(s))return true;
        if(!"ja".equals(lang))return false;
        if(s.matches("(?s).*(?:て|で|から|けど|けれど|が|に|を|は|と|ば|なら|より|のに|ので|って|という|ような|ように|ほど|まで|だけ|とか|し)$")&&!s.equals("もしもし"))return false;
        return s.matches("(?s).*(?:だ|た|る|い|ない|なかった|する|した|くる|きた|かな|かも|よね|だよね|じゃん|の|わ|よ|ね|な|か|っけ|でしょ|だろ|です|ました|でした|ません|ください|ましょう|ます|ますか|ですか|ありがとう|ございます|どうぞ|そうだね)$")
            ||s.matches("(?:はい|はーい|ええ|いいえ|うん|ああ|すみません|こんにちは|もしもし)");
    }
    static class Group {
        final String lang;
        final ArrayList<Cue> parts=new ArrayList<>();
        String text="";
        long a,b;
        Group(String l){lang=l;}
        boolean accepts(Cue c,String language){
            if(!Objects.equals(language,lang)||c.a-b>=PAUSE||c.a<b-100||c.b-a>24000)return false;
            boolean particle="ja".equals(lang)&&text.matches("(?s).*(?:ます|です|ません|ました|でした)$")
                &&c.text.matches("^(?:か|よ|ね|よね|けど|が|ので)(?:[、。！？!?].*|$)");
            if(terminal(text))return false;
            if(finished(text,lang)&&!particle&&!("ja".equals(lang)&&Japanese.continues(text,c.text)))return false;
            if("ja".equals(lang)&&Japanese.turn(text,c.text))return false;
            if(length(text)+length(c.text)>185)return false;
            if("ja".equals(lang)&&text.matches("(?s).*(?:行く|帰る|終わる|見る|分かった|だよ|だね)$")&&!Japanese.continues(text,c.text))return false;
            return true;
        }
        void add(Cue c){
            if(parts.isEmpty())a=c.a;
            else if(!"ja".equals(lang)&&!"zh".equals(lang)&&!"yue".equals(lang)&&!c.text.matches("^[,;:.!?].*"))text+=" ";
            text+=c.text;parts.add(c);b=c.b;
        }
        void emit(ArrayList<Cue> out,String translated){
            if(translated==null){out.addAll(parts);return;}
            String remain=translated.trim();
            // Prefer one readable cue over flashing several short fragments.
            if(parts.size()!=2||length(remain)<parts.size()*10||b-a<parts.size()*900L){
                out.add(new Cue(a,b,remain));return;
            }
            int weight=0;for(Cue c:parts)weight+=length(c.text);
            long start=a;int accumulated=0;
            for(int i=0;i<parts.size()-1;i++){
                Cue c=parts.get(i);
                int n=length(remain);
                accumulated+=length(c.text);
                if(c.b-start<550||b-c.b<550||n<10)continue;
                int target=Math.max(3,Math.min(n-3,(int)Math.round(n*accumulated/(double)weight)));
                int k=boundary(remain,target,Math.max(3,target-5),Math.min(n-3,target+5));
                int pos=remain.codePointBefore(k);
                if(!Character.isWhitespace(pos)&&!Character.isWhitespace(remain.codePointAt(k))&&
                    "。！？，、,.!?".indexOf(pos)<0)continue;
                String before=remain.substring(0,k).trim(),after=remain.substring(k).trim();
                if(length(before)<3||length(after)<3)continue;
                // Do not orphan a Korean numeral/counter or break within a menu item.
                if(after.matches("^(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉|[0-9]+) ?(?:잔|개|장|그릇|접시|명|병|벌)(?:[ ,.!?].*|$)")||
                    before.matches(".* (?:한|두|세|네|다섯|여섯|일곱|여덟|아홉|[0-9]+)$"))continue;
                weight-=accumulated;accumulated=0;
                out.add(new Cue(start,c.b,before));
                remain=after;start=parts.get(i+1).a;
            }
            out.add(new Cue(start,b,remain));
        }
    }
    Group pending;
    ArrayList<Group> collect(List<Cue> rows,String lang,long edge,boolean last){
        ArrayList<Group> groups=new ArrayList<>();
        Group held=pending;pending=null;
        if(held!=null)groups.add(held);
        for(Cue c:rows){
            String s=c.text;
            int off=0;
            for(int i=0;i<s.length();i++){
                boolean stop=ENDS.indexOf(s.charAt(i))>=0;
                if(s.charAt(i)=='.'&&i>0&&i+1<s.length()&&Character.isDigit(s.charAt(i-1))&&Character.isDigit(s.charAt(i+1)))stop=false;
                if(!stop&&i+1!=s.length())continue;
                while(i+1<s.length()&&"。！？.!?」』）)]”’\"'".indexOf(s.charAt(i+1))>=0)i++;
                int next=i+1;
                if(next<s.length()&&s.substring(next).trim().isEmpty())next=s.length();
                long a=c.a+(c.b-c.a)*off/s.length(), b=c.a+(c.b-c.a)*next/s.length();
                if(next<s.length()&&(b-a<480||c.b-b<480))continue;
                String part=s.substring(off,next).trim();off=next;
                if(part.isEmpty()||b<=a)continue;
                Cue piece=new Cue(a,b,part);
                Group g=groups.isEmpty()?null:groups.get(groups.size()-1);
                if(g==null||!g.accepts(piece,lang)){g=new Group(lang);groups.add(g);}
                g.add(piece);
            }
        }
        if(!last&&!groups.isEmpty()){
            Group g=groups.get(groups.size()-1);
            boolean softEnd="ja".equals(g.lang)&&!terminal(g.text);
            if(!rows.isEmpty()&&edge-g.b<PAUSE&&(!finished(g.text,g.lang)||softEnd)&&length(g.text)<150)
                pending=groups.remove(groups.size()-1);
        }
        return groups;
    }
}
