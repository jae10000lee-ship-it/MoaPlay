package kr.moa.cine;
import static kr.moa.cine.Subs.*;
import java.io.*;
import java.util.*;
import java.nio.charset.*;
public class SubsTest {
    static void check(boolean result){if(!result)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        String text="1\r\n00:00:01,250 --> 00:00:03,440\r\n안녕하세요.\r\n반갑습니다.\r\n\r\n2\r\n00:00:05,000 --> 00:00:07,500\r\n<i>둘째</i> 자막\r\n";
        ArrayList<Cue> cues=parse(text);
        check(cues.size()==2&&cues.get(0).a==1250&&cues.get(1).text.equals("둘째 자막"));
        check(active(cues,1249)==-1&&active(cues,1250)==0&&active(cues,3440)==-1&&active(cues,6800)==1);
        for(boolean web:new boolean[]{false,true}){
            ArrayList<Cue> other=parse(format(cues,web,500));
            check(other.size()==2&&other.get(0).a==1750&&other.get(1).b==8000);
            check(other.get(0).text.equals("안녕하세요.\n반갑습니다."));
        }
        check(parse("WEBVTT\n\n00:01.200 --> 00:03.555 align:left\nHi!\n").get(0).a==1200);
        check(read(new ByteArrayInputStream(text.getBytes("MS949"))).get(1).text.equals("둘째 자막"));
        check(read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_16))).size()==2);
        check(parse("<SAMI><SYNC Start=800><P>아침<br>산책<SYNC Start=1700><P>&nbsp;</SAMI>").get(0).text.equals("아침\n산책"));
        check(parse("Dialogue: 0,0:00:08.50,0:00:10.15,Default,,0,0,0,,{\\b1}좋은 아침").get(0).a==8500);
        check(time("02:34:01.250")==9241250);
        check(clock(3663000).equals("1:01:03"));
        File f=File.createTempFile("moa",".srt");
        save(f,cues);check(load(f).size()==2);f.delete();
        ArrayList<Cue> generated=new ArrayList<>();
        appendSpeech(generated,new Cue(0,4900,"오늘은 날씨가 좋습니다. 잠시"));
        appendSpeech(generated,new Cue(4900,8600,"후에 출발합니다."));
        check(generated.get(0).text.equals("오늘은 날씨가 좋습니다.")&&generated.get(1).text.equals("잠시 후에 출발합니다.")&&generated.get(1).a==generated.get(0).b);
        check(id("test").length()==32);
        System.out.println("Subtitle tests passed: SRT, VTT, ASS, SMI, UTF16, MS949, saved cue timing, delayed export, active cue, timestamp.");
    }
}
