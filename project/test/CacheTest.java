package kr.moa.cine;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.*;
public class CacheTest {
 public static void main(String[] args)throws Exception{
  Path a=Files.createTempFile("drive","mp4"),b=Files.createTempFile("local","mp4");
  byte[] bytes=new byte[2248576];new Random(19).nextBytes(bytes);Files.write(a,bytes);Files.write(b,bytes);
  try(FileChannel x=FileChannel.open(a);FileChannel y=FileChannel.open(b)){
   assert MediaId.of(x).equals(MediaId.of(y));assert x.position()==0;
   bytes[bytes.length-1]++;Files.write(b,bytes);assert !MediaId.of(x).equals(MediaId.of(y));
  }finally{Files.delete(a);Files.delete(b);}
  List<long[]> spans=Arrays.asList(new long[]{0,30000},new long[]{30000,60000});
  assert SubtitleTimeline.gaps(20000,60000,spans).isEmpty();
  assert SubtitleTimeline.gaps(20000,70000,spans).get(0)[0]==60000;
  assert SubtitleTimeline.shortLine("うん！").equals("응")&&SubtitleTimeline.shortLine("うん、行く")==null;
  assert SubtitleTimeline.key("Ａ　Ｂ。").equals("AB");
  System.out.println("PASS content identity, seek coverage, memory keys and whole-line replies");
 }
}
