package kr.moa.cine;
import android.view.*;
import android.widget.*;
import android.media.AudioAttributes;
import java.util.*;
import java.io.*;
import java.util.function.IntConsumer;
import org.videolan.libvlc.*;
import org.videolan.libvlc.util.VLCVideoLayout;
import static android.view.ViewGroup.LayoutParams.*;

final class Playback {
    static class Track{
        final String name;final int id;
        Track(int i,String n){id=i;name=n;}
    }
    final boolean platform;
    final MediaPlayer vl;
    final android.media.MediaPlayer sys;
    boolean prepared,wants,closed,failed,started;
    private IntConsumer listener;
    private SurfaceView surface;
    private VLCVideoLayout frame;
    private MediaPlayer.ScaleType scale=MediaPlayer.ScaleType.SURFACE_BEST_FIT;
    int selectedAudio=-1;
    Playback(LibVLC engine,boolean device){
        platform=device;
        if(device){
            vl=null;sys=new android.media.MediaPlayer();
            sys.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            sys.setOnPreparedListener(p->{
                if(closed||failed)return;
                prepared=true;
                try{selectedAudio=sys.getSelectedTrack(android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);}catch(Exception ignored){}
                resize();maybeStart();
            });
            sys.setOnVideoSizeChangedListener((p,x,y)->resize());
            sys.setOnCompletionListener(p->{if(!closed&&!failed){wants=false;started=false;fire(MediaPlayer.Event.EndReached);}});
            sys.setOnErrorListener((p,a,b)->{if(!closed&&!failed){failed=true;fire(MediaPlayer.Event.EncounteredError);}return true;});
        }else{
            sys=null;vl=new MediaPlayer(engine);
            vl.setEventListener(e->fire(e.type));
        }
    }
    void setEventListener(IntConsumer l){listener=l;}
    void fire(int code){if(!closed&&listener!=null)listener.accept(code);}
    void load(LibVLC engine,FileDescriptor fd,boolean hw,boolean captions)throws IOException{
        if(platform){sys.setDataSource(fd);sys.prepareAsync();}
        else {
            Media m=new Media(engine,fd);
            try{
                m.setHWDecoderEnabled(hw,false);
                m.addOption(":file-caching=500");
                if(captions)m.addOption(":sub-track=-1");
                vl.setMedia(m);
            }finally{m.release();}
        }
    }
    boolean attached(){return platform || vl.getVLCVout().areViewsAttached();}
    void attachViews(VLCVideoLayout root, Object unused, boolean subs, boolean texture){
        if(!platform){vl.attachViews(root,null,subs,texture);return;}
        frame=root;
        surface=new SurfaceView(root.getContext());
        surface.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder h){if(!closed&&!failed){sys.setDisplay(h);resize();maybeStart();}}
            public void surfaceChanged(SurfaceHolder h,int fmt,int w,int height){}
            public void surfaceDestroyed(SurfaceHolder h){if(!closed&&!failed)sys.setDisplay(null);}
        });
        root.addView(surface,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT,Gravity.CENTER));
        root.addOnLayoutChangeListener((v,l,t,r,b,left,top,right,bottom)->{if(r-l!=right-left||b-t!=bottom-top)resize();});
    }
    void resize(){
        if(!platform||closed||failed||!prepared||frame==null||surface==null)return;
        int w=frame.getWidth(),h=frame.getHeight(),a=sys.getVideoWidth(),b=sys.getVideoHeight();
        if(w*h<=0||a*b<=0)return;
        float ratio=a/(float)b;
        if(scale==MediaPlayer.ScaleType.SURFACE_16_9)ratio=16f/9;
        if(scale==MediaPlayer.ScaleType.SURFACE_4_3)ratio=4f/3;
        if(scale==MediaPlayer.ScaleType.SURFACE_ORIGINAL){w=a;h=b;}
        else if(scale!=MediaPlayer.ScaleType.SURFACE_FILL){
            boolean crop=scale==MediaPlayer.ScaleType.SURFACE_FIT_SCREEN;
            if((w/(float)h>ratio)!=crop)w=Math.round(h*ratio);else h=Math.round(w/ratio);
        }
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(lp.width!=w||lp.height!=h){lp.width=w;lp.height=h;surface.setLayoutParams(lp);}
    }
    void setVideoScale(MediaPlayer.ScaleType s){if(!platform)vl.setVideoScale(s);else{scale=s;resize();}}
    boolean portrait(){
        if(platform)return !closed && !failed && prepared && sys.getVideoHeight()>sys.getVideoWidth();
        org.videolan.libvlc.interfaces.IMedia.VideoTrack t=vl.getCurrentVideoTrack();
        return t!=null&&t.height>t.width;
    }
    void detachViews(){if(!platform)vl.detachViews();}
    void release(){
        closed=true;listener=null;
        if(platform)sys.release();
        else {vl.setEventListener(null);vl.stop();vl.detachViews();vl.release();}
    }
    void maybeStart(){
        if(wants&&prepared&&!closed&&!failed&&!started&&surface!=null&&surface.getHolder().getSurface().isValid()){
            try{sys.start();started=true;fire(MediaPlayer.Event.Playing);}
            catch(IllegalStateException ex){failed=true;fire(MediaPlayer.Event.EncounteredError);}
        }
    }
    boolean isPlaying(){return platform?started&&!failed:vl.isPlaying();}
    void play(){if(platform){wants=true;maybeStart();}else vl.play();}
    void pause(){
        if(!platform){vl.pause();return;}
        wants=false;
        if(started&&!closed&&!failed){sys.pause();started=false;fire(MediaPlayer.Event.Paused);}
    }
    long getTime(){return platform?(prepared&&!failed?sys.getCurrentPosition():0):vl.getTime();}
    long getLength(){return platform?(prepared&&!failed?sys.getDuration():0):vl.getLength();}
    void setTime(long t){if(!platform)vl.setTime(t);else if(prepared&&!failed)sys.seekTo(t,android.media.MediaPlayer.SEEK_CLOSEST);}
    void setRate(float speed){
        if(!platform){vl.setRate(speed);return;}
        if(prepared&&!failed){
            try{sys.setPlaybackParams(sys.getPlaybackParams().setSpeed(speed));if(!started)sys.pause();}catch(Exception ignored){}
        }
    }
    Track[] tracks(boolean sub){
        ArrayList<Track> list=new ArrayList<>();
        if(platform){
            if(!sub&&prepared&&!failed)try{
                android.media.MediaPlayer.TrackInfo[] tracks=sys.getTrackInfo();
                for(int i=0;i<tracks.length;i++)if(tracks[i].getTrackType()==android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO){
                    String lang=tracks[i].getLanguage();
                    list.add(new Track(i,"오디오 "+(list.size()+1)+(lang==null||"und".equals(lang)?"":"  ·  "+lang)));
                }
            }catch(Exception ignored){}
        }else{
            MediaPlayer.TrackDescription[] tracks=sub?vl.getSpuTracks():vl.getAudioTracks();
            if(tracks!=null)for(MediaPlayer.TrackDescription tr:tracks)list.add(new Track(tr.id,tr.name));
        }
        return list.toArray(new Track[0]);
    }
    Track[] getAudioTracks(){return tracks(false);}
    Track[] getSpuTracks(){return tracks(true);}
    int getSpuTracksCount(){return platform?0:vl.getSpuTracksCount();}
    int getSpuTrack(){return platform?-1:vl.getSpuTrack();}
    int getAudioTrack(){return platform?selectedAudio:vl.getAudioTrack();}
    void setSpuTrack(int id){if(!platform)vl.setSpuTrack(id);}
    void setAudioTrack(int id){
        if(!platform)vl.setAudioTrack(id);
        else if(prepared&&!failed)try{sys.selectTrack(id);selectedAudio=id;}catch(Exception ignored){}
    }
}
