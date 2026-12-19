package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;

final class CaptionTranslator implements AutoCloseable {
    interface Status {void set(String s);}
    interface Cancel {boolean stopped();}
    final String target;
    final Status status;
    final Cancel cancel;
    final TextTranslator primary,backup;
    int originals,directCount,backupCount,phraseCount;
    boolean assist=true;
    Map<String,String> personal=Collections.emptyMap();
    interface Partial {void publish(ArrayList<Cue> out,long until);}
    Partial partial;
    long setupMs;
    String engine="";
    CaptionTranslator(String target,Status status,Cancel cancel){
        this(target,status,cancel,null,new MlKitTranslator(target,status,cancel,false));
    }
    CaptionTranslator(String target,Status status,Cancel cancel,TextTranslator primary,TextTranslator backup){
        this.target=target;this.status=status;this.cancel=cancel;this.primary=primary;this.backup=backup;
    }
    private String attempt(TextTranslator tr,Sentences.Group g){
        if(cancel.stopped()||tr==null)return null;
        try{
            String v=tr.translate(g.lang,g.text);
            if(v!=null&&!v.trim().isEmpty())return v.trim().replaceAll("\\s+"," ");
        }catch(Exception|LinkageError|OutOfMemoryError ignored){}
        return null;
    }
    final Sentences sentences=new Sentences();
    long latest;
    String usage(){
        String model=directCount>0&&backupCount>0?"혼합 ONNX + ML Kit":directCount>0?"ONNX":backupCount>0?"ML Kit":"";
        if(phraseCount>0)return model.isEmpty()?"회화 사전":model+" + 사전";
        return model.isEmpty()?engine:model;
    }
    void apply(ArrayList<Cue> rows,String lang){
        window(rows,lang,Long.MAX_VALUE,true);
    }
    // The published clock must stop at the first untranslated fragment, including checkpoints.
    long window(ArrayList<Cue> rows,String lang,long edge,boolean last){
        latest=edge;
        ArrayList<Sentences.Group> groups=sentences.collect(rows,lang,edge,last);
        rows.clear();
        for(Sentences.Group g:groups){
            if(cancel.stopped())break;
            if(target==null||target.equals("auto")||target.equals(g.lang)){
                rows.add(new Cue(g.a,g.b,g.text));continue;
            }
            boolean pair="ja".equals(g.lang)&&"ko".equals(target);
            String text=pair?JaKoPhrases.lookup(g.text,personal,assist):null;
            if(text!=null){phraseCount++;engine="회화 사전";}
            else{
                text=pair?attempt(primary,g):null;
                if(text!=null){directCount++;engine="일한 ONNX";}
                else if(!cancel.stopped()){
                    text=attempt(backup,g);
                    if(text!=null){backupCount++;engine="ML Kit";}
                    else engine="원문 유지";
                }
                if(pair&&assist)text=JaKoPhrases.polish(g.text,text);
            }
            setupMs=backup.setupMillis()+(primary==null?0:primary.setupMillis());
            if(cancel.stopped())break;
            if(text==null)originals+=g.parts.size();
            int before=rows.size();
            g.emit(rows,text);
            if(pair&&text!=null&&rows.size()>before){
                Cue c=rows.get(before);
                rows.set(before,new Cue(c.a,c.b,c.text,g.text));
            }
            if(partial!=null&&g!=groups.get(groups.size()-1)&&!rows.isEmpty()){
                Speech.paginate(rows);
                partial.publish(new ArrayList<>(rows),g.b);
                rows.clear();
            }
        }
        Speech.paginate(rows);
        return sentences.pending==null?edge:sentences.pending.a;
    }
    public void close(){
        try{if(primary!=null)primary.close();}finally{backup.close();}
    }
}
