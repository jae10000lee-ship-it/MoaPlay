package kr.moa.cine;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

// High precision short utterances and fully parsed counters only. No substring translation.
final class JaKoPhrases {
    static final Map<String,String> common=new HashMap<>();
    static final Map<String,String> items=new LinkedHashMap<>();
    static final Pattern item;
    static void add(String korean,String... jp){for(String s:jp)common.put(s,korean);}
    static void menu(String ko,String counter,String... names){
        for(String s:names)items.put(s,ko+"|"+counter);
    }
    static {
        add("네.","はい","はーい","ええ");
        add("아니요.","いいえ");
        add("응.","うん");add("아니.","ううん");
        add("고마워.","ありがとう","ありがと","どうもありがとう");
        add("감사합니다.","ありがとうございます","ありがとうございました","どうもありがとうございます","どうもありがとうございました");
        add("천만에요.","どういたしまして");
        add("미안해.","ごめん","ごめんね");add("미안해요.","ごめんなさい");
        add("죄송합니다.","申し訳ございません","申し訳ありません","本当にすみません");
        add("괜찮아요.","大丈夫です");add("괜찮으세요?","大丈夫ですか","大丈夫ですか?");add("괜찮아?","大丈夫?");
        add("알겠어.","わかった","分かった");add("알겠습니다.","わかりました","分かりました");
        add("모르겠어요.","分かりません","わかりません");add("모르겠어.","わからない","分からない","わかんない");
        add("잠시만요.","ちょっと待ってください","少々お待ちください","ちょっと待って下さい");
        add("잠깐만.","ちょっと待って","待って");
        add("정말?","本当?","ほんと?","ホント?");add("정말이에요?","本当ですか","本当ですか?");
        add("그렇구나.","そうなんだ","そっか");add("그렇군요.","そうなんですね","そうなんですか");
        add("그렇네요.","そうですね");add("맞아.","そうだよ");add("그렇지.","そうだね");
        add("잘 자.","おやすみ");add("안녕히 주무세요.","おやすみなさい");
        add("다녀올게요.","行ってきます","いってきます");add("다녀오세요.","行ってらっしゃい","いってらっしゃい");
        add("다녀왔어요.","ただいま");add("어서 와요.","おかえりなさい");add("어서 와.","おかえり");
        add("잘 먹겠습니다.","いただきます");add("잘 먹었습니다.","ごちそうさまでした","ご馳走様でした");
        add("수고하셨습니다.","お疲れさまでした","お疲れ様でした");add("잘 부탁드립니다.","よろしくお願いします","よろしくお願いいたします");
        add("어서 오세요.","いらっしゃいませ");add("계산해 주세요.","お会計お願いします","お会計をお願いします","お勘定お願いします");
        add("얼마예요?","いくらですか","いくらですか?");add("이걸로 주세요.","これをください","これください");
        add("여보세요?","もしもし","もしもし?");add("또 봐.","またね","じゃあね");add("안녕하세요.","おはようございます","こんばんは");
        add("실례합니다.","失礼します");add("실례했습니다.","失礼しました");
        add("안녕히 가세요.","お気をつけてお帰りください");add("잘 가.","じゃあまた","また今度ね");
        add("조심히 가.","気をつけて帰ってね");add("내일 봐.","また明日","またあした");
        add("오랜만이야.","久しぶり","久しぶりだね");add("오랜만이에요.","お久しぶりです","久しぶりです");
        add("다시 한번 말씀해 주세요.","もう一度言ってください","もう一度お願いします","もう一回お願いします");
        add("천천히 말씀해 주세요.","ゆっくり話してください","ゆっくり話して下さい");
        add("잘 안 들려요.","よく聞こえません","よく聞こえないです");
        add("괜찮아.","大丈夫だよ","大丈夫だ");add("괜찮아요?","大丈夫です?","平気ですか?");
        add("걱정하지 마.","心配しないで","心配しないでね");add("무리하지 마.","無理しないで","無理しないでね");
        add("잠시만 기다려 주시겠어요?","少々お待ちいただけますか","少々お待ちいただけますか?");
        add("무슨 일이야?","どうしたの?","どうしたの");add("왜요?","どうしてですか?","なぜですか?");
        add("지금 몇 시예요?","今何時ですか","今何時ですか?","いま何時ですか?");add("몇 시야?","何時?","何時なの?");
        add("미안하지만 안 돼.","ごめん、無理","ごめん無理");add("그런 뜻이 아니야.","そういう意味じゃない","そういう意味じゃないよ");
        add("모르겠는데요.","ちょっとわからないです","ちょっと分からないです");
        add("아직 안 끝났어요.","まだ終わっていません","まだ終わってません");
        add("그럴 리 없어.","そんなはずない","そんなはずがない");
        add("먼저 가 볼게요.","お先に失礼します");add("고생하셨어요.","お疲れ様です","お疲れさまです");
        add("다음에 또 만나요.","またお会いしましょう","また会いましょう");
        add("저도 그렇게 생각해요.","私もそう思います","わたしもそう思います");
        add("어서 오세요. 주문하시겠어요?","いらっしゃいませ、お伺いします","いらっしゃいませ。お伺いします","いらっしゃいませ、ご注文をお伺いします","いらっしゃいませ、ご注文は?","いらっしゃいませ、何になさいますか?");
        add("주문하시겠어요?","ご注文は?","ご注文をお伺いします","ご注文はお決まりですか","ご注文はお決まりですか?");
        add("여기서 드시나요?","こちらで召し上がりますか?","こちらでお召し上がりですか","こちらでお召し上がりですか?","店内でお召し上がりですか?","こちらでお飯あがりですか?","こちらでおめしあがりですか?");
        add("포장해 주세요.","持ち帰りでお願いします","お持ち帰りでお願いします","テイクアウトでお願いします");
        add("몇 분이세요?","何名様ですか","何名様ですか?","何名様でしょうか?");
        add("사이즈는요?","サイズは?","サイズは","サイズはいかがなさいますか?");
        add("예약하셨나요?","ご予約はございますか?","ご予約はありますか?","ご予約は?");
        add("성함이 어떻게 되세요?","お名前は?","お名前をお願いします","お名前を伺ってもよろしいですか?");
        add("카드로 할게요.","カードでお願いします","クレジットカードでお願いします");
        add("현금으로 할게요.","現金でお願いします");add("영수증 주세요.","レシートください","レシートをください","領収書をお願いします");
        add("조금만 더 기다려 주세요.","もう少しお待ちください","もう少し待ってください");
        for(String size:new String[]{"S","M","L","XL"})add(size+" 사이즈로 주세요.",size+"サイズでお願いします",size+"サイズ、お願いします",size+"サイズお願いします");
        menu("따뜻한 커피","잔","ホットコーヒー","ホットコーヒ");menu("카페라테","잔","カフェラテ");
        menu("생맥주","잔","生ビール","生びーる");menu("맥주","잔","ビール");menu("하이볼","잔","ハイボール");
        menu("우롱차","잔","ウーロンチャー","ウーロンチャ","ウーロン茶","烏龍茶","ウーロンちゃ","うーろん茶","うろん茶");
        menu("녹차","잔","緑茶");menu("차","잔","お茶");menu("물","잔","お水","水","お冷","おひや");
        menu("콜라","잔","コーラ");menu("커피","잔","コーヒー");menu("아이스커피","잔","アイスコーヒー");
        menu("오렌지 주스","잔","オレンジジュース");menu("주스","잔","ジュース");menu("사케","잔","日本酒");
        menu("닭튀김","접시","唐揚げ","唐揚","から揚げ","からあげ","カラアゲ","から揚","鶏の唐揚げ");
        menu("풋콩","접시","枝豆","えだまめ");menu("만두","접시","餃子","ギョーザ");menu("샐러드","접시","サラダ");
        menu("라멘","그릇","ラーメン");menu("우동","그릇","うどん");menu("공깃밥","개","ご飯","ライス");
        menu("소바","그릇","そば","蕎麦");menu("수건","장","タオル");menu("젓가락","벌","お箸","箸");
        menu("입장권","장","入場券");menu("표","장","切符","チケット");menu("봉투","장","袋","レジ袋");
        StringBuilder names=new StringBuilder();
        for(String n:items.keySet()){if(names.length()>0)names.append('|');names.append(Pattern.quote(n));}
        item=Pattern.compile("("+names+")を?(?:([1-9一二三四五六七八九])([つ杯枚個皿本膳人])|(ひとつ|ふたつ|みっつ|よっつ|いつつ|むっつ|ななつ|やっつ|ここのつ))?");
    }
    static String key(String text){
        return Normalizer.normalize(text,Normalizer.Form.NFKC).replaceAll("[\\s　]+","").replaceFirst("[。.!]+$","");
    }
    static Map<String,String> parse(String lines){
        Map<String,String> out=new LinkedHashMap<>();
        for(String line:lines.split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            int at=line.indexOf('=');
            if(at<=0)throw new IllegalArgumentException("한 줄에 일본어 = 한국어 형식으로 입력하세요.");
            String source=key(line.substring(0,at)),value=line.substring(at+1).trim();
            if(source.isEmpty()||value.isEmpty()||source.length()>185||value.length()>160||out.size()>=300)
                throw new IllegalArgumentException("최대 300개까지 등록할 수 있습니다. 빈칸이나 긴 문장을 확인하세요.");
            out.put(source,value);
        }
        return out;
    }
    static String lookup(String text,Map<String,String> personal,boolean assist){
        String s=key(text);
        if(personal.containsKey(s))return personal.get(s);
        if(!assist)return null;
        String known=common.get(s);
        if(known!=null)return known;
        if(s.endsWith("?"))return null;
        if(s.matches("[0-9]{1,5}"))return s;
        if(s.matches("[零一二三四五六七八九十]"))return Integer.toString("零一二三四五六七八九十".indexOf(s));
        if(s.endsWith("ですね")){
            String thing=items.get(s.substring(0,s.length()-3));
            if(thing!=null)return thing.split("[|]")[0]+" 맞죠?";
        }
        if(!s.matches(".*(?:下さい|ください|お願いします|お願いいたします)$"))return null;
        s=s.replaceFirst("(?:下さい|ください|お願いします|お願いいたします)$","")
           .replaceFirst("^(?:えーと|えーっと|えっと|あのー|あの|すみません|じゃあ|それじゃ)?[、,]*","")
           .replaceAll("[、,]","").replaceFirst("を$","");
        boolean extra=s.startsWith("あと")||s.startsWith("それと");
        s=s.replaceFirst("^(?:あと|それと)","");
        // Only treat a noisy katakana transcription as fried chicken inside a multi-item order.
        if(s.matches(".*(?:つ|杯|皿|個)あとを?カラーゲー?$"))s=s.replaceFirst("あとを?カラーゲー?$","あと唐揚げ");
        ArrayList<String> list=new ArrayList<>();
        Matcher m=item.matcher(s);
        int pos=0;
        String[] counts={"","한","두","세","네","다섯","여섯","일곱","여덟","아홉"};
        List<String> kana=Arrays.asList("","ひとつ","ふたつ","みっつ","よっつ","いつつ","むっつ","ななつ","やっつ","ここのつ");
        while(pos<s.length()&&list.size()<10){
            m.region(pos,s.length());
            if(!m.lookingAt())return null;
            String[] name=items.get(m.group(1)).split("[|]");
            int num=0;
            if(m.group(2)!=null){
                num=1+"一二三四五六七八九".indexOf(m.group(2));
                if(num==0)num=Integer.parseInt(m.group(2));
                String counter=m.group(3);
                String unit="杯".equals(counter)?"잔":"枚".equals(counter)?"장":"本".equals(counter)?"병":"膳".equals(counter)?"벌":"皿".equals(counter)?"접시":name[1];
                if("人".equals(counter))return null;
                name[1]=unit;
            }else if(m.group(4)!=null){num=kana.indexOf(m.group(4));if(num<=0)return null;}
            list.add(name[0]+(num>0?" "+counts[num]+" "+name[1]:""));
            pos=m.end();
            if(pos==s.length())break;
            String rest=s.substring(pos);
            if(rest.startsWith("とあと"))pos+=3;
            else if(rest.startsWith("あと")||rest.startsWith("それと"))pos+=rest.startsWith("あと")?2:3;
            else if(rest.startsWith("と"))pos++;
            else if(num==0)return null;
            if(pos>=s.length())return null;
        }
        if(list.isEmpty()||pos!=s.length())return null;
        return (extra?"그리고 ":"")+String.join(", ",list)+" 주세요.";
    }
    // Only fix a changed Arabic digit if exactly one unambiguous unit is shared.
    // No inference from a missing unit, converted currency, decimal, or a relative time.
    private static final Pattern UNITS=Pattern.compile("([0-9]{1,8})(円|年|階|歳|回|枚|秒|番線|キロメートル|%)");
    static String preserveUnit(String source,String text){
        String input=Normalizer.normalize(source,Normalizer.Form.NFKC);
        Matcher m=UNITS.matcher(input);
        if(!m.find()||input.substring(0,m.start()).matches(".*[0-9].*")||input.substring(m.end()).matches(".*[0-9].*"))return text;
        String unit;
        switch(m.group(2)){
        case "円":unit="엔";break;case "年":unit="년";break;case "階":unit="층";break;
        case "歳":unit="세";break;case "回":unit="회";break;case "枚":unit="장";break;
        case "秒":unit="초";break;case "番線":unit="번 승강장";break;
        case "キロメートル":unit="km";break;default:unit="%";
        }
        Matcher ko=Pattern.compile("^([^0-9]*)([0-9]{1,8})(\\s*"+Pattern.quote(unit)+"[^0-9]*)$").matcher(text);
        if(!ko.matches()||ko.group(2).equals(m.group(1)))return text;
        // Avoid large-number shorthand (e.g. 1万円), plurals, and ordinal constructions.
        if(input.matches(".*[十百千万億兆].*")||text.matches(".*[0-9]\\s*(?:만|천|백|억).*"))return text;
        return ko.group(1)+m.group(1)+ko.group(3);
    }
    static String polish(String source,String text){
        if(text==null)return null;
        text=text.trim().replaceAll("\\s+"," ").replaceAll(" +([,.!?])","$1").replaceAll("[.]([!?])$","$1");
        if(source.matches(".*[0-9０-９].*"))text=preserveUnit(source,text);
        if(source.matches(".*(?:です|ます|ました|ません|ください)[。！!]?")){
            text=text.replaceFirst("하는 것이 가능합니다([.!]?)$","할 수 있어요$1")
                .replaceFirst("할 수 있습니다([.!]?)$","할 수 있어요$1")
                .replaceFirst("하고 있습니다([.!]?)$","하고 있어요$1")
                .replaceFirst("해 주시기 바랍니다([.!]?)$","해 주세요$1");
        }
        if(source.matches("^(?:すみません|すいません)[、,].*(?:どこ|何時|いくら|どちら|どの|どうやって).*"))
            text=text.replaceFirst("^(?:죄송합니다|미안합니다)[,.]?\\s*","실례지만, ");
        if(source.matches(".*(?:ですか|ますか|でしょうか)[？?。]?$")){
            if(source.matches(".*(?:電車|列車|新幹線|バス|飛行機).*(?:出ます|出発します)か[？?。]?$"))
                text=text.replaceFirst("나옵니까[?.]?$","출발하나요?").replaceFirst("나와요[?.]?$","출발하나요?");
            text=text.replaceFirst("어디입니까[?.]?$","어디인가요?").replaceFirst("있습니까[?.]?$","있나요?")
                .replaceFirst("걸립니까[?.]?$","걸리나요?").replaceFirst("얼마입니까[?.]?$","얼마인가요?")
                .replaceFirst("몇 시입니까[?.]?$","몇 시인가요?").replaceFirst("됩니까[?.]?$","되나요?")
                .replaceFirst("없습니까[?.]?$","없나요?").replaceFirst("무엇입니까[?.]?$","뭔가요?").replaceFirst("괜찮습니까[?.]?$","괜찮아요?").replaceFirst("가능합니까[?.]?$","가능한가요?");
        }
        return text;
    }
}
