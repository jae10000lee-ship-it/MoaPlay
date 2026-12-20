package kr.moa.cine;
import java.util.*;
import java.io.*;
import java.nio.file.Files;
import static kr.moa.cine.Subs.*;
public class Regression {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        for(String[] pair:new String[][]{{"えーと、あのー、行く？","行く？"},{"私、私は","私は"},{"すごーーーーい！","すごーーい！"},{"まあ、そうだね","そうだね"},{"その本","その本"},{"うーん、無理だよ","無理だよ"}})check(Japanese.clean(pair[0]).equals(pair[1]));
        check(DecodePolicy.check("何ですか","뭐예요",-2).equals("low_confidence"));
        check(DecodePolicy.check("何ですか","뭐예요カ",0).equals("kana"));
        check(DecodePolicy.check("駅","駅",0).equals("unchanged"));
        check(DecodePolicy.check("駅","기차역입니다",0).equals("length_ratio"));
        Speech unique=new Speech();
        ArrayList<Cue> nearby=new ArrayList<>();
        unique.add(nearby,"ja",0,1000,"そうです。");
        unique.add(nearby,"ja",1350,1600,"そうです。");
        check(nearby.size()==1);
        unique.add(nearby,"ja",2200,2800,"そうです。");
        check(nearby.size()==2);
        check(Japanese.sense("えーと、").isEmpty()&&Japanese.sense("え？").equals("え？")&&Japanese.sense("はい").equals("はい"));
        check(JaKoPhrases.polish("今作業しています。","지금 작업하고 있습니다.").equals("지금 작업하고 있어요."));
        check(JaKoPhrases.polish("大丈夫ですか？","괜찮습니까?").equals("괜찮아요?"));
        DecodePolicy dp=new DecodePolicy();
        for(int n=0;n<5;n++)dp.ids[n]=2+n%3;
        java.nio.FloatBuffer logits=java.nio.FloatBuffer.wrap(new float[]{0,1,4,5,10,2});
        check(dp.pick(logits,5,3)==3&&logits.get(4)<-10000&&logits.get(3)<5);
        System.out.println("PASS input cleaning x6, confidence gates x4, 3-gram and repetition penalty");
        check(CaptionStatus.retryDelay(false,true,1)==0&&CaptionStatus.retryDelay(false,false,1)>=60000);
        check(CaptionStatus.retryDelay(false,true,3)<0&&CaptionStatus.retryDelay(true,true,1)<0);
        check(Japanese.clean("えーと、").isEmpty()&&Japanese.clean("えっとね").equals("えっとね"));
        for(int i=0;i<4;i++){
            Sentences windows=new Sentences();
            check(windows.collect(Arrays.asList(new Cue(0,8000,"山".repeat(70))),"ja",8000,false).isEmpty());
            check(windows.collect(Arrays.asList(new Cue(8000,16000,"川".repeat(70))),"ja",16000,false).isEmpty());
            List<Sentences.Group> out=windows.collect(Arrays.asList(new Cue(i==3?16600:16599,i==1?24001:24000,"空".repeat(i==2?46:45))),"ja",24001,true);
            check(out.size()==(i==0?1:2));
        }
        System.out.println("PASS three windows, 24 seconds, 185 characters, 600ms pause and isolated filler");
        check(!CaptionStatus.trim(20)&&!CaptionStatus.trim(5)&&!CaptionStatus.trim(40));
        check(CaptionStatus.trim(10)&&CaptionStatus.trim(15)&&CaptionStatus.trim(80));
        check(CaptionStatus.waitLabel(true,true,false,false,42).equals("오프라인 42%"));
        check(CaptionStatus.waitLabel(false,true,false,false,42).equals("Wi-Fi 대기 중 42%"));
        check(CaptionStatus.waitLabel(false,true,true,true,42).equals("재시도 대기 중 42%"));
        check(CaptionStatus.offerMobile(true,false,false,false,true));
        check(!CaptionStatus.offerMobile(true,false,true,false,true));
        check(!CaptionStatus.offerMobile(true,false,false,true,true));
        check(CaptionStatus.counts(false,19,3,1).equals("완료 · ONNX 19 · ML Kit 3 · 원문 유지 1"));
        System.out.println("PASS trim policy, network states, mobile opt-in and final engine totals");
        check(Japanese.normalize("ﾊﾟﾝ は 3 個 ( ですか ? )").equals("パンは3個(ですか？)"));
        check(Japanese.translationInput("はーい！").equals("はい。"));
        check(Japanese.translationInput("はい？").equals("はい？"));
        check(Japanese.translationInput("はいけません。").equals("はいけません。"));
        check(Japanese.normalize("すごい !").equals("すごい！"));
        check(Japanese.translationInput("土所管に行く").equals("図書館に行く"));
        check(JaKoPhrases.polish("料金は５００円です。","요금은 50엔입니다.").equals("요금은 500엔입니다."));
        check(JaKoPhrases.polish("3階です。","2층이에요.").equals("3층이에요."));
        check(JaKoPhrases.polish("3階と5階です。","5층과 3층입니다.").equals("5층과 3층입니다."));
        check(JaKoPhrases.polish("1000円です。","약 9천 원입니다.").equals("약 9천 원입니다."));
        check(JaKoPhrases.polish("2.5秒","3초").equals("3초"));
        check(JaKoPhrases.polish("間に合いますか？","시간에 맞을까요?").equals("시간에 맞을까요?"));
        check(JaKoPhrases.polish("次のバスは何時に出ますか？","다음 버스는 몇 시에 나옵니까?").equals("다음 버스는 몇 시에 출발하나요?"));
        check(JaKoPhrases.polish("結果は何時に出ますか？","결과는 몇 시에 나와요?").equals("결과는 몇 시에 나와요?"));
        Map<String,String> dict=JaKoPhrases.parse("先輩 = 선배님\nはい = 예.");
        check("선배님".equals(JaKoPhrases.lookup("先 輩。",dict,false)));
        check("예.".equals(JaKoPhrases.lookup("はい！",dict,true)));
        check(JaKoPhrases.lookup("先輩じゃない。",dict,true)==null);
        check(JaKoPhrases.lookup("はい？",dict,true)==null);
        check(JaKoPhrases.lookup("わかりました。",dict,false)==null);
        check("알겠습니다.".equals(JaKoPhrases.lookup("わかりました。",dict,true)));
        check("생맥주 세 잔, 우롱차 한 잔, 닭튀김 주세요.".equals(JaKoPhrases.lookup("えーと、生ビール３つとウーロン茶１つあと、からあげお願いします。",dict,true)));
        check("입장권 두 장 주세요.".equals(JaKoPhrases.lookup("入場券を二枚お願いします。",dict,true)));
        check("커피 두 잔, 물 한 잔 주세요.".equals(JaKoPhrases.lookup("コーヒーふたつとお水ひとつください。",dict,true)));
        check(JaKoPhrases.lookup("コーヒー２つじゃなくてお茶をください。",dict,true)==null);
        check(JaKoPhrases.lookup("ビールをください？",dict,true)==null);
        check(JaKoPhrases.lookup("お水をくださいと頼んだ。",dict,true)==null);
        check(JaKoPhrases.lookup("水10杯ください",dict,true)==null);
        try{JaKoPhrases.parse("bad");throw new AssertionError();}catch(IllegalArgumentException expected){}
        File dual=File.createTempFile("dual18",".srt");
        ArrayList<Cue> pairTest=new ArrayList<>();
        pairTest.add(new Cue(0,2400,"안녕하세요.","こんにちは。"));
        pairTest.add(new Cue(2500,4400,"감사합니다.","ありがとうございます。"));
        save(dual,pairTest);
        ArrayList<Cue> paired=load(dual);Speech.paginate(paired);
        check(paired.size()==2&&paired.get(1).source.equals("ありがとうございます。"));
        check(!format(paired,true,0).contains("こんにちは")&&!format(paired,false,0).contains("こんにちは"));
        Files.write(dual.toPath(),format(paired,false,100).getBytes("UTF-8"));
        check(load(dual).get(0).source.isEmpty());
        save(dual,pairTest);Files.write(companion(dual).toPath(),new byte[]{1});
        check(load(dual).get(0).source.isEmpty()&&load(dual).size()==2);
        check(remove(dual)&&!companion(dual).exists());
        System.out.println("PASS Japanese register, order counters, negation guard, personal phrases, paired source persistence and export isolation");
        check("1".equals(JaKoPhrases.lookup("一",dict,true)));
        check("여기서 드시나요?".equals(JaKoPhrases.lookup("こちらでお召し上がりですか？",dict,true)));
        check("따뜻한 커피 맞죠?".equals(JaKoPhrases.lookup("ホットコーヒーですね。",dict,true)));
        Sentences service=new Sentences();
        List<Sentences.Group> turns=service.collect(Arrays.asList(new Cue(0,1100,"2"),new Cue(1100,2600,"いらっしゃいませ"),
            new Cue(3200,4400,"ホットコーヒーですね"),new Cue(4400,5800,"サイズは"),new Cue(5800,6700,"Mサイズでお願いします")),"ja",6700,true);
        check(turns.size()==5&&turns.get(3).text.equals("サイズは")&&turns.get(4).a==5800);
        check(!Japanese.turn("サイズは","まだ分からない。"));
        check(Japanese.turn("大丈夫なの","うん、大丈夫"));
        check(!Japanese.turn("彼は何歳なの","か知りたい"));
        ArrayList<Cue> c=new ArrayList<>();
        for(String[] pair:new String[][]{{"行った","よ"},{"そうだ","ね"},{"見る","けど"},{"大きい","の？"},{"行く","よ"},{"分かった","けど"},{"だよ","ね"},{"見る","の？"},{"帰る","かな"},{"終わる","かも"}}){
            Sentences seq=new Sentences();
            check(seq.collect(Arrays.asList(new Cue(0,900,pair[0])),"ja",900,false).isEmpty());
            List<Sentences.Group> got=seq.collect(Arrays.asList(new Cue(950,1600,pair[1])),"ja",1600,true);
            check(got.size()==1&&got.get(0).text.equals(pair[0]+pair[1]));
            Japanese.add(c,0,900,pair[0]);Japanese.add(c,950,1600,pair[1]);check(c.size()==1);c.clear();
        }
        for(String[] x:new String[][]{{"行った","もう遅い"},{"どうかな","はい"},{"大きい","本を読む"},{"見たの","そうだよ"}})
            check(new Sentences().collect(Arrays.asList(new Cue(0,900,x[0]),new Cue(920,1800,x[1])),"ja",1800,true).size()==2);
        for(String tr:new String[]{"오늘은 도서관에 간다","가".repeat(30),"오늘은 이른 아침에 도서관으로 가려고 합니다."}){
            Sentences.Group group=new Sentences.Group("ja");group.add(new Cue(0,1500,"今日の"));group.add(new Cue(1500,3000,"予定は"));
            group.emit(c,tr);check(c.size()==(tr.startsWith("오늘은 이른")?2:1));c.clear();
        }
        String line="あ".repeat(28);
        c.add(new Cue(0,4000,line+"\n"+line));
        Speech.paginate(c);Speech.paginate(c);check(c.size()==1&&c.get(0).b==4000);c.clear();
        Japanese.add(c,0,1300,"図書館に行く");
        Japanese.add(c,1300,4000,"本を読む。今日は晴れ。");
        check(c.size()==2&&c.get(0).text.equals("図書館に行く"));
        c.clear();
        Japanese.add(c,0,1300,"これから");
        Japanese.add(c,1450,5900,"図書館に行きましょう。明日は休み。");
        check(c.size()==2&&c.get(0).text.equals("これから図書館に行きましょう。")&&c.get(0).b==c.get(1).a);
        check(safeName("a<>:\\\"/|?*.mp4").equals("a_________"));
        check(safeName("NUL.mkv").equals("_NUL"));
        c.clear();
        for(int j=0;j<1900;j++)c.add(new Cue(j*1000,j*1000+900,"왼쪽 --> 오른쪽 & 2 < 3"));
        String v=format(c,true,0);
        check(v.length()>50000&&v.contains("왼쪽 --&gt; 오른쪽"));
        File f=File.createTempFile("test-subs",".vtt");
        Files.write(f.toPath(),v.getBytes("UTF-8"));
        ArrayList<Cue> out=load(f);check(out.size()==1900&&out.get(1899).text.equals(c.get(1899).text));f.delete();
        c.clear();String t="일본어 음성에서 한국어 번역 자막으로 전환하는 중입니다. 긴 문장이 한 화면에서 잘리지 않도록 나누어서 표시합니다.";
        c.add(new Cue(0,6000,t));Speech.paginate(c);
        check(c.size()>=2&&c.get(0).b==c.get(1).a&&c.get(c.size()-1).b==6000);
        for(int n=32;n<=42;n++){
            String sample="오늘은 날씨가 좋아서 친구들과 함께 도서관에 가서 책을 읽기로 했습니다. 오늘은 정말 맑습니다.".substring(0,n).trim();
            c.clear();c.add(new Cue(170,4350,sample));Speech.paginate(c);
            check(c.size()==1&&c.get(0).a==170&&c.get(0).b==4350);
            check(c.get(0).text.split("\\n").length==2&&c.get(0).text.replace('\n',' ').equals(sample));
        }
        for(int n=1;n<=240;n++){
            String chunk=String.join("",Collections.nCopies(n,"가"));
            c.clear();c.add(new Cue(10,10+n*100,chunk));Speech.paginate(c);
            int count=0;
            for(Cue row:c){
                check(row.text.split("\\n").length<=2&&row.a==10+count*100);
                count+=row.text.replace("\n","").length();check(row.b==10+count*100);
            }
            check(count==n);
        }
        String unequal="あいうえおかきくけこさしすせそたちつてとなにぬねの、はひふへほまみむめもやゆよらりるれろわをんあいうえおかきくけこさしすせそ";
        c.clear();c.add(new Cue(100,100+100*unequal.length(),unequal));Speech.paginate(c);
        check(c.size()==2&&c.get(0).b==2700&&c.get(1).a==2700);
        String kana=Speech.wrap("あしたの旅行にはウーロンチャーを持っていきましょう。");
        check(!kana.contains("\nー")&&!kana.contains("\nャ"));
        Sentences g=new Sentences();
        check(g.collect(Arrays.asList(new Cue(0,800,"明日は")),"ja",800,false).isEmpty());
        check(g.collect(Arrays.asList(new Cue(800,1600,"映画を見る")),"ja",1600,false).isEmpty());
        check(g.collect(Arrays.asList(new Cue(1600,2900,"予定です。")),"ja",2900,true).get(0).text.equals("明日は映画を見る予定です。"));
        check(g.collect(Arrays.asList(new Cue(0,800,"明日は"),new Cue(1400,2500,"晴れです。")),"ja",2500,true).size()==2);
        check(g.collect(Arrays.asList(new Cue(0,1800,"行きます"),new Cue(1850,2600,"か？")),"ja",2600,true).size()==1);
        check(g.collect(Arrays.asList(new Cue(0,3000,"どこですか？駅です。")),"ja",3000,true).size()==2);
        check(g.collect(Arrays.asList(new Cue(0,1200,"試験の")),"ja",1200,false).isEmpty());
        check(g.collect(Arrays.asList(new Cue(1200,2500,"new words.")),"en",2500,true).size()==2);
        check(g.collect(Arrays.asList(new Cue(0,1200,"まだ途中")),"ja",1200,false).isEmpty());
        check(g.collect(Collections.emptyList(),"ja",1200,true).size()==1&&g.pending==null);
        for(String[] a:new String[][]{{"en","We can meet at the station","Station, at noon.","at noon."},
            {"ko","내일 도서관","도서관 앞에서 만나자","앞에서 만나자"},
            {"ja","これから図書館","図書館に行こう。","に行こう。"},
            {"es","en el mercado","mercado de hoy","de hoy"}}){
            Speech sp=new Speech();c.clear();sp.add(c,a[0],0,2000,a[1]);c.clear();
            sp.add(c,a[0],1900,3500,a[2]);
            check(c.size()==1&&c.get(0).a==2000&&c.get(0).text.equals(a[3]));
            sp=new Speech();c.clear();sp.add(c,a[0],0,2000,a[1]);sp.add(c,a[0],2700,3500,a[2]);
            check(c.get(1).text.equals(a[2]));
        }
        check(Speech.trimOverlap("the planet","net profit",true,true).equals("net profit"));
        check(Speech.trimOverlap("감사합니다","합니다만",true,false).equals("합니다만"));
        check(Speech.trimOverlap("a red apple","apple tree",false,false).equals("tree"));
        System.out.println("PASS multilingual overlap, gaps, grouping, EOF, 2 lines, proportional timing");
        Estimate e=new Estimate();e.begin(0,0);
        check(e.progress(115000,25000,200000,100000)==0);
        check(e.progress(145000,50000,200000,20000)==205000);
        e.progress(155000,75000,200000,0);
        check(e.progress(265000,100000,200000,0)==305000);
        System.out.println("Japanese, filename, >50k export, VTT, pagination and ETA OK");
    }
}
