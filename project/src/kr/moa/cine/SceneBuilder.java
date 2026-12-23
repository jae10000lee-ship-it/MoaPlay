package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;
final class SceneBuilder {
    final ArrayList<Cue> pending=new ArrayList<>();
    boolean first=true;
    long edge;
    SceneBuilder(long from){edge=from;}
    static final class Scene {
        long a,b;ArrayList<Cue> lines,after;
        Scene(long start,long end,List<Cue> src,List<Cue> future){
            a=start;b=end;lines=new ArrayList<>(src);after=new ArrayList<>(future.subList(0,Math.min(3,future.size())));
        }
    }
    List<Scene> feed(List<Cue> incoming,long until,boolean end,boolean shortClip){return feed(incoming,until,end,shortClip,()->false);}
    // With slack the playhead is far behind, so short pauses join one request instead of spending the daily quota.
    List<Scene> feed(List<Cue> incoming,long until,boolean end,boolean shortClip,java.util.function.BooleanSupplier roomy){
        for(Cue c:incoming){
            String text=c.text;
            int n=(text.length()+599)/600;
            for(int j=0;j<n;j++)pending.add(n==1?c:new Cue(c.a+(c.b-c.a)*j/n,c.a+(c.b-c.a)*(j+1)/n,text.substring(j*text.length()/n,(j+1)*text.length()/n)));
        }
        ArrayList<Scene> ready=new ArrayList<>();
        while(edge<until){
            boolean slack=roomy.getAsBoolean();
            long limit=first&&!shortClip&&!slack?8000:40000,pause=slack?10000:2000;
            int k=0,chars=0;long stop=0,last=edge;
            for(Cue c:pending){
                if(k==20||chars+c.text.length()>600||k>0&&(c.a-last>=pause||c.b-edge>limit)){stop=Math.max(last,Math.min(c.a,edge+limit));break;}
                k++;chars+=c.text.length();last=c.b;
                if(last-edge>=limit||(limit>8000&&last-edge>=30000)){stop=last;break;}
            }
            if(stop==0&&(end||until-edge>=limit||k>0&&until-last>=pause))stop=until;
            if(stop<=edge)break;
            ready.add(new Scene(edge,stop,pending.subList(0,k),pending.subList(k,pending.size())));
            pending.subList(0,k).clear();edge=stop;if(k>0)first=false;
        }
        return ready;
    }
}
