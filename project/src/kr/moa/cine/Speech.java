package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;

final class Speech {
    String previous="";
    long end=-1;
    int repeats;
    static int length(String s){return s.codePointCount(0,s.length());}
    static int at(String s,int index){return s.offsetByCodePoints(0,index);}
    static boolean east(int c){
        return (c>=0x3040&&c<=0x30ff)||(c>=0x3400&&c<=0x9fff)||
            (c>=0xac00&&c<=0xd7a3)||(c>=0x20000&&c<=0x3134f);
    }
    static boolean mark(int cp){int type=Character.getType(cp);return type==Character.NON_SPACING_MARK||type==Character.COMBINING_SPACING_MARK;}
    static String key(String s){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<s.length();){
            int cp=s.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isLetterOrDigit(cp)||mark(cp))b.appendCodePoint(Character.toLowerCase(cp));
        }
        return b.toString();
    }
    // Map a match in normalized characters back to original offsets, preserving suffix punctuation.
    static String trimOverlap(String prior,String next,boolean boundary,boolean overlap){
        String tail=key(prior);
        if(tail.isEmpty())return next;
        int cut=0,units=0;StringBuilder prefix=new StringBuilder();
        for(int i=0;i<next.length()&&units<48;){
            int cp=next.codePointAt(i);i+=Character.charCount(cp);
            if(!Character.isLetterOrDigit(cp)&&!mark(cp))continue;
            prefix.appendCodePoint(Character.toLowerCase(cp));units++;
            if(prefix.length()>tail.length())break;
            if(!tail.endsWith(prefix.toString()))continue;
            // Avoid deleting a Korean ending that is part of a different word.
            if(cp>=0xac00&&cp<=0xd7a3&&units<=3&&tail.length()>prefix.length()
                    &&!prior.matches("(?s).*\\s"+java.util.regex.Pattern.quote(next.substring(0,i))+"[.?!]*$"))continue;
            if(!east(cp)){
                if(i<next.length()&&Character.isLetterOrDigit(next.codePointAt(i)))continue;
                String[] words=prior.trim().split("[\\s\\p{P}]+");
                String suffix="";
                for(int j=words.length-1;j>=0&&suffix.length()<prefix.length();j--)suffix=key(words[j])+suffix;
                if(!suffix.equals(prefix.toString()))continue;
            }
            int need=(boundary||overlap)?2:(east(cp)?3:4);
            if(units>=need)cut=i;
        }
        if(cut==0)return next;
        String rest=next.substring(cut).replaceFirst("^[\\s,，.。！!?？、:：…]+","");
        if(rest.isEmpty()&&!overlap&&!boundary)return next;
        return rest;
    }
    void add(ArrayList<Cue> rows,String lang,long a,long b,String s){
        s=s.trim();
        if(s.isEmpty()||b<=a)return;
        if("ja".equals(lang))s=Japanese.normalize(s);
        long delta=a-end;
        if(end>=0&&delta>=-550&&delta<=350&&!previous.isEmpty()){
            if(previous.equals(s)){
                if(rows.isEmpty()||delta<0||++repeats>=2||s.matches(".*(ご視聴ありがとうございました|チャンネル登録).*"))return;
            }else{
                repeats=0;
                if(rows.isEmpty()||delta<0||!Sentences.terminal(previous))
                    s=trimOverlap(previous,s,rows.isEmpty(),delta<0);
            }
            a=Math.max(a,end);
        }else repeats=0;
        if(s.isEmpty()||b<=a)return;
        end=b;previous=s;
        // Preserve original time anchors until sentence reconstruction and translation.
        rows.add(new Cue(a,b,s));
    }
    static int boundary(String text,int ideal,int lo,int hi){
        int n=length(text);
        lo=Math.min(n-1,Math.max(1,lo));hi=Math.max(lo,Math.min(n-1,hi));
        int best=at(text,Math.max(lo,Math.min(hi,ideal))),score=Integer.MIN_VALUE;
        for(int i=lo;i<=hi;i++){
            int k=at(text,i),before=text.codePointBefore(k),after=text.codePointAt(k);
            if(mark(after)||"…。？！.?!，、,)]」』ーぁぃぅぇぉゃゅょっァィゥェォャュョッ".indexOf(after)>=0||"「『([".indexOf(before)>=0)continue;
            int weight=0;
            if("。！？.!?".indexOf(before)>=0)weight=60;
            else if("，,、;:".indexOf(before)>=0)weight=44;
            else if(Character.isWhitespace(after)||Character.isWhitespace(before))weight=34;
            else if("はがをにでとへもや".indexOf(before)>=0)weight=14;
            else if(before>=0x30a0&&before<=0x30ff&&after>=0x30a0&&after<=0x30ff)weight=-40;
            else if(before=='つ'&&i>=2&&Character.isDigit(text.codePointBefore(k-1)))weight=16;
            else if(Character.isDigit(before)&&Character.isDigit(after))weight=-50;
            int v=weight-3*Math.abs(i-ideal);
            if(v>score){score=v;best=k;}
        }
        return best;
    }
    static String wrap(String text){
        int n=length(text);
        if(n<=24)return text;
        int k=boundary(text,n/2,Math.max(n-32,n/3),Math.min(32,n*2/3));
        return text.substring(0,k).trim()+"\n"+text.substring(k).trim();
    }
    static void paginate(ArrayList<Cue> rows){
        ArrayList<Cue> copy=new ArrayList<>();
        for(Cue c:rows){
            String raw=c.text.replace("\r\n","\n").replace('\r','\n').trim();
            int br=raw.indexOf('\n');
            if(br>0&&br==raw.lastIndexOf('\n')&&length(raw)-1<=56){
                copy.add(new Cue(c.a,c.b,raw,c.source));continue;
            }
            String t=raw.replaceAll("\\s+"," ").trim();
            int n=length(t),consumed=0;
            long a=c.a;
            while(length(t)>56 && c.b-a>1){
                int len=length(t),pages=(len+55)/56;
                int ideal=(len+pages-1)/pages;
                int k=boundary(t,ideal,Math.max(16,len-56*(pages-1)),Math.min(56,len-12));
                String part=t.substring(0,k).trim();
                t=t.substring(k).trim();
                consumed=n-length(t);
                long b=Math.max(a+1,Math.min(c.b-1,c.a+Math.round((c.b-c.a)*consumed/(double)n)));
                copy.add(new Cue(a,b,wrap(part),a==c.a?c.source:""));a=b;
            }
            if(!t.isEmpty())copy.add(new Cue(a,c.b,wrap(t),a==c.a?c.source:""));
        }
        rows.clear();rows.addAll(copy);
    }
}
