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
        if(live&&custom(p))return false;
        if(live&&p.getBoolean("protect199",false)&&("auto".equals(p.getString("liveMode198",""))||"voice".equals(p.getString("liveMode198",""))))return false;
        return p.getBoolean(live?"dualText198":"dualJob198",p.getBoolean(live?"dualLive196":"dualBatch196",false))&&has(p,1)&&has(p,3);
    }
    /** Another AI may help Gemini only with its own key and its own consent. */
    static boolean assists(SharedPreferences p,int n){return has(p,n)&&p.getBoolean("assist200."+n,false);}
    /** Groq first: Gemini covers its small free quota, only after the card's own consent. */
    static boolean backed(SharedPreferences p){return has(p,3)&&p.getBoolean("back201",false);}
    /** The user's own order. Services without a key are skipped, so a deleted key never blocks the rest. */
    static boolean custom(SharedPreferences p){return "custom".equals(p.getString("liveMode198",""));}
    static java.util.List<Integer> chosen(SharedPreferences p){return ChainRouter.parse(p.getString("chain202",""));}
    static java.util.List<Integer> online(SharedPreferences p){
        java.util.List<Integer> out=chosen(p);out.removeIf(n->n==ChainRouter.DEVICE||!has(p,n)||!p.getBoolean("ok202."+n,false));return out;
    }
    /** What the current mode really does, first to last, whichever mode it is. */
    static java.util.List<Integer> current(SharedPreferences p){
        if(custom(p))return chosen(p);
        java.util.List<Integer> out=new java.util.ArrayList<>();
        if(enabled(p,true)){
            int first=primary(p,true);out.add(first);
            if(first==3)for(int n:OnlineTranslator.ASSIST)if(assists(p,n))out.add(n);
            if(first==5&&backed(p))out.add(3);
            if(dual(p,true))out.add(first==3?1:3);
        }
        out.removeIf(n->n==0);out.add(ChainRouter.DEVICE);return out;
    }
    static int order(SharedPreferences p){return p.getInt("order198",p.getInt("dualLiveOrder197",0))==1?1:0;}
    static void upgrade(SharedPreferences p){
        if(p.contains("liveMode198"))return;
        boolean active=enabled(p,true),both=p.getBoolean("dualLive196",false);
        int provider=p.getInt("provider19",0);
        String mode=!active?"offline":p.getBoolean("liveGenAi194",false)?"voice":both?order(p)==1?"auto":"fast":provider==3?"auto":provider==1?"fast":"other";
        p.edit().putString("liveMode198",mode).putInt("liveService198",provider).putInt("batchService198",provider)
            .putBoolean("dualText198",active&&both).putBoolean("textLive198",active)
            .putBoolean("voice198",mode.equals("voice")).putBoolean("dualJob198",p.getBoolean("dualBatch196",false))
            .putBoolean("job198",enabled(p,false)).putInt("order198",order(p)).apply();
    }
    static int primary(SharedPreferences p,boolean live){
        if(live&&p.getBoolean("protect199",false)&&("auto".equals(p.getString("liveMode198",""))||"voice".equals(p.getString("liveMode198",""))))return 3;
        if(live&&custom(p)){java.util.List<Integer> l=online(p);return l.isEmpty()?3:l.get(0);}
        if(dual(p,live))return live&&order(p)==0?1:3;
        return p.getInt(live?"liveService198":"batchService198",p.getInt("provider19",0));
    }
    static void removeKey(SharedPreferences p,int n){
        SharedPreferences.Editor e=p.edit().remove("onlineSecret"+n).remove("onlineIV"+n).remove("project19."+n);
        // In the user's own order the next service simply moves up.
        if(primary(p,true)==n&&!custom(p))e.putString("liveMode198","offline").putBoolean("textLive198",false).putBoolean("voice198",false);
        if(primary(p,false)==n)e.putBoolean("job198",false);
        if(n==3||n==1)e.putBoolean("dualText198",false).putBoolean("dualJob198",false);
        e.remove("assist200."+n).remove("ok202."+n);if(n==3)e.remove("back201");if(OnlineTranslator.chat(n))e.remove("chatBlocked."+n);
        if(n==1){e.remove("deeplHost");for(String key:p.getAll().keySet())if(key.startsWith("deepUsage"))e.remove(key);}
        e.apply();drop(alias(n));
    }
    static String revision(SharedPreferences p){
        StringBuilder extra=new StringBuilder();
        for(int n:OnlineTranslator.ASSIST)extra.append(assists(p,n)).append(p.getString("onlineIV"+n,"")).append(p.getString("project19."+n,""));
        if(custom(p))extra.append(p.getString("chain202","")).append(online(p)).append(p.getInt("deepShare202",10));
        return extra+""+backed(p)+p.getBoolean("protect199",false)+p.getString("onlineIV1","")+p.getString("onlineIV3","")+p.getString("onlineIV"+primary(p,true),"")+primary(p,true)+model(p,true)+dual(p,true)+order(p)+p.getString("liveMode198","")+p.getInt("ahead198",90);
    }
    static void drop(String alias){
        try{KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);s.deleteEntry(alias);}catch(Exception ignored){}
    }
    static synchronized void clear(SharedPreferences p){
        SharedPreferences.Editor e=p.edit();
        for(String k:p.getAll().keySet())if(k.startsWith("onlineSecret")||k.startsWith("onlineIV")||k.startsWith("project19")||k.startsWith("gemModel")||k.startsWith("deepUsage")||k.startsWith("assist200.")||k.startsWith("chatBlocked.")||k.equals("back201")||k.startsWith("ok202."))e.remove(k);
        e.putBoolean("dualText198",false).putBoolean("dualJob198",false).putBoolean("voice198",false)
            .putBoolean("textLive198",false).putBoolean("job198",false).putString("liveMode198","offline").remove("batchMode198");
        e.remove("deeplHost").remove("gemLiveModel").remove("gemBatchModel").remove("dualLive196").remove("dualBatch196")
            .remove("geminiBlockedUntil").remove("liveGenAi194").remove("batch192").remove("liveOnline192")
            .putBoolean("online19",false).remove("provider19").apply();
        openError="";drop(ALIAS);for(int n=0;n<OnlineTranslator.NAMES.length;n++)drop(alias(n));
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
        if(OnlineTranslator.chat(n))e.remove("chatBlocked."+n);
        if(n==1)e.remove("deeplHost").remove("deepAlert198");
        if(n==1)for(String k:p.getAll().keySet())if(k.startsWith("deepUsage"))e.remove(k);
        if(!p.contains("liveMode198"))e.putInt("provider19",n).putBoolean("batch192",!live||enabled(p,false)).putBoolean("liveOnline192",live||enabled(p,true));
        e.putBoolean("online19",true).apply();
        openError="";
    }
    static synchronized void changeModel(SharedPreferences p,String id,boolean live){
        if(!id.isEmpty())OnlineTranslator.endpoint(id);
        p.edit().putString(modelKey(live),id).remove(scope("gemModel",live)).remove(scope("gemModelCode",live)).apply();
    }
    static boolean enabled(SharedPreferences p,boolean live){
        if(live&&custom(p))return p.getBoolean("online19",false)&&p.getBoolean("textLive198",true)&&!online(p).isEmpty();
        return p.getBoolean("online19",false)&&p.getBoolean(live?"textLive198":"job198",p.getBoolean(live?"liveOnline192":"batch192",!live));
    }
    static OnlineTranslator audioBackup(SharedPreferences p,CaptionTranslator.Cancel cancel,Map<String,String> terms){
        if(!dual(p,true)||!enabled(p,true))return null;
        return open(p,()->cancel.stopped()||!enabled(p,true)||!dual(p,true)||!p.getBoolean("voice198",p.getBoolean("liveGenAi194",false)),terms,true,1);
    }
    static synchronized OnlineTranslator route(SharedPreferences p,boolean live,CaptionTranslator.Cancel cancel,Map<String,String> dict){
        int first=primary(p,live);
        if(live&&custom(p))return ordered(p,cancel,dict);
        boolean joint=dual(p,live);
        CaptionTranslator.Cancel stop=()->cancel.stopped()||!enabled(p,live)||joint!=dual(p,live)||first!=primary(p,live);
        OnlineTranslator tr=open(p,stop,dict,live,first);
        if(joint&&(tr!=null||first==1)){
            OnlineTranslator second=open(p,stop,dict,live,first==3?1:3);
            if(tr==null)return second;
            tr.peer=second;
        }
        if(tr!=null&&first==3){
            java.util.ArrayList<OnlineTranslator> extra=new java.util.ArrayList<>();
            for(int n:OnlineTranslator.ASSIST)if(assists(p,n)){
                OnlineTranslator h=open(p,()->stop.stopped()||!assists(p,n),dict,live,n);if(h!=null)extra.add(h);
            }
            tr.helpers=extra;
        }else if(tr!=null&&live&&first==5&&backed(p)){
            OnlineTranslator h=open(p,()->stop.stopped()||!backed(p),dict,true,3);
            if(h!=null)tr.helpers=java.util.Collections.singletonList(h);
        }
        return tr;
    }
    private static OnlineTranslator ordered(SharedPreferences p,CaptionTranslator.Cancel cancel,Map<String,String> dict){
        java.util.List<Integer> order=online(p),whole=chosen(p);String plan=p.getString("chain202","");
        CaptionTranslator.Cancel stop=()->cancel.stopped()||!enabled(p,true)||!plan.equals(p.getString("chain202",""));
        java.util.ArrayList<OnlineTranslator> chain=new java.util.ArrayList<>();
        int device=whole.contains(ChainRouter.DEVICE)?0:-1;
        for(int n:order){
            OnlineTranslator t=open(p,()->stop.stopped()||!online(p).contains(n),dict,true,n);if(t==null)continue;
            chain.add(t);if(device>=0&&whole.indexOf(n)<whole.indexOf(ChainRouter.DEVICE))device=chain.size();
        }
        if(chain.isEmpty())return null;
        OnlineTranslator main=chain.get(0);main.chain=chain;main.deviceAt=device;main.deepShare=p.getInt("deepShare202",10);
        // Closing and cost records already walk the helpers.
        main.helpers=new java.util.ArrayList<>(chain.subList(1,chain.size()));
        return main;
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
