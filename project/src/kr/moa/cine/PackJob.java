package kr.moa.cine;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.io.*;
import java.util.concurrent.*;

// A system-scheduled job owns the transfer. It has no reference to a Live or Work instance.
public final class PackJob extends JobService {
    static final int ID=16105;
    static final String CHANNEL="jako16";
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    static final Handler main=new Handler(Looper.getMainLooper());
    static volatile boolean pending;
    static volatile JobParameters active;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("moa",MODE_PRIVATE);}
    static boolean metered(Context c){return c.getSystemService(ConnectivityManager.class).isActiveNetworkMetered();}
    static volatile boolean mobileAllowed,retrying;
    static volatile String state="";
    static int revision;
    static boolean offline(Context c){
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    static String suffix(){String label=state;return label.isEmpty()?"":" · 일한 모델 "+label;}
    static boolean canAllow(Context c){
        return pending&&CaptionStatus.offerMobile(pending,JaKoPack.running,mobileAllowed,offline(c),metered(c));
    }
    static ConnectivityManager.NetworkCallback watcher;
    static synchronized void watch(Context ctx){
        if(watcher!=null)return;
        Context app=ctx.getApplicationContext();
        watcher=new ConnectivityManager.NetworkCallback(){
            public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){refresh(app,false);}
            public void onLost(Network n){refresh(app,false);}
        };
        try{app.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(watcher,main);}
        catch(RuntimeException ignored){watcher=null;}
    }
    static synchronized void unwatch(Context c){
        if(watcher!=null)try{c.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(watcher);}
        catch(RuntimeException ignored){}
        watcher=null;
    }
    static synchronized void restore(Context c){
        if(!pending){
            JobInfo j=c.getSystemService(JobScheduler.class).getPendingJob(ID);
            if(j==null)return;
            pending=true;mobileAllowed=j.getExtras().getBoolean("mobile");
            retrying=prefs(c).getBoolean("packRetry",false);
        }
        watch(c);refresh(c,true);
    }
    static synchronized void refresh(Context c,boolean force){
        if(!pending||JaKoPack.running)return;
        String next=CaptionStatus.waitLabel(offline(c),metered(c),mobileAllowed,retrying,
            JaKoPack.percent(JaKoPack.directory(c.getNoBackupFilesDir())));
        if(force||!next.equals(state)){state=JaKoPack.progress=next;notice(c,next,true);}
    }
    static boolean waiting(Context c){
        return pending||JaKoPack.running||c.getSystemService(JobScheduler.class).getPendingJob(ID)!=null;
    }
    static synchronized void schedule(Context c,boolean manual,boolean mobile){
        if(JaKoPack.ready(JaKoPack.directory(c.getNoBackupFilesDir())))return;
        if(!manual&&(prefs(c).getBoolean("packPaused",false)||waiting(c)))return;
        if(manual)prefs(c).edit().remove("packPrev").remove("packLast").remove("packStops").putBoolean("packPaused",false).apply();
        if(JaKoPack.running)return;
        enqueue(c,manual||mobile,0);
    }
    static synchronized void enqueue(Context c,boolean mobile,long latency){
        revision++;mobileAllowed=mobile;retrying=latency>0;
        prefs(c).edit().putBoolean("packRetry",retrying).apply();
        PersistableBundle args=new PersistableBundle();args.putBoolean("mobile",mobile);
        JobInfo.Builder job=new JobInfo.Builder(ID,new ComponentName(c,PackJob.class))
            .setExtras(args).setRequiredNetworkType(mobile?JobInfo.NETWORK_TYPE_ANY:JobInfo.NETWORK_TYPE_UNMETERED)
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL);
        if(latency>0)job.setMinimumLatency(latency);
        if(Build.VERSION.SDK_INT>=28)job.setEstimatedNetworkBytes(JaKoPack.TOTAL,0);
        pending=c.getSystemService(JobScheduler.class).schedule(job.build())==JobScheduler.RESULT_SUCCESS;
        if(pending){watch(c);refresh(c,true);}
        else{state="";unwatch(c);notice(c,JaKoPack.progress="예약 실패",false);}
    }
    static synchronized void pause(Context c){
        prefs(c).edit().putBoolean("packPaused",true).putBoolean("packRetry",false).apply();
        revision++;state="";unwatch(c);active=null;pending=false;JaKoPack.running=false;JaKoPack.progress="";
        c.getSystemService(JobScheduler.class).cancel(ID);
        c.getSystemService(NotificationManager.class).cancel(ID);
    }
    public static class Stop extends BroadcastReceiver{
        public void onReceive(Context c,Intent i){pause(c);}
    }
    static void notice(Context c,String msg,boolean ongoing){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"일한 번역 모델",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentIntent(PendingIntent.getActivity(c,ID,new Intent(c,Main.class).setAction("kr.moa.cine.PACK"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
            .setContentTitle("모아플레이 · 일본어 번역 모델").setContentText(msg).setOngoing(ongoing).setOnlyAlertOnce(true);
        if(ongoing)b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"중지",
            PendingIntent.getBroadcast(c,ID,new Intent(c,Stop.class),PendingIntent.FLAG_IMMUTABLE)).build());
        try{nm.notify(ID,b.build());}catch(RuntimeException ignored){}
    }
    public boolean onStartJob(JobParameters p){
        if(prefs(this).getBoolean("packPaused",false)){pending=false;return false;}
        active=p;pending=JaKoPack.running=true;
        revision++;mobileAllowed=p.getExtras().getBoolean("mobile");watch(this);
        state=JaKoPack.progress="이어받기 준비 "+JaKoPack.percent(JaKoPack.directory(getNoBackupFilesDir()))+"%";
        notice(this,state,true);
        File dir=JaKoPack.directory(getNoBackupFilesDir());
        io.execute(()->{
            if(active!=p)return;
            String result="설치 완료";boolean retry=false;
            try{
                if(!JaKoPack.ready(dir))JaKoPack.install(dir,msg->main.post(()->{
                    if(active==p){state=JaKoPack.progress=msg.replace("일본어 번역 모델 준비 ","받는 중 ");notice(this,state,true);}
                }),()->active!=p);
                if(!"llm".equals(prefs(this).getString("engine18","onnx")))JaKoOnnxTranslator.preload(dir);
            }catch(Exception e){
                boolean space="space".equals(e.getMessage());
                retry=!space&&!(e instanceof JaKoPack.Permanent);
                result=space?"여유 공간 650MB 필요":retry?"재시도 대기 중":"자동 재시도 중단 · "+e.getMessage();
            }
            final String message=result;final boolean again=retry;
            main.post(()->{
                if(active!=p)return;
                active=null;JaKoPack.running=false;pending=again;JaKoPack.progress=message;
                retrying=again;
                prefs(this).edit().putBoolean("packRetry",again).putBoolean("packPaused",!again&&!"설치 완료".equals(message)).apply();
                if(again)refresh(this,true);
                else{unwatch(this);state="설치 완료".equals(message)?"":message;notice(this,message,false);}
                jobFinished(p,again);
            });
        });
        return true;
    }
    public boolean onStopJob(JobParameters p){
        if(active!=p)return false;
        active=null;JaKoPack.running=false;
        SharedPreferences sp=prefs(this);
        int reason=Build.VERSION.SDK_INT>=34?p.getStopReason():-1;
        boolean network=reason==-1||reason==JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY;
        long now=System.currentTimeMillis(),prev=sp.getLong("packPrev",0),last=sp.getLong("packLast",0);
        int stops=now>=prev&&now-prev<60000?3:now>=last&&now-last<60000?2:1;
        sp.edit().putLong("packPrev",last).putLong("packLast",now).putInt("packStops",stops).apply();
        long delay=CaptionStatus.retryDelay(sp.getBoolean("packPaused",false)||reason==JobParameters.STOP_REASON_USER,network,stops);
        if(delay<0){
            revision++;pending=retrying=false;unwatch(this);
            sp.edit().putBoolean("packPaused",true).putBoolean("packRetry",false).apply();
            state=JaKoPack.progress=stops>=3?"자동 재시도 중단 · 시스템 제한":"재시도 대기 중지";
            notice(this,state,false);return false;
        }
        final int ticket=++revision;
        main.post(()->{
            synchronized(PackJob.class){
                if(ticket==revision&&pending&&active==null&&!prefs(this).getBoolean("packPaused",false))
                    enqueue(getApplicationContext(),mobileAllowed,delay);
            }
        });
        return false;
    }
}
