package vesper.play;

import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.MenuChoices.*;

/**
 * Vesper's look on Minecraft's own screens: a violet shade behind them and flat buttons, sliders and bars. Position, text,
 * narration, focus and behaviour of every control stay Minecraft's. A fault turns the look off for this session.
 */
public final class MenuLook {
    private static MenuChoices choices;
    static boolean broken;
    private static class_437 lastScreen;
    private static Surface lastSurface;
    private MenuLook(){}
    static final boolean ESSENTIAL=FabricLoader.getInstance().isModLoaded("essential");
    public static boolean nativeEssential(){
        return ESSENTIAL && choices().value("essential",0,2)==1;
    }
    public static boolean failed(){return broken;}

    /** This profile's choices. -Dvesper.menus=vesper or vanilla replaces them for one session without saving. */
    public static MenuChoices choices(){
        if(choices==null){
            String session=System.getProperty("vesper.menus","");
            if(MenuChoices.directJoin(FabricLoader.getInstance().getLaunchArguments(true))||MenuChoices.automated(System.getProperties().stringPropertyNames())||session.equals("vanilla"))choices=MenuChoices.session(Look.VANILLA);
            else if(session.equals("vesper"))choices=MenuChoices.session(Look.VESPER);
            else {
                choices=MenuChoices.at(FabricLoader.getInstance().getConfigDir());
                if(!choices.exists()&&java.util.Set.of("2.2 Preview 19.4","2.2 Preview 19.5","2.2 Preview 19.6","2.2 Preview 19.7","2.2 Preview 19.8","2.2 Preview 19.9","2.2 Preview 19.10","2.2 Preview 19.11","2.2 Preview 19.12","2.2 Preview 19.13","2.2 Preview 19.14","2.2 Preview 19.15","2.2 Preview 19.16","2.2").contains(System.getProperty("vesper.clientVersion","").replace("%20"," ")))choices.setAll(Look.VESPER);
            }
        }
        return choices;
    }
    static void resetRouting(){
        lastScreen=null;lastSurface=null;broken=false;
        VesperBypassRender.reset();
    }
    static void broke(String where,Throwable e){
        if(!broken)System.err.println("Vesper menus: "+where+" failed, vanilla menus until the next start: "+e);
        if(!broken)e.printStackTrace();
        broken=true;
    }
    static boolean save(){
        try{choices().save();return true;}
        catch(java.io.IOException e){System.err.println("Vesper menus: not saved: "+e);return false;}
    }

    private static final Map<Class<?>,Surface> SCREENS=Map.ofEntries(
        Map.entry(class_442.class,Surface.MAIN),Map.entry(class_500.class,Surface.SERVERS),
        Map.entry(class_429.class,Surface.SETTINGS),Map.entry(class_4667.class,Surface.SETTINGS),Map.entry(class_5375.class,Surface.SETTINGS),
        Map.entry(class_526.class,Surface.WORLDS),Map.entry(class_525.class,Surface.WORLDS),Map.entry(class_524.class,Surface.WORLDS),
        Map.entry(class_412.class,Surface.CONNECTING),Map.entry(class_419.class,Surface.CONNECTING),
        Map.entry(class_4905.class,Surface.REALMS),
        Map.entry(class_433.class,Surface.PAUSE),
        Map.entry(class_3928.class,Surface.LOADING),Map.entry(class_435.class,Surface.LOADING),Map.entry(class_424.class,Surface.LOADING));
    /** Subclasses count as their parent, so every options page is "settings" and every Realms page is "realms". */
    static Surface surface(Class<?> type){
        for(Class<?> c=type;c!=null&&c!=class_437.class;c=c.getSuperclass()){
            var s=SCREENS.get(c);
            if(s!=null)return s;
        }
        // By name: the HUD can be built without the engine.
        return type.getName().equals("vesper.engine.settings.VideoScreen")?Surface.SETTINGS:null;
    }
    static boolean styled(class_437 screen){
        if(broken||screen==null||VesperBypassRender.active(screen))return false;
        if(screen!=lastScreen){lastScreen=screen;lastSurface=surface(screen.getClass());}
        // The title screen only while PlayMenu shows its own layout: it falls back to vanilla in small windows, for example.
        if(lastSurface==Surface.MAIN)return false;
        var route=VesperScreenRouter.identify(screen);if(route!=null&&lastSurface!=Surface.PAUSE)return !VesperScreenRouter.vanilla(route);
        return lastSurface!=null&&choices().vesper(lastSurface)&&!(screen instanceof class_433 pause&&!pause.method_53558());
    }
    /** The player asked for high contrast controls: their buttons win over Vesper's. */
    static boolean highContrast(){return class_310.method_1551().field_1690.field_1887.contains("high_contrast");}

