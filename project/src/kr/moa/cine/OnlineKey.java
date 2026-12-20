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
    static Key key(String alias)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(alias))return store.getKey(alias,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return gen.generateKey();
    }
    static String scope(String name,boolean live){return name.startsWith("gemModel")?name+(live?".live":".batch"):name;}
    static String alias(int n){return ALIAS+".p"+n;}
    static String modelKey(boolean live){return live?"gemLiveModel":"gemBatchModel";}
    static String model(SharedPreferences p,boolean live){return p.getString(modelKey(live),"");}
    static boolean has(SharedPreferences p,int n){return p.contains("onlineSecret"+n);}
    static boolean dual(SharedPreferences p,boolean live){
        return p.getBoolean(live?"dualLive196":"dualBatch196",false)&&has(p,1)&&has(p,3);
    }
    static int order(SharedPreferences p){return p.getInt("dualLiveOrder197",0)==1?1:0;}
    static int primary(SharedPreferences p,boolean live){return dual(p,live)?(live&&order(p)==0?1:3):p.getInt("provider19",0);}
    static String revision(SharedPreferences p){
        return p.getString("onlineIV1","")+p.getString("onlineIV3","")+p.getString("onlineIV"+primary(p,true),"")+primary(p,true)+model(p,true)+dual(p,true)+order(p);
    }
    static void drop(String alias){
        try{KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);s.deleteEntry(alias);}catch(Exception ignored){}
    }
    static synchronized void clear(SharedPreferences p){
        SharedPreferences.Editor e=p.edit();
        for(String k:p.getAll().keySet())if(k.startsWith("onlineSecret")||k.startsWith("onlineIV")||k.startsWith("project19")||k.startsWith("gemModel")||k.startsWith("deepUsage"))e.remove(k);
        e.remove("deeplHost").remove("gemLiveModel").remove("gemBatchModel").remove("dualLive196").remove("dualBatch196")
            .remove("geminiBlockedUntil").remove("liveGenAi194").remove("batch192").remove("liveOnline192")
            .putBoolean("online19",false).remove("provider19").apply();
        openError="";drop(ALIAS);for(int n=0;n<4;n++)drop(alias(n));
    }
    static String decrypt(SharedPreferences p,int n,boolean legacy)throws Exception{
        String suffix=legacy?"":Integer.toString(n);
        String id=p.getString(legacy?"project19":"project19."+n,"");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(legacy?ALIAS:alias(n)),new GCMParameterSpec(128,Base64.decode(p.getString("onlineIV"+suffix,""),2)));
        c.updateAAD((n+"/"+id).getBytes(UTF_8));
        return new String(c.doFinal(Base64.decode(p.getString("onlineSecret"+suffix,""),2)),UTF_8);
    }
    static SharedPreferences.Editor encrypt(SharedPreferences p,int n,String secret,String id)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(alias(n)));
        c.updateAAD((n+"/"+id).getBytes(UTF_8));
        return p.edit().putString("onlineIV"+n,Base64.encodeToString(c.getIV(),2))
            .putString("onlineSecret"+n,Base64.encodeToString(c.doFinal(secret.getBytes(UTF_8)),2)).putString("project19."+n,id);
    }
    static synchronized boolean migrate(SharedPreferences p){
        if(!p.contains("onlineSecret"))return true;
        int n=p.getInt("provider19",0);
        try{
            String id=p.getString("project19",""),secret=decrypt(p,n,true);
            SharedPreferences.Editor e=encrypt(p,n,secret,n==3?"":id);
            if(n==3)e.putString("gemBatchModel",id);
            if(!e.commit()||!secret.equals(decrypt(p,n,false)))throw new GeneralSecurityException();
            if(p.edit().remove("onlineSecret").remove("onlineIV").remove("project19").commit())drop(ALIAS);
            openError="";return true;
        }catch(Exception ex){openError="migration";return false;}
    }
    static synchronized void save(SharedPreferences p,int n,String secret,String id,boolean live)throws Exception{
        if(!migrate(p)||secret.isEmpty())throw new IllegalStateException();
        SharedPreferences.Editor e=encrypt(p,n,secret,n==3?"":id);
        if(n==3){
            e.putString(modelKey(live),id).remove("geminiBlockedUntil");
            for(boolean l:new boolean[]{true,false})e.remove(scope("gemModel",l)).remove(scope("gemModelCode",l));
        }
        if(n==1)e.remove("deeplHost");
        if(n==1)for(String k:p.getAll().keySet())if(k.startsWith("deepUsage"))e.remove(k);
        e.putInt("provider19",n).putBoolean("online19",true)
            .putBoolean("batch192",!live||enabled(p,false)).putBoolean("liveOnline192",live||enabled(p,true))
            .remove("dualLive196").remove("dualBatch196").remove("liveGenAi194").apply();
        openError="";
    }
    static synchronized void changeModel(SharedPreferences p,String id,boolean live){
        if(!id.isEmpty())OnlineTranslator.endpoint(id);
        p.edit().putString(modelKey(live),id).remove(scope("gemModel",live)).remove(scope("gemModelCode",live)).apply();
    }
    static boolean enabled(SharedPreferences p,boolean live){
        return p.getBoolean("online19",false)&&p.getBoolean(live?"liveOnline192":"batch192",!live);
    }
    static OnlineTranslator audioBackup(SharedPreferences p,CaptionTranslator.Cancel cancel,Map<String,String> terms){
        if(!dual(p,true)||!enabled(p,true))return null;
        return open(p,()->cancel.stopped()||!enabled(p,true)||!dual(p,true)||!p.getBoolean("liveGenAi194",false),terms,true,1);
    }
    static synchronized OnlineTranslator route(SharedPreferences p,boolean live,CaptionTranslator.Cancel cancel,Map<String,String> dict){
        int first=primary(p,live);
        boolean joint=dual(p,live);
        CaptionTranslator.Cancel stop=()->cancel.stopped()||!enabled(p,live)||joint!=dual(p,live)||first!=primary(p,live);
        OnlineTranslator tr=open(p,stop,dict,live,first);
        if(joint&&(tr!=null||first==1)){
            OnlineTranslator second=open(p,stop,dict,live,first==3?1:3);
            if(tr==null)return second;
            tr.peer=second;
        }
        return tr;
    }
    static synchronized OnlineTranslator open(SharedPreferences p,CaptionTranslator.Cancel cancel,Map<String,String> dict,boolean live,int provider){
        if(!migrate(p)||!has(p,provider))return null;
        try{
            String cipher=p.getString("onlineSecret"+provider,"");
            String secret=decrypt(p,provider,false);
            String id=provider==3?model(p,live):p.getString("project19."+provider,"");
            OnlineTranslator tr=new OnlineTranslator(provider,secret,id,p.getInt("talk18",0),dict,
                ()->cancel.stopped()||!p.getBoolean("online19",false)||!cipher.equals(p.getString("onlineSecret"+provider,"")));
            tr.batchMode=!live;
            tr.store=new OnlineTranslator.Store(){
                public String get(String name){return p.getString(scope(name,live),"");}
                public void put(String name,String value){
                    synchronized(OnlineKey.class){
                        if(cipher.equals(p.getString("onlineSecret"+provider,"")))p.edit().putString(scope(name,live),value).apply();
                    }
                }
            };
            openError="";return tr;
        }catch(Exception e){openError="decrypt";return null;}
    }
}
