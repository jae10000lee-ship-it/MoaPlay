package kr.moa.cine;
import org.json.*;
import java.util.*;
final class StoryState {
    final JSONObject data;
    StoryState(String raw){data=CostMeter.read(raw);}
    static JSONObject schema(boolean audio)throws JSONException{
        return new JSONObject("{type:OBJECT,required:[lines],properties:{lines:{type:ARRAY,items:{type:OBJECT,required:[id,ko"+(audio?",ja":"")+"],properties:{id:{type:INTEGER},ko:{type:STRING}"+(audio?",ja:{type:STRING}":"")+"}}},story:{type:OBJECT,properties:{names:{type:ARRAY,items:{type:OBJECT,properties:{ja:{type:STRING},ko:{type:STRING}}}},register:{type:ARRAY,items:{type:OBJECT,properties:{from:{type:STRING},to:{type:STRING},style:{type:STRING}}}}}}}}");
    }
    synchronized void merge(JSONObject update)throws JSONException{
        if(update==null)return;
        for(String field:new String[]{"names","register"}){
            JSONArray arr=update.optJSONArray(field);if(arr==null)continue;
            JSONObject index=data.optJSONObject(field);if(index==null)data.put(field,index=new JSONObject());
            Set<String> seen=new HashSet<>();
            for(int i=0;i<arr.length()&&i<60;i++){
                JSONObject item=arr.optJSONObject(i);if(item==null)continue;
                boolean name=field.equals("names");
                String a=item.optString(name?"ja":"from"),b=item.optString(name?"ko":"to"),c=name?"":item.optString("style");
                if(a.isEmpty()||b.isEmpty()||(!name&&c.isEmpty())||(a+b+c).length()>60||(a+b+c).matches("(?s).*[\\p{Cntrl}].*"))continue;
                String k=a+(name?"":"/"+b);
                if(!seen.add(k)||!index.has(k)&&index.length()>=100)continue;
                JSONObject old=index.optJSONObject(k);
                String value=name?b:c;
                if(old!=null&&!value.equals(old.optString("v"))&&old.optInt("n")>=2)continue;
                JSONObject row=new JSONObject();
                if(name)row.put("ja",a).put("ko",b);
                else row.put("from",a).put("to",b).put("style",c);
                index.put(k,new JSONObject().put("row",row).put("v",value).put("n",old!=null&&value.equals(old.optString("v"))?old.optInt("n")+1:1));
            }
        }
    }
    synchronized JSONObject confirmed(Map<String,String> terms)throws JSONException{
        JSONObject out=new JSONObject();
        for(String field:new String[]{"names","register"}){
            JSONObject index=data.optJSONObject(field);if(index==null)continue;
            JSONArray arr=new JSONArray();List<String> keys=new ArrayList<>();index.keys().forEachRemaining(keys::add);
            keys.sort((a,b)->Integer.compare(index.optJSONObject(b).optInt("n"),index.optJSONObject(a).optInt("n")));
            for(String k:keys){
                JSONObject e=index.getJSONObject(k);
                if(e.optInt("n")<2||field.equals("names")&&terms.containsKey(JaKoPhrases.key(k)))continue;
                arr.put(e.getJSONObject("row"));if(arr.length()>=(field.equals("names")?30:10))break;
            }
            out.put(field,arr);
        }
        return out;
    }
    String prompt(){
        try{
            JSONArray names=confirmed(Collections.emptyMap()).optJSONArray("names");
            StringBuilder b=new StringBuilder();
            for(int i=0;names!=null&&i<Math.min(5,names.length());i++){
                String name=names.getJSONObject(i).getString("ja");
                if(name.matches("[ぁ-ヿ一-龯々]{1,16}"))b.append(name).append("、");
            }
            return b.toString();
        }catch(Exception ignored){return "";}
    }
}
