"""Host fixture for the Android settings adapter. Production routing, save and AES-GCM stay intact."""
from pathlib import Path
import subprocess,sys
target=Path("build/onnx-qa")
s=Path("project/src/kr/moa/cine/OnlineKey.java").read_text()
s="\n".join(l for l in s.splitlines() if not l.startswith("import android."))
s=s[:s.index('    static Key key(')]+"""
    static final Map<String,Key> keys=new java.util.HashMap<>();
    static Key key(String id)throws Exception{
        if(!keys.containsKey(id))keys.put(id,KeyGenerator.getInstance("AES").generateKey());
        return keys.get(id);
    }
"""+s[s.index('    static String scope('):]
s=s[:s.index('    static void drop(')]+"static void drop(String alias){keys.remove(alias);}\n"+s[s.index('    static synchronized void clear('):]
s=s.replace("Base64.","MockBase64.")
s+="""
class MockBase64 {
    static String encodeToString(byte[] b,int flags){return java.util.Base64.getEncoder().encodeToString(b);}
    static byte[] decode(String b,int flags){return java.util.Base64.getDecoder().decode(b);}
}
class SharedPreferences {
    final Map<String,Object> m=new java.util.HashMap<>();
    boolean contains(String k){return m.containsKey(k);}
    String getString(String k,String d){return (String)m.getOrDefault(k,d);}
    boolean getBoolean(String k,boolean d){return (Boolean)m.getOrDefault(k,d);}
    int getInt(String k,int d){return (Integer)m.getOrDefault(k,d);}
    Map<String,Object> getAll(){return new java.util.HashMap<>(m);}
    Editor edit(){return new Editor();}
    class Editor {
        Editor putString(String k,String v){m.put(k,v);return this;}
        Editor putInt(String k,int v){m.put(k,v);return this;}
        Editor putBoolean(String k,boolean v){m.put(k,v);return this;}
        Editor remove(String k){m.remove(k);return this;}
        void apply(){}
        boolean commit(){return true;}
    }
}
"""
(target/'OnlineKey.java').write_text(s)
