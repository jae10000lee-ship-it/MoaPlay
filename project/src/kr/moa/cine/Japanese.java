package kr.moa.cine;
import java.util.*;
import java.text.Normalizer;
import java.util.regex.*;
import static kr.moa.cine.Subs.*;

final class Japanese {
    private static final Pattern HALF=Pattern.compile("[｡-ﾟ]+");
    private static final Pattern LOOP=Pattern.compile("(.{3,32}?[。！？、]?)(?:\\1){3,}");
    private static final String JP="ぁ-ヿ一-龯々。、！？「」『』（）()0-9０-９";
    static String normalize(String raw){
        Matcher m=HALF.matcher(raw);
        StringBuffer b=new StringBuffer();
        while(m.find())m.appendReplacement(b,Matcher.quoteReplacement(Normalizer.normalize(m.group(),Normalizer.Form.NFKC)));
        m.appendTail(b);
        String t=b.toString().trim().replaceAll("(?<=["+JP+"])\\s*\\?", "？")
            .replaceAll("(?<=["+JP+"])\\s*!", "！")
            .replaceAll("(?<=["+JP+"])\\s+(?=["+JP+"])","");
        return LOOP.matcher(t).replaceAll("$1");
    }
    // Normalize a standalone elongated acknowledgement, never a question or a longer word.
    static String sense(String raw){
        String key=raw.replaceAll("[ 、,。.…]+","");
        // Keep short replies and questions. Only suppress isolated hesitation sounds.
        if(key.matches("(?:えーと|えっと|あのー|うーん|んー|[ぁぅぇー]{3,}|[あえう]ー{2,})"))return "";
        return raw;
    }
    static String clean(String raw){
        String s=raw.trim();
        for(int i=0;i<2;i++){
            String v=s.replaceFirst("^(?:えーと|えっと|えー|あのー|そのー|うーん|んー|まー|なんか|まあ|あの|その)(?=[、,。 .　]|$)[、,。.\\s]*","");
            if(v.isEmpty())return "";
            if(v.matches("[！？」]+")||v.matches("[ねなさ][。！？]?"))break;
            s=v;
        }
        s=s.replaceFirst("^(.{1,3})[、,]\\1","$1").replaceFirst("^([私僕俺]|[ぁ-ん]{2,3})\\1(?=[はがをに])","$1");
        return s.replaceAll("([ぁ-ヿ])\\1{3,}","$1$1").trim();
    }
    static String translationInput(String s){
        s=clean(s);
        if(s.matches("は[ー〜～]*い[。！!]?"))return "はい。";
        // A common homophone from short audio. Keep the original transcript untouched.
        return s.replaceAll("土所管(?=(?:へ|に|まで)(?:行|いき|向か|通))","図書館");
    }
    // A question and its answer often share an ASR timestamp boundary with no punctuation.
    // Require the second part to fit an actual response. Leave ordinary topic clauses intact.
    static boolean turn(String left,String right){
        if(left.matches("[0-9０-９一二三四五六七八九十]{1,3}")&&
            right.matches("^(?:いらっしゃいませ|こんにちは|おはよう|こんばんは|もしもし|失礼します).*"))return true;
        if(left.endsWith("サイズは")&&right.matches("^(?:[SsMmLlＳＭＬ]|エス|エム|エル|ラージ|トール|スモール|レギュラー|大きい|小さい).*"))return true;
        if(left.matches(".*(?:お名前|ご用件|お支払い|お電話番号|お会計|何名様|お時間|ご予約)は")&&
            right.matches(".*(?:と申します|です|でお願いします|お願いします|ありません|あります)[。！]?$"))return true;
        if(left.matches(".*(?:か|の|かな|でしょ|だよね)[？?]?$")&&right.matches("^(?:はい|いいえ|うん|いや|ええ|そう|まあ|ちょっと|大丈夫|わかった|ごめん|ありがとう|お願い).*"))return true;
        if(left.matches(".*(?:ですか|ますか|でしょうか|ませんか|なの|だっけ|だろうか|いいの|ですかね|ですよね)$")&&
            right.matches("^(?:はい|いいえ|うん|いや|そうです|もちろん|分かりません|わかりません|大丈夫|違います|ちょっと)[、。！？]?.*"))return true;
        return left.matches(".*(?:ですね|ですよね|ましたね|でしょうね|だよね|だったね|ですよ|だよ|たんだ)$")
            &&right.matches("^(?:お?名前は|サイズは|ご予約は|お支払いは|ところで|では[、。]|それでは|じゃあ|ありがとう|おはよう|お疲れ|よろしく|次は|どうして|いつから|どうやって|何時に|こちらで|そうです|そうですね).*");
    }
    static boolean continues(String left,String right){
        if(right.matches("^(?:(?:よね|よ|ね|か|かな|かも|の|が|な|わ|じゃん)(?:[、。！？!?…」].*|$)|(?:けど|けれど|ので|のに|のです|んです|から|予定|つもり|ために|ことが).*)"))return true;
        if(left.matches("(?s).*(?:見る|行く|帰る|終わる|分かった|だよ|だね)$")
            &&right.matches("(?s)^(?:(?:よね|よ|ね|の|かな|かも|かもね|よな|ぞ|な|わ|じゃん)(?:[、。！？!?…」].*|$)|(?:けど|けれど|かもしれ|んだけど|のかな|ので).*)"))return true;
        return (left.matches("(?s).*(?:見る|行く|帰る|終わる)$")&&right.matches("^(?:から|ので|のに|のが|のは|のを|なら|けど|けれど|こと|ため|つもり|予定|前に|時|とき|まで|べき|んだ|んです|には|という|かどうか|ところ|そう|よう|のです|のか|と[言思決]).*"))
            ||left.matches("(?s).*(?:[、をはがでとのにへもや]|から|ので|して|って|という|ですが)$")
            ||right.matches("^(?:ですね|でした|ですか|です|ます|ました|ません|でしょう|ください|だよ|だね|なんです|じゃない|いただき|ございます).*");
    }
    static void add(ArrayList<Cue> lines,long a,long b,String raw){
        String s=normalize(raw);
        if(s.isEmpty()||b<=a)return;
        if(!lines.isEmpty()){
            int last=lines.size()-1;
            Cue prev=lines.get(last);
            if(a>=prev.b && a-prev.b<600 && !prev.text.matches("(?s).*[。！？]$") && !turn(prev.text,s) && continues(prev.text,s)){
                int cut=0;
                while(cut<s.length() && "。！？".indexOf(s.charAt(cut++))<0){}
                if(prev.text.length()+cut<=185 && b-prev.a<=15500 && (cut==s.length()||b-a>=1300)){
                    long split=cut==s.length()?b:Math.min(b-550,a+Math.max(250,(b-a)*cut/s.length()));
                    lines.set(last,new Cue(prev.a,split,prev.text+s.substring(0,cut)));
                    if(cut==s.length())return;
                    a=split;s=s.substring(cut);
                }
            }
        }
        lines.add(new Cue(a,b,s));
    }
}
