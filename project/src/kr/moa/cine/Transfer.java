package kr.moa.cine;
import java.io.*;
import java.nio.file.*;
final class Transfer {
    interface Progress{boolean update(long bytes,long size);}
    static void copy(InputStream in,File dest,long size,Progress cb)throws IOException{
        File part=File.createTempFile("video-", ".part",dest.getParentFile());
        try{
            long n=0;
            try(FileOutputStream out=new FileOutputStream(part)){
                byte[] buf=new byte[131072];
                for(int k;(k=in.read(buf))!=-1;){
                    if(!cb.update(n,size))throw new InterruptedIOException();
                    if((n&4194303)==0&&part.getUsableSpace()<buf.length*2)throw new IOException("space");
                    out.write(buf,0,k);n+=k;
                }
                if(size>0&&size!=n||n==0)throw new EOFException();
                if(!cb.update(n,size))throw new InterruptedIOException();
                out.getFD().sync();
            }
            Files.move(part.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
        }finally{part.delete();}
    }
    static String reason(Throwable t,boolean cloud){
        if(t instanceof SecurityException)return "열람 권한이 만료됐어요.";
        if("space".equals(t.getMessage()))return "영상 저장 공간이 부족합니다. 여유 공간을 확보해 주세요.";
        if(cloud&&t instanceof IOException)return "드라이브에서 영상을 받지 못했어요. 네트워크를 확인해 주세요.";
        return "영상 위치와 접근 권한을 확인해 주세요.";
    }
}
