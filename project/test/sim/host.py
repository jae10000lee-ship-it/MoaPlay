"""Host doubles for the simulator. The SQL, routing and scene code under test stay untouched.
usage: host.py <src dir> <out dir> [baseline]"""
from pathlib import Path
import re,sys
src,out=Path(sys.argv[1]),Path(sys.argv[2]);base=len(sys.argv)>3
out.mkdir(parents=True,exist_ok=True)
s=(src/"SegmentCache.java").read_text()
schema=re.findall(r'^\s*d\.execSQL\("CREATE.*$',s,re.M)
s=re.sub(r'^import android\..*\n','',s,flags=re.M)
a,b=s.index("    static synchronized SegmentCache get("),s.index("    SegmentCache(String m,int t)")
keep="" if base else s[s.index("    static void schema("):s.index("    // end schema")]
s=s[:a]+keep+s[b:]
if base:s=s.replace("    SegmentCache(String m,int t)","    static void schema(SQLiteDatabase d){"+"".join(schema)+"}\n    SegmentCache(String m,int t)")
(out/"SegmentCache.java").write_text(s)
(out/"SQLiteDatabase.java").write_text('''package kr.moa.cine;
import java.sql.*;
class SQLiteDatabase {
    final Connection c;
    SQLiteDatabase()throws Exception{c=DriverManager.getConnection("jdbc:sqlite::memory:");}
    synchronized void execSQL(String s){execSQL(s,new Object[0]);}
    synchronized void execSQL(String s,Object[] a){
        try(PreparedStatement p=c.prepareStatement(s)){for(int i=0;i<a.length;i++)p.setObject(i+1,a[i]);p.execute();}
        catch(SQLException e){throw new IllegalStateException(e);}
    }
    synchronized Cursor rawQuery(String s,String[] a){
        try(PreparedStatement p=c.prepareStatement(s)){
            for(int i=0;i<a.length;i++)p.setString(i+1,a[i]);
            java.util.ArrayList<Object[]> rows=new java.util.ArrayList<>();
            try(ResultSet r=p.executeQuery()){int n=r.getMetaData().getColumnCount();
                while(r.next()){Object[] row=new Object[n];for(int i=0;i<n;i++)row[i]=r.getObject(i+1);rows.add(row);}}
            return new Cursor(rows);
        }catch(SQLException e){throw new IllegalStateException(e);}
    }
}
class Cursor implements AutoCloseable {
    final java.util.List<Object[]> rows;int at=-1;
    Cursor(java.util.List<Object[]> r){rows=r;}
    boolean go(int n){at=n;return n>=0&&n<rows.size();}
    boolean moveToFirst(){return go(0);} boolean moveToNext(){return go(at+1);}
    boolean moveToLast(){return go(rows.size()-1);} boolean moveToPrevious(){return go(at-1);}
    String getString(int i){Object v=rows.get(at)[i];return v==null?null:v.toString();}
    long getLong(int i){return ((Number)rows.get(at)[i]).longValue();}
    public void close(){}
}
''')
if base:
    # Same virtual time base for the waits that 1.9.9 hard-coded. No other line is changed.
    (out/"Tick.java").write_text((Path(__file__).parents[2]/"src/kr/moa/cine/Tick.java").read_text())
    for n in ("DeadlineRouter","OnlineTranslator"):
        t=(src/(n+".java")).read_text()
        t=t.replace("System.nanoTime()","Tick.nano()").replace("Thread.sleep(slice)","Tick.sleep(slice)")
        t=re.sub(r'task\.get\((\d+),TimeUnit\.MILLISECONDS\)',r'Tick.get(task,\1)',t)
        (out/(n+".java")).write_text(t)
