package kr.moa.cine;
import android.content.SharedPreferences;
import android.security.keystore.*;
import android.util.Base64;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.Map;
import static java.nio.charset.StandardCharsets.UTF_8;
final class OnlineKey {
    static volatile String openError="";
    static final String ALIAS="moa.online19";
    static Key key()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return store.getKey(ALIAS,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return gen.generateKey();
    }
    static synchronized void clear(SharedPreferences p){
        p.edit().remove("gemModel").remove("gemModelAt").remove("geminiBlockedUntil").remove("liveGenAi194").remove("batch192").remove("liveOnline192").putBoolean("online19",false).remove("onlineSecret").remove("onlineIV").remove("project19").remove("provider19").apply();
        openError="";
        try{KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);store.deleteEntry(ALIAS);}catch(Exception ignored){}
    }
    static synchronized void save(SharedPreferences p,int provider,String secret,String project,boolean live)throws Exception{
        write(p,provider,secret,project,live,false);
    }
    static synchronized void changeModel(SharedPreferences p,String id)throws Exception{
        if(!id.isEmpty())OnlineTranslator.endpoint(id);
        try(OnlineTranslator tr=open(p,()->false,java.util.Collections.emptyMap())){
            if(tr==null||tr.provider!=3)throw new IllegalStateException();
            write(p,3,tr.key,id,false,true);
        }
    }
    private static void write(SharedPreferences p,int provider,String secret,String project,boolean live,boolean modelOnly)throws Exception{
        if(secret.isEmpty()||provider==0&&!project.isEmpty()&&!project.matches("[a-zA-Z0-9-]+"))throw new IllegalArgumentException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
        c.updateAAD((provider+"/"+project).getBytes(UTF_8));
        openError="";
        boolean batchEnabled=enabled(p,false);
        boolean liveEnabled=enabled(p,true);
        if(!modelOnly){if(live)liveEnabled=true;else batchEnabled=true;}
        SharedPreferences.Editor change=p.edit().remove("gemModel").remove("gemModelAt");
        if(!modelOnly)change.remove("geminiBlockedUntil");
        change.putBoolean("liveGenAi194",modelOnly&&p.getBoolean("liveGenAi194",false)).putString("onlineIV",Base64.encodeToString(c.getIV(),2)).putString("onlineSecret",Base64.encodeToString(c.doFinal(secret.getBytes(UTF_8)),2))
            .putInt("provider19",provider).putString("project19",project).putBoolean("online19",true).putBoolean("batch192",batchEnabled).putBoolean("liveOnline192",liveEnabled).apply();
    }
    static boolean enabled(SharedPreferences p,boolean live){
        return p.getBoolean("online19",false)&&p.getBoolean(live?"liveOnline192":"batch192",!live);
    }
    static synchronized OnlineTranslator open(SharedPreferences p,CaptionTranslator.Cancel cancel,Map<String,String> dict){
        if(!p.getBoolean("online19",false))return null;
        String stage="keystore";
        try{
            int provider=p.getInt("provider19",0);String id=p.getString("project19","");
            String cipher=p.getString("onlineSecret","");
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");Key k=key();stage="decrypt";c.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,Base64.decode(p.getString("onlineIV",""),2)));
            c.updateAAD((provider+"/"+id).getBytes(UTF_8));
            OnlineTranslator tr=new OnlineTranslator(provider,new String(c.doFinal(Base64.decode(cipher,2)),UTF_8),id,p.getInt("talk18",0),dict,
                ()->cancel.stopped()||!p.getBoolean("online19",false)||!cipher.equals(p.getString("onlineSecret","")));
            tr.store=new OnlineTranslator.Store(){
                public String get(String name){return p.getString(name,"");}
                public void put(String name,String value){
                    synchronized(OnlineKey.class){
                        if(cipher.equals(p.getString("onlineSecret","")))p.edit().putString(name,value).apply();
                    }
                }
            };
            openError="";return tr;
        }catch(Exception e){openError=stage;return null;}
    }
}
