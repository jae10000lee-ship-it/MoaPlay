package kr.moa.cine;
import android.media.*;
import java.io.*;
import java.nio.*;
final class Aac {
    static byte[] encode(float[] pcm)throws Exception{
        MediaFormat format=MediaFormat.createAudioFormat("audio/mp4a-latm",16000,1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE,32000);
        MediaCodec codec=MediaCodec.createEncoderByType("audio/mp4a-latm");
        try{
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long start=System.nanoTime();
            int pos=0;
            boolean eof=false;
            while(!Thread.currentThread().isInterrupted()&&System.nanoTime()-start<10000000000L){
                int i=eof?-1:codec.dequeueInputBuffer(2000);
                if(i>=0){
                    ByteBuffer in=codec.getInputBuffer(i).order(ByteOrder.LITTLE_ENDIAN);
                    in.clear();
                    int count=Math.min(pcm.length-pos,in.remaining()/2);
                    for(int j=0;j<count;j++)in.putShort((short)Math.round(32767*Math.max(-1,Math.min(1,pcm[pos+j]))));
                    eof=count==0;
                    codec.queueInputBuffer(i,0,2*count,pos*1000000L/16000,eof?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                    pos+=count;
                }
                i=codec.dequeueOutputBuffer(info,2000);
                if(i<0)continue;
                if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                    int len=info.size+7;
                    if(len>8191)throw new IOException();
                    // ADTS MPEG-4 AAC-LC, frequency index 8, mono
                    bytes.write(new byte[]{-1,-15,0x60,(byte)(0x40|(len>>11)),(byte)(len>>3),(byte)((len<<5)|31),-4});
                    ByteBuffer buf=codec.getOutputBuffer(i);buf.position(info.offset);
                    byte[] frame=new byte[info.size];buf.get(frame);bytes.write(frame);
                }
                codec.releaseOutputBuffer(i,false);
                if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0&&bytes.size()>0)return bytes.toByteArray();
            }
            throw new IOException("AAC");
        }finally{codec.release();}
    }
}
