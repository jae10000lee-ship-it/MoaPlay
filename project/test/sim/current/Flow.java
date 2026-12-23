package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;
/** Same calls as Live.java and Main.java around the real Scenes, router and SyncGate. */
class Flow {
    final LiveSim sim;final LiveSim.Session job;Scenes scenes;long covered;
    Flow(LiveSim s,LiveSim.Session j){sim=s;job=j;}
    static SyncGate gate=new SyncGate();
    static void begin(){gate=new SyncGate();gate.begin(Tick.ms());}
    static void assist(LiveSim s){
        if(s.gem.peer!=null)s.gem.peer.once=true;
        if(s.assist>0)s.gem.helpers=new ArrayList<>(Collections.singletonList(s.api(s.assist)));
    }
    void cached(long resume){publish(resume);covered=resume;sim.heard=resume;}
    void open(long resume){
        sim.tr.partial=(out,edge)->{sim.show(out);if(sim.session==job)publish(edge);};
        scenes=Scenes.open(sim.cache,sim.tr,resume);scenes.retired=()->job.retired;
        scenes.clock=new DeadlineRouter.Clock(){
            public long at(){return (long)sim.position;}
            public double speed(){return sim.rate;}
            public boolean waiting(){return sim.waiting;}
        };
    }
    void preview(ArrayList<Cue> raw,long t){if(sim.session==job)sim.heard=Math.max(sim.heard,t);}
    void progress(ArrayList<Cue> rows,long t){
        if(job.retired||t<=job.resume)return;
        rows.removeIf(c->sim.cache.coverage(c.a,c.b).isEmpty());
        long ready=scenes.feed(rows,sim.lang,t,sim.length,t>=sim.length-25,0);
        sim.cache.cover(covered,ready,sim.length);covered=ready;
        sim.show(rows);if(sim.session==job)publish(ready);
    }
    void publish(long t){if(t!=Long.MIN_VALUE)sim.until=Math.max(sim.until,t);}
    synchronized void tick(boolean sync){
        long p=(long)sim.position,now=Tick.ms();
        if(sim.waiting){if(gate.release(false,p,sim.until,sim.length,sim.rate,now))sim.resume();}
        else if(gate.hold(sync,false,false,sim.playing,p,sim.until,sim.length,now))sim.pause();
    }
    void seek(long t){
        gate.reset();
        if(t<job.from||t>sim.heard)sim.launch(t);
    }
}
