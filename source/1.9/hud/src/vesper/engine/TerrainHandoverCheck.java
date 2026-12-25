package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Random;
import vesper.engine.bridge.TerrainHandover;
import vesper.engine.vulkan.FrameDemand;
import vesper.engine.vulkan.GlOutput;
import vesper.engine.vulkan.OutputMode;

/**
 * The game's own terrain draw is skipped only for a picture that is really in the frame, without a game or a GPU:
 * every order of offers and draws up to a length (rules), and whole frames through the real FrameDemand and VkTerrainOutput
 * with pictures that are late, incomplete, refused by OpenGL, failing, or cut off by a lost session (chain). In each frame,
 * each layer has to come from exactly one side. Called from VkTerrainOutputCheck.
 */
final class TerrainHandoverCheck{
    private TerrainHandoverCheck(){}
    private static final int S=TerrainHandover.SOLID, C=TerrainHandover.CUTOUT, OTHER=TerrainHandover.OTHER;
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("terrain handover: "+what);}

    static void run(){
        rules();
        reasons();
        chain();
        settings();
        hookTargets();
    }

    /** Event: an offer (layers 0) by a renderer whose picture works, is not there or throws; or that renderer's draw of layers. */
    private record Event(String by,int layers,int picture){}
    private static final Event[] EVENTS={
        new Event("vanilla",0,0),new Event("vanilla",0,1),new Event("vanilla",0,2),new Event("sodium",0,0),
        new Event("vanilla",S,0),new Event("vanilla",C,0),new Event("vanilla",S|C,0),new Event("vanilla",S|C|OTHER,0),
        new Event("vanilla",OTHER,0),new Event("sodium",S,0),new Event("sodium",C,0),new Event("vanilla",-1,0)};   // -1 = next frame

    /** One for all: making a stack trace in every one of millions of scripts takes longer than the rest of the check. */
    private static final IllegalStateException FAILS=new IllegalStateException("picture");

    private static void rules(){
        int length=6;
        long scripts=1, plainFrames=0, plainReplaced=0;
        for(int i=0;i<length;i++)scripts*=EVENTS.length;
        TerrainHandover h=new TerrainHandover();
        int[] drawn=new int[1];
        for(long script=0;script<scripts;script++){
            h.clear();
            drawn[0]=0;
            int originals=0, seen=0;
            boolean plain=true;   // one renderer that draws each layer once, nothing else in between
            String only=null;
            long rest=script;
            for(int i=0;i<length;i++,rest/=EVENTS.length){
                Event e=EVENTS[(int)(rest%EVENTS.length)];
                if(e.layers()==-1){
                    h.clear();
                    drawn[0]=0;
                    originals=seen=0;
                    plain=true;
                    only=null;
                    continue;
                }
                int before=drawn[0];
                if(e.layers()==0){
                    h.offer(e.by(),()->{
                        if(e.picture()==2)throw FAILS;
                        if(e.picture()==1)return false;
                        drawn[0]++;
                        return true;
                    });
                    check(drawn[0]==before,"an offer draws nothing by itself");
                    continue;
                }
                boolean skip=h.taken(e.by(),e.layers());
                if(only==null)only=e.by();
                plain&=only.equals(e.by())&&(e.layers()&OTHER)==0&&(e.layers()&seen)==0;
                seen|=e.layers();
                if(!skip)originals|=e.layers();
                String wrong=null;
                if(skip&&drawn[0]!=1)wrong="skipped without a picture in the frame";
                else if(drawn[0]>1||drawn[0]!=before&&!skip)wrong="the picture goes in once, and only together with a skipped draw";
                // Never neither: every layer asked for so far is in the picture or was drawn.
                else if(drawn[0]==0&&(originals&seen)!=seen)wrong="a layer is missing";
                // Never both.
                else if(plain&&drawn[0]==1&&(originals&(S|C))!=0)wrong="a layer is drawn twice";
                if(wrong!=null)check(false,wrong+", script "+script);
                if(plain){plainFrames++;if(drawn[0]==1)plainReplaced++;}
            }
        }
        check(plainReplaced>1000&&plainFrames>2*plainReplaced,"both outcomes were tried: "+plainReplaced+" of "+plainFrames);
    }

    private static void reasons(){
        TerrainHandover h=new TerrainHandover();
        check(!h.taken("vanilla",S)&&h.original==0,"nothing offered, nothing counted");
        h.offer("vanilla",()->true);
        check(!h.taken("vanilla",C)&&h.offered==0,"an offer after a draw comes too late for this frame");
        h.clear();
        h.offer("vanilla",()->true);
        h.clear();
        check(h.neverAsked==1,"an offer nobody asked for is counted");
        h.offer("vanilla",()->true);
        check(!h.taken("vanilla",0)&&h.taken("vanilla",S)&&!h.taken("vanilla",S)&&h.taken("vanilla",C)&&h.replaced==1&&h.drawsSkipped==2,
                "water changes nothing; a second draw of a layer is not skipped");
        h.clear();
        check(!h.taken("vanilla",C)&&h.neverAsked==1,"nothing is left for the next frame");
        h.clear();
        h.offer("sodium",()->true);
        check(!h.taken("vanilla",S|C)&&!h.taken("sodium",S)&&h.lastReason.contains("sodium"),"another renderer: "+h.lastReason);
        h.clear();
        h.offer("vanilla",()->{throw new IllegalStateException("boom");});
        check(!h.taken("vanilla",S)&&h.lastReason.contains("boom")&&!h.taken("vanilla",C),"failure: "+h.lastReason);
        h.offer("vanilla",()->true);
        check(!h.taken("vanilla",C)&&h.original==2&&h.replaced==1,"no second chance within a frame");
        JsonObject on=VkTerrain.replacing(true,h), off=VkTerrain.replacing(false,h);
        check(on.get("framesReplaced").getAsLong()==1&&on.get("framesOriginal").getAsLong()==2&&on.get("framesNeverAsked").getAsLong()==1
                &&off.size()==1&&!off.get("on").getAsBoolean(),"report "+on);
    }

    // What becomes of one frame's Vulkan picture.
    private static final int WHOLE=0, PARTIAL=1, LATE=2, REFUSED=3, THROWS=4, LOST=5, KINDS=6;

    private static void chain(){
        FrameDemand demand=new FrameDemand();
        demand.open();
        int[] pictures=new int[1];
        int[] kind=new int[1];   // written while no request is open, so the request hands it over
        boolean[] near=new boolean[1];
        GlOutput gl=new GlOutput(){
            @Override public boolean show(int target,OutputMode mode,int w,int h){throw new AssertionError("copied over the frame");}
            @Override public boolean compose(int color,int depth,int w,int h,boolean alone){
                if(kind[0]==THROWS)throw new IllegalStateException("OpenGL error");
                if(kind[0]==REFUSED)return false;
                near[0]|=!alone;
                pictures[0]++;
                return true;
            }
            @Override public void close(){}
        };
        VkTerrainOutput output=new VkTerrainOutput(OutputMode.FRAME,gl,(w,h)->{w[0]=64;h[0]=32;},demand,20_000_000L);
        boolean[] stop=new boolean[1];
        Thread vulkan=new Thread(()->{
            while(true){
                synchronized(stop){if(stop[0])return;}
                FrameDemand.Request r=demand.next(5_000_000L);
                if(r==null)continue;
                switch(kind[0]){
                    case LATE->{ /* never finished */ }
                    case LOST->demand.close();
                    default->demand.finish(r,kind[0]!=PARTIAL);
                }
            }
        },"terrain handover server (check)");
        vulkan.setDaemon(true);
        vulkan.start();

        TerrainHandover h=new TerrainHandover();
        Random random=new Random(1225);
        int[] replaced=new int[KINDS], frames=new int[KINDS];
        for(int i=0;i<600;i++){
            demand.open();
            int k=i<KINDS?i:random.nextInt(KINDS);
            kind[0]=k;
            pictures[0]=0;
            frames[k]++;
            boolean sodium=random.nextBoolean();
            String by=sodium?"sodium":"vanilla";
            h.clear();
            h.offer(by,()->output.compose(1,2,64,32,true));
            int[] original=new int[2];
            // Vanilla draws both layers in one go, Sodium one after the other; water follows and is nobody's business here.
            for(int layers:sodium?new int[]{S,C,0}:new int[]{S|C,0})if(!h.taken(by,layers)){
                if((layers&S)!=0)original[0]++;
                if((layers&C)!=0)original[1]++;
            }
            for(int l=0;l<2;l++)check(pictures[0]+original[l]==1,"frame "+i+", kind "+k+": "+(l==0?"solid":"cutout")+" drawn by "
                    +pictures[0]+" picture(s) and "+original[l]+" original draw(s)");
            // A thread held up past the limit turns any frame into a late one; that is right too, just not the point here.
            if(pictures[0]==1)replaced[k]++;
        }
        synchronized(stop){stop[0]=true;}
        try{vulkan.join(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        for(int k=0;k<KINDS;k++)check(k==WHOLE?replaced[k]>0:replaced[k]==0,"kind "+k+" replaced "+replaced[k]+" of "+frames[k]);
        check(!near[0],"a picture that stands alone keeps its own depth");
        check(output.framesPartial>0&&output.framesLate>0&&output.framesUnusable>0&&output.framesStopped>0&&h.lastReason.length()>0,"every way to fail happened");
    }

    private static void settings(){
        check(!VkTerrain.replaces(OutputMode.FRAME,null)&&!VkTerrain.replaces(OutputMode.FRAME,"on")&&!VkTerrain.replaces(OutputMode.FULL,"true")
                &&!VkTerrain.replaces(OutputMode.WINDOW,"true")&&VkTerrain.replaces(OutputMode.FRAME," TRUE "),"own switch, only for output frame");
        if(VkTerrain.REPLACE)return;
        VkTerrain.HANDOVER.clear();
        VkTerrain.HANDOVER.offer("vanilla",()->{throw new AssertionError("asked for a picture");});
        check(!VkTerrain.drawTaken("vanilla",S|C)&&!VkTerrain.vanillaDrawTaken(null),"switched off: every draw stays");
        VkTerrain.HANDOVER.clear();
    }

    /** With the game's classes on the class path (not in the normal build): the hooked methods exist as the mixins name them. */
    private static void hookTargets(){
        ClassLoader loader=TerrainHandoverCheck.class.getClassLoader();
        if(loader.getResource("net/minecraft/class_11532.class")==null)return;
        try{
            Class<?> state=Class.forName("net.minecraft.class_11532",false,loader), group=Class.forName("net.minecraft.class_11531",false,loader),
                    sampler=Class.forName("net.minecraft.class_12137",false,loader), atlas=Class.forName("net.minecraft.class_1059",false,loader);
            check(state.getDeclaredMethod("method_72170",group,sampler).getReturnType()==void.class,"SectionRenderState.renderSection");
            check(atlas.getDeclaredMethod("method_76669").getReturnType()==void.class,"SpriteAtlasTexture.uploadAnimations");
            // What VkTerrainGame looks up by name.
            Class<?> sprite=Class.forName("net.minecraft.class_1058",false,loader);
            check(java.util.Map.class.isAssignableFrom(atlas.getDeclaredField("field_5280").getType())&&sprite.getDeclaredField("field_64248").getType()==int.class
                    &&sprite.getDeclaredMethod("method_76321").getReturnType()==boolean.class,"atlas sprites");
        }catch(ReflectiveOperationException|LinkageError e){
            throw new AssertionError("terrain handover: the game's classes: "+e);
        }
        System.out.println("Vesper engine terrain draw and atlas animation hook targets found in the game's classes.");
    }
}
