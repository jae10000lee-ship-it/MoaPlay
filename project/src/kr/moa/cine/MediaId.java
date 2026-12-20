package kr.moa.cine;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.security.*;
final class MediaId {
    static String of(FileChannel ch)throws IOException{
        try{
            MessageDigest d=MessageDigest.getInstance("SHA-256");
            long n=ch.size();if(n<=0)throw new EOFException();
            d.update(ByteBuffer.allocate(8).putLong(n).array());
            ByteBuffer b=ByteBuffer.allocate((int)Math.min(n,1048576));
            for(long start:new long[]{0,n-b.capacity()}){
                b.clear();
                while(b.hasRemaining())if(ch.read(b,start+b.position())<=0)throw new EOFException();
                d.update(b.array());
            }
            StringBuilder out=new StringBuilder();
            for(byte v:d.digest())out.append(String.format(java.util.Locale.ROOT,"%02x",v));
            return out.toString();
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