    // Called by the mixins. True: drawn, skip Minecraft's own drawing.
    /** After a screen's own background, before its controls. */
    public static void background(class_437 screen,class_332 g){
        try{if(!(screen instanceof class_442)&&styled(screen))shade(g,screen.field_22789,screen.field_22790);}
        catch(RuntimeException|LinkageError e){broke("background",e);}
    }
    public static boolean button(class_332 g,class_339 b){
        try{
            if(!styled(class_310.method_1551().field_1755)||highContrast())return false;
            control(g,b.method_46426(),b.method_46427(),b.method_25368(),b.method_25364(),b.field_22763,b.method_25367(),b.method_25370(),false,b.method_75798());
            return true;
        }catch(RuntimeException|LinkageError e){broke("button",e);return false;}
    }
    /** @param handle false for the track, true for the handle */
    public static boolean slider(class_332 g,class_339 s,int x,int y,int w,int h,boolean handle){
        try{
            var current=class_310.method_1551().field_1755;
            if(VesperBypassRender.active(current)||highContrast())return false;
            if(!(current instanceof VesperSettingsShell shell&&shell.embedded())&&!styled(current))return false;
            if(h<16)return false;
            int color=Paint.fade(s.field_22763?Scene.accent():0xff777080,s.method_75798());
            if(handle){
                int cx=x+w/2,cy=y+h-3;
                g.method_25294(s.method_46426()+3,cy,cx,cy+1,color);
                Paint.round(g,cx-2,cy-2,5,5,color);
            }else{
                control(g,x,y,w,h,s.field_22763,s.method_25367(),s.method_25370(),false,s.method_75798());
                g.method_25294(x+3,y+h-3,x+w-3,y+h-2,0x60ffffff);
            }
            return true;
        }catch(RuntimeException|LinkageError e){broke("slider",e);return false;}
    }
    public static boolean progress(class_332 g,class_437 screen,int x,int y,int w,int h,float done){
        try{
            if(!styled(screen))return false;
            g.method_25294(x-1,y-1,x+w+1,y+h+1,0x40ffffff);
            g.method_25294(x,y,x+w,y+h,Paint.BASE);
            g.method_25294(x,y,x+Math.round(Math.clamp(done,0f,1f)*w),y+h,Paint.ACCENT);
            return true;
        }catch(RuntimeException|LinkageError e){broke("progress bar",e);return false;}
    }

    static void shade(class_332 g,int width,int height){
        int tint=Paint.mix(Paint.BASE,Paint.ACCENT,.18f)&0xffffff;
        g.method_25296(0,0,width,height,0x50000000|tint,0x88000000|Paint.BASE&0xffffff);
        g.method_25294(0,0,width,1,Paint.fade(Paint.ACCENT,.7f));
    }
    static void control(class_332 g,int x,int y,int w,int h,boolean active,boolean hot,boolean focused,boolean selected,float alpha){
        int fill=!active?Paint.fade(Paint.IDLE,.55f):hot?Paint.HOVER:selected?Paint.ACTIVE:Paint.IDLE;
        // A focused control must be findable without the mouse.
        Paint.round(g,x,y,w,h,Paint.fade(focused?0xffffffff:0x38ffffff,alpha));
        Paint.round(g,x+1,y+1,w-2,h-2,Paint.fade(0xff000000|Paint.BASE,alpha));
        Paint.round(g,x+1,y+1,w-2,h-2,Paint.fade(fill,alpha));
        if(selected&&w>6)g.method_25294(x+2,y+h-2,x+w-2,y+h-1,Paint.fade(Paint.ACCENT,alpha));
    }
}
