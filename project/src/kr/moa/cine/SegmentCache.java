package kr.moa.cine;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.*;
import static kr.moa.cine.Subs.*;

final class SegmentCache implements SubtitleTimeline.Memory {
    static SQLiteDatabase db;
    final String media;final int track;
    static synchronized SegmentCache get(Context c,Uri u,int t){
        if(db==null){
            SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(new File(c.getFilesDir(),"segments.db"),null);
            d.enableWriteAheadLogging();
            schema(d);db=d;
        }
        return new SegmentCache(key(c,u),t);
    }
    static void schema(SQLiteDatabase d){
            d.execSQL("CREATE TABLE IF NOT EXISTS media(id TEXT PRIMARY KEY,duration_ms INTEGER,created INTEGER)");
            d.execSQL("CREATE TABLE IF NOT EXISTS seg(media TEXT,track INTEGER,t0 INTEGER,t1 INTEGER,ja TEXT,ko TEXT,speaker TEXT,engine TEXT,conf REAL,state INTEGER,updated INTEGER,norm TEXT,PRIMARY KEY(media,track,t0))");
            d.execSQL("CREATE INDEX IF NOT EXISTS memo ON seg(media,norm,state)");
            d.execSQL("CREATE TABLE IF NOT EXISTS story(media TEXT PRIMARY KEY,json TEXT)");
            d.execSQL("CREATE TABLE IF NOT EXISTS span(media TEXT,track INTEGER,a INTEGER,b INTEGER,PRIMARY KEY(media,track,a))");
            // 1.9.9 rows keep NULL here: still shown and exported, but not copied onto other lines.
            boolean known=false;
            try(Cursor c=d.rawQuery("PRAGMA table_info(seg)",new String[0])){while(c.moveToNext())known|="cfg".equals(c.getString(1));}
            if(!known)d.execSQL("ALTER TABLE seg ADD COLUMN cfg TEXT");
    }
    /** Tone and personal dictionary the saved lines were made with. */
    volatile String cfg="";
    static String config(int style,Map<String,String> terms){return style+"/"+Integer.toHexString(new TreeMap<>(terms).toString().hashCode());}
    // end schema
    static SegmentCache get(Context c,Uri u,int t,String lang){SegmentCache base=get(c,u,t);return "ja".equals(lang)?base:new SegmentCache(Lang.media(base.media,lang),t);}
    static String key(Context c,Uri u){String old=id(u.toString());return c.getSharedPreferences("moa",0).getString("mid."+old,old);}
    static synchronized void attach(Context c,Uri u,ParcelFileDescriptor fd)throws IOException{
        String old=id(u.toString()),m;
        try(FileInputStream f=new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.getFileDescriptor()))){m=MediaId.of(f.getChannel());}
        SharedPreferences p=c.getSharedPreferences("moa",0);
        if(!p.contains("mid."+old)){
            SharedPreferences.Editor e=p.edit();
            for(String s:new String[]{"-pos","-len","-delay"})if(!p.contains(m+s)&&p.contains(old+s))e.putLong(m+s,p.getLong(old+s,0));
            if(p.contains("bill196."+old)&&!p.contains("bill196."+m))e.putString("bill196."+m,p.getString("bill196."+old,""));
            for(String s:new String[]{".srt",".part",".srt.jp",".part.jp"}){
                File a=new File(c.getFilesDir(),old+s),b=new File(c.getFilesDir(),m+s);
                if(a.isFile()&&!b.exists())java.nio.file.Files.copy(a.toPath(),b.toPath());
            }
            SharedPreferences dest=c.getSharedPreferences("checkpoint-"+m,0);
            if(dest.getAll().isEmpty()){
                SharedPreferences.Editor ed=dest.edit();
                for(Map.Entry<String,?> item:c.getSharedPreferences("checkpoint-"+old,0).getAll().entrySet()){
                    String k=item.getKey();Object v=item.getValue();
                    if(v instanceof Long)ed.putLong(k,(Long)v);else if(v instanceof Integer)ed.putInt(k,(Integer)v);
                    else if(v instanceof Boolean)ed.putBoolean(k,(Boolean)v);else if(v instanceof String)ed.putString(k,(String)v);
                }
                ed.apply();
            }
            e.apply();
        }
        p.edit().putString("mid."+old,m).apply();
        get(c,u,0);
        db.execSQL("INSERT OR IGNORE INTO media VALUES(?,?,?)",new Object[]{m,p.getLong(m+"-len",0),System.currentTimeMillis()});
    }
    SegmentCache(String m,int t){media=m;track=t;}
    public String recall(String source){
        // A short reply depends on the scene ("もういい"), so only long lines are safe to repeat elsewhere.
        String norm=SubtitleTimeline.key(source);if(norm.codePointCount(0,norm.length())<8)return null;
        try(Cursor c=db.rawQuery("SELECT ko FROM seg WHERE media=? AND track=? AND norm=? AND state=2 AND cfg=? ORDER BY updated DESC LIMIT 1",new String[]{media,""+track,norm,cfg})){return c.moveToFirst()?c.getString(0):null;}
    }
    /** The very same line, already confirmed: a restart or a seek must not buy it twice. */
    String confirmed(Cue line){
        String norm=SubtitleTimeline.key(line.text);if(norm.isEmpty())return null;
        try(Cursor c=db.rawQuery("SELECT ko FROM seg WHERE media=? AND track=? AND norm=? AND state=2 AND t0 BETWEEN ? AND ? ORDER BY abs(t0-?) LIMIT 1",
            new String[]{media,""+track,norm,""+(line.a-1500),""+(line.a+1500),""+line.a})){return c.moveToFirst()?c.getString(0):null;}
    }
    public void retain(long a,long b,String ja,String ko,String engine,int state){put(a,b,ja,ko,"",engine,state);}
    void put(long a,long b,String ja,String ko,String speaker,String engine,int state){
        if(b<=a)return;
        db.execSQL("INSERT OR REPLACE INTO seg(media,track,t0,t1,ja,ko,speaker,engine,conf,state,updated,norm,cfg) SELECT ?,?,?,?,?,?,?,?,NULL,?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM seg WHERE media=? AND track=? AND t0=? AND state>?)",
            new Object[]{media,track,a,b,ja,ko,speaker,engine,state,System.currentTimeMillis(),SubtitleTimeline.key(ja),cfg,media,track,a,state});
    }
    void cover(long a,long b,long duration){
        if(b<=a||b==Long.MAX_VALUE)return;
        db.execSQL("INSERT OR REPLACE INTO span VALUES(?,?,?,max(?,coalesce((SELECT b FROM span WHERE media=? AND track=? AND a=?),0)))",new Object[]{media,track,a,b,media,track,a});
        if(duration>0)db.execSQL("UPDATE media SET duration_ms=max(duration_ms,?) WHERE id=?",new Object[]{duration,media});
    }
    String[] args(long a,long b){return new String[]{media,""+track,""+a,""+b};}
    ArrayList<long[]> coverage(long a,long b){
        List<long[]> spans=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT a,b FROM span WHERE media=? AND track=? AND b>? AND a<? ORDER BY a",args(a,b))){
            while(c.moveToNext())spans.add(new long[]{c.getLong(0),c.getLong(1)});
        }
        return SubtitleTimeline.gaps(a,b,spans);
    }
    ArrayList<Cue> range(long a,long b){
        ArrayList<Cue> rows=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT t0,t1,ko,ja FROM seg WHERE media=? AND track=? AND t1>? AND t0<? AND state>0 ORDER BY t0",args(a,b))){
            while(c.moveToNext())rows.add(new Cue(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3)));
        }
        Speech.paginate(rows);return rows;
    }
    ArrayList<Cue> sources(long a,long b,boolean drafts){
        ArrayList<Cue> rows=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT t0,t1,ja FROM seg WHERE media=? AND track=? AND t0>=? AND t0<? AND state"+(drafts?"=1":">0")+" ORDER BY t0",args(a,b))){
            while(c.moveToNext())rows.add(new Cue(c.getLong(0),c.getLong(1),c.getString(2)));
        }
        return rows;
    }
    String story(){
        try(Cursor c=db.rawQuery("SELECT json FROM story WHERE media=?",new String[]{media})){return c.moveToFirst()?c.getString(0):"{}";}
    }
    void story(String json){db.execSQL("INSERT OR REPLACE INTO story VALUES(?,?)",new Object[]{media,json});}
    org.json.JSONArray before(long start,int n)throws org.json.JSONException{
        org.json.JSONArray a=new org.json.JSONArray();
        try(Cursor c=db.rawQuery("SELECT speaker,ko,ja FROM seg WHERE media=? AND track=? AND t0<? AND state=2 ORDER BY t0 DESC LIMIT ?",args(start,n))){
            if(c.moveToLast())do{a.put(new org.json.JSONObject().put("s",c.getString(0)).put("ko",c.getString(1)).put("ja",c.getString(2)));}while(c.moveToPrevious());
        }
        return a;
    }
    void exportSrt(File file)throws IOException{
        ArrayList<Cue> list=range(0,Long.MAX_VALUE);
        if(list.isEmpty())throw new IOException();save(file,list);
    }
}
