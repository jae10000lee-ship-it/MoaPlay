package kr.moa.cine;
import java.util.*;
import static kr.moa.cine.Subs.*;
/** Glue copied from 1.9.9 Live.java 196-240 and Main.java 85-90, 1016-1027, 2081-2088. */
class Flow {
    final LiveSim sim;final LiveSim.Session job;Scenes scenes;long covered;
    Flow(LiveSim s,LiveSim.Session j){sim=s;job=j;}
    static void assist(LiveSim s){}
    static void begin(){}
    void cached(long resume){publish(resume);covered=resume;}
    void open(long resume){
        sim.tr.partial=(out,edge)->{sim.show(out);if(sim.session==job)publish(edge);};
        scenes=Scenes.open(sim.cache,sim.tr,resume);scenes.clock=()->(long)sim.position;scenes.retired=()->job.retired;
    }
    void preview(ArrayList<Cue> raw,long t){if(sim.session==job)publish(t);}
    void progress(ArrayList<Cue> rows,long t){
        if(job.retired||t<=job.resume)return;
        rows.removeIf(c->sim.cache.coverage(c.a,c.b).isEmpty());
        long ready=scenes.feed(rows,t,sim.length,t>=sim.length-25,0);
        sim.cache.cover(covered,ready,sim.length);covered=ready;
        sim.show(rows);if(sim.session==job)publish(ready);
    }
    void publish(long t){sim.until=Math.max(sim.until,t);if(sim.until>sim.position)sim.resume();}
    void tick(boolean sync){if(sync&&!sim.waiting&&sim.position>=sim.until&&sim.playing&&sim.position<sim.length-180)sim.pause();}
    void seek(long t){if(t<job.from||t>=sim.until){boolean p=sim.playing;sim.launch(t);if(p&&sim.sync)sim.pause();}else sim.resume();}
}
