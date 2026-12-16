package vesper.render.gui;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.*;

/**
 * Vesper Render: the world behind an open screen is not drawn again when it cannot have changed.
 *
 * In singleplayer the pause and options screens pause the game: no entity, particle, block or
 * camera moves, so every frame would draw the same world image. Vesper copies the finished world
 * image once (on the GPU, before any menu is drawn on top) and, on the following paused frames,
 * skips the world pass and copies that image back. Menus, blur and the HUD are still drawn every
 * frame, so buttons, hover effects and text stay fully live. The image is redrawn at least every
 * 500 ms, and immediately after any option change, a window resize or unpausing.
 * Visual change: none in paused mode (default).
 *
 * Opt-in "menus" mode also limits the world behind screens that do NOT pause (inventories, chests,
 * chat, multiplayer menus) to {@code vesper.render.gui.menuHz} redraws a second (default 30).
 * That one IS visible: mobs and particles behind an open inventory move at that rate.
 *
 * Snapshot and restore both happen at the start of GUI drawing, where the frame holds the fully
 * composited world (glowing outlines and post effects included) and no menu yet. A frame is only
 * skipped when a snapshot exists, and a snapshot only exists once the GUI hook has run, so a hook
 * that fails to apply can never leave the world missing.
 *
 * Off with a shader pack (Iris) in use, or when the driver texture lacks copy support.
 * Switches: -Dvesper.render.gui=off | paused (default) | menus;  -Dvesper.render.gui.menuHz=30.
 */
public final class WorldReuse{
    private WorldReuse(){}
    static final String MODE=System.getProperty("vesper.render.gui","paused");
    public static final boolean ON=vesper.render.VesperRender.ON&&!"off".equals(MODE);
    static final ReusePolicy policy=new ReusePolicy(500_000_000L,
        "menus".equals(MODE)?1_000_000_000L/Math.max(1,Math.min(240,Integer.getInteger("vesper.render.gui.menuHz",30))):0);
    private static GpuTexture snap;
    private static boolean skipped,restored,drewWorld,broken,irisChecked,iris;
    private static ReusePolicy.State state=ReusePolicy.State.PLAY;
    /** Self-test hook: draw the world normally on every frame while true. */
    static boolean forceDraw;
    static long lastSkipped;

    /** Start of GameRenderer.render: one frame begins. */
    public static void frameStart(){
        skipped=restored=drewWorld=false;
        if(!ON||broken)return;
        var mc=class_310.method_1551();
        state=mc.field_1687==null||mc.field_1755==null?ReusePolicy.State.PLAY
            :mc.method_1493()?ReusePolicy.State.PAUSED:ReusePolicy.State.MENU;
        if(state==ReusePolicy.State.PLAY){irisChecked=false;policy.invalidate();}
        else if(!irisChecked){irisChecked=true;iris=irisShaders();}
    }
    /** Start of GameRenderer.renderWorld: true skips the world pass this frame. */
    public static boolean skipWorld(){
        if(!ON||broken||iris||forceDraw||state==ReusePolicy.State.PLAY)return false;
        var fb=class_310.method_1551().method_1522();
        skipped=policy.reuse(state,fb.field_1482,fb.field_1481,System.nanoTime());
        if(skipped)lastSkipped++;
        return skipped;
    }
    /** End of GameRenderer.renderWorld: the world was drawn normally. */
    public static void worldDrawn(){drewWorld=true;}
    /** Start of GuiRenderer.render: put the saved world back, or save the world just drawn. */
    public static void guiStart(){
        if(!ON||broken)return;
        try{
            var fb=class_310.method_1551().method_1522();
            GpuTexture color=fb.method_30277();
            if(color==null)return;
            if(skipped){
                RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(snap,color,0,0,0,0,0,fb.field_1482,fb.field_1481);
                restored=true;
            }else if(drewWorld&&!iris&&policy.wantsCapture(state)){
                if((color.usage()&GpuTexture.USAGE_COPY_SRC)==0||(color.usage()&GpuTexture.USAGE_COPY_DST)==0){
                    fail("the window image does not allow GPU copies (usage "+color.usage()+")");return;
                }
                int w=fb.field_1482,h=fb.field_1481;
                if(snap==null||snap.isClosed()||snap.getWidth(0)!=w||snap.getHeight(0)!=h||snap.getFormat()!=color.getFormat()){
                    if(snap!=null&&!snap.isClosed())snap.close();
                    snap=RenderSystem.getDevice().createTexture("Vesper paused world",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC,color.getFormat(),w,h,1,1);
                }
                RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(color,snap,0,0,0,0,0,w,h);
                policy.captured(state,w,h,System.nanoTime());
            }
        }catch(Throwable t){fail(t.toString());}
    }
    /** End of MinecraftClient.render: a skipped frame must have had its world restored. */
    public static void frameEnd(){
        if(skipped&&!restored){policy.invalidate();fail("a skipped frame reached the screen without its world image (GUI drawing did not run)");}
    }
    /** Any game option changed (FOV, brightness, render distance ...): the saved image is stale. */
    public static void optionChanged(){policy.invalidate();}
    private static void fail(String why){
        if(broken)return;broken=true;policy.invalidate();
        System.err.println("Vesper Render: paused-world reuse switched off for this session: "+why);
    }
    public static String stats(){
        return ON?"World behind menus ("+MODE+"): "+policy.reusedFrames()+" frames reused, "+policy.drawnFrames()+" drawn"+(broken?" (switched off after an error)":iris?" (off: shader pack)":""):"World reuse off";
    }
    static boolean irisShaders(){
        try{
            var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object inst=api.getMethod("getInstance").invoke(null);
            return (Boolean)api.getMethod("isShaderPackInUse").invoke(inst);
        }catch(Throwable t){return false;}
    }
}
