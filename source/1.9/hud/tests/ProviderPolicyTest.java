import vesper.engine.ProviderPolicy;
import vesper.render.ParticleWindow;
import java.util.HashSet;
import java.util.Set;

/** Provider guards (Fabric ids only, no loader) and the adaptive particle window. No game needed. */
class ProviderPolicyTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    public static void main(String[] args){
        policy();
        window();
        System.out.println("ProviderPolicyTest passed.");
    }

    static void policy(){
        check(!ProviderPolicy.canTestParticles(id->false),"standalone: no wrap, vanilla particle path");
        check("requires Sodium".equals(ProviderPolicy.particleBlocker(id->false)),"standalone reason");
        check(ProviderPolicy.canTestParticles("sodium"::equals),"Sodium only");
        // The real Sodium-only bench lineup (lineups/sodium-only.json) plus the core group's other mods stays eligible.
        check(ProviderPolicy.canTestParticles(Set.of("sodium","fabric-api","lithium","ferritecore","immediatelyfast",
            "entityculling","moreculling","sodiumrelief","dynamic_fps")::contains),"core lineup is not a conflict");
        for(String other:new String[]{"iris","nvidium","vulkanmod","particle_core"}){
            check(!ProviderPolicy.canTestParticles(Set.of("sodium",other)::contains),"conflict "+other);
            check(("conflicts with "+other).equals(ProviderPolicy.particleBlocker(Set.of("sodium",other)::contains)),"reason "+other);
        }
        check(!ProviderPolicy.canTestParticles("vulkanmod"::equals),"VulkanMod alone");
        check(ProviderPolicy.multipleLods(Set.of("voxy","distanthorizons")::contains),"two LOD providers");
        check(!ProviderPolicy.multipleLods("voxy"::equals)&&!ProviderPolicy.multipleLods("distanthorizons"::equals),"one LOD provider");
        // Ids are unique, lower-case Fabric ids; no NeoForge-only or guessed ids.
        check(new HashSet<>(ProviderPolicy.IDS).size()==ProviderPolicy.IDS.size(),"unique ids");
        for(String id:ProviderPolicy.IDS)check(id.matches("[a-z][a-z0-9_-]*"),"fabric id "+id);
        for(String bad:new String[]{"embeddium","noisium","enhancedblockentities","ferrite-core","dynamic-fps","sodium-relief","c2me-fabric"})
            check(!ProviderPolicy.IDS.contains(bad),"not a verified Fabric id here: "+bad);
        String before=ProviderPolicy.particleSelection();
        ProviderPolicy.recordParticleSelection(null);
        check(ProviderPolicy.particleSelection().equals(before),"null selection ignored");
        ProviderPolicy.recordParticleSelection("applied");
        check(ProviderPolicy.particleSelection().equals("applied"),"selection recorded");
    }

    static void window(){
        int sample=ParticleWindow.SAMPLE,probe=ParticleWindow.PROBE;
        long max=ParticleWindow.MAX_PAUSE;
        var w=new ParticleWindow();
        long frame=0;
        // Zero benefit: each full sample of visible answers pauses for 1, 2, 4 ... frames, capped at MAX_PAUSE.
        for(int j=0;j<10;j++){
            long pause=Math.min(max,1L<<j);
            for(int i=0;i<sample;i++){check(w.query(frame),"querying "+j);w.record(frame,true);}
            check(w.paused(frame)&&!w.query(frame),"paused for the rest of the frame "+j);
            check(w.paused(frame+pause-1)&&!w.paused(frame+pause),"pause of "+pause+" frames");
            check(w.windows()==j+1,"window count");
            frame+=pause;
        }
        check(w.bypassed()==10&&w.probes()==0,"one bypass per round, no probe yet");
        bounded();
        probesEndPause();
        resetForgetsHistory();
        check(probe>1&&max>=1&&sample>1,"constants");
    }

    /** The pause never exceeds MAX_PAUSE frames, however long there is no benefit. */
    static void bounded(){
        var w=new ParticleWindow();
        long frame=0,longest=0;
        for(int round=0;round<40;round++){
            for(int i=0;i<ParticleWindow.SAMPLE;i++){check(w.query(frame),"full sampling");w.record(frame,true);}
            long start=frame;
            while(w.paused(frame))frame++;
            longest=Math.max(longest,frame-start);
        }
        check(longest==ParticleWindow.MAX_PAUSE,"bounded cooldown, reached "+longest);
        check(w.pause()==ParticleWindow.MAX_PAUSE,"ladder capped");
        check(w.windows()==40,"40 windows");
    }

    /** While paused, one particle in PROBE is still queried; a hidden one ends the pause at once. */
    static void probesEndPause(){
        var w=new ParticleWindow();
        long frame=0;
        while(w.pause()<ParticleWindow.MAX_PAUSE){ // climb the ladder; ends inside a fresh pause
            while(w.paused(frame))frame++;
            for(int i=0;i<ParticleWindow.SAMPLE;i++){check(w.query(frame),"full sampling");w.record(frame,true);}
        }
        check(w.paused(frame),"paused");
        long bypassedBefore=w.bypassed(),probesBefore=w.probes();
        int allowed=0;
        for(int i=0;i<ParticleWindow.PROBE*4;i++)if(w.query(frame)){allowed++;w.record(frame,true);}
        check(allowed==4,"one probe in PROBE: "+allowed);
        check(w.probes()-probesBefore==4&&w.bypassed()-bypassedBefore==ParticleWindow.PROBE*4-4,"probe and bypass counts");
        check(w.paused(frame),"visible probes keep the pause");
        // A probe finds a hidden particle: query everything again, ladder back to 1.
        for(int i=0;i<ParticleWindow.PROBE;i++)if(w.query(frame)){w.record(frame,false);break;}
        check(!w.paused(frame)&&w.query(frame)&&w.pause()==1,"benefit ends the pause");
    }

    /** A new renderer (world change) forgets the history but keeps the run's counters; nothing else is held. */
    static void resetForgetsHistory(){
        var w=new ParticleWindow();
        for(int i=0;i<ParticleWindow.SAMPLE;i++){w.query(5);w.record(5,true);}
        check(w.paused(5)&&!w.query(5),"paused before reset");
        long bypassed=w.bypassed(),windows=w.windows();
        w.reset();
        check(!w.paused(5)&&w.query(5)&&w.pause()==1,"reset resumes querying");
        check(w.bypassed()==bypassed&&w.windows()==windows&&w.resets()==1,"counters kept");
        // A cull in a full sample restarts the sample count: SAMPLE-1 visible, one hidden, SAMPLE-1 visible: no pause.
        var v=new ParticleWindow();
        for(int i=0;i<ParticleWindow.SAMPLE-1;i++){v.query(0);v.record(0,true);}
        v.query(0);v.record(0,false);
        for(int i=0;i<ParticleWindow.SAMPLE-1;i++){v.query(0);v.record(0,true);}
        check(!v.paused(0)&&v.windows()==0,"benefit restarts the sample");
    }
}
