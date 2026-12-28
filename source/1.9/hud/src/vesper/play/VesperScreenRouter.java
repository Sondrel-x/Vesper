package vesper.play;
import net.minecraft.*;
import static vesper.play.VesperScreenId.*;
import static vesper.play.InterfaceStyle.*;
import java.util.*;

public final class VesperScreenRouter {
 private VesperScreenRouter(){}
 public interface ReturnHost { void vesperRecheckReturn(); }
 private static final Map<Class<?>,VesperScreenId> types=Map.ofEntries(
   Map.entry(class_446.class,VIDEO_SETTINGS),Map.entry(class_443.class,SOUND_OPTIONS),
   Map.entry(class_404.class,CHAT_SETTINGS),Map.entry(class_4288.class,MOUSE_SETTINGS),
   Map.entry(class_426.class,LANGUAGE_SELECT),Map.entry(class_4189.class,ACCESSIBILITY_OPTIONS),
   Map.entry(class_9246.class,FONT_SETTINGS),Map.entry(class_6777.class,ONLINE_OPTIONS),
   Map.entry(class_440.class,SKIN_CUSTOMIZATION),Map.entry(class_6599.class,KEY_BINDS),
   Map.entry(class_8219.class,CREDITS),Map.entry(class_7944.class,TELEMETRY_INFO),
   Map.entry(class_5375.class,RESOURCE_PACKS));
 static VesperScreenId identify(class_437 s){
   if(s==null)return null;
   var id=types.get(s.getClass());
   return id!=null?id:VesperScreenId.of(MenuLook.surface(s.getClass()));
 }
 static boolean vanilla(VesperScreenId id){return MenuLook.failed()||MenuLook.choices().resolve(id)==VANILLA_MC;}
 public static boolean capture(class_437 current,class_437 next){
    return current instanceof VesperSettingsShell shell&&shell.capture(next);
 }
 public static void transition(class_437 old,class_437 next){
    var id=identify(next);
    VesperBypassRender.transition(old,next,id!=null&&vanilla(id));
 }
 static void show(VesperScreenId id,class_437 parent,class_437 screen){
    if(parent instanceof SettingsHub hub&&!vanilla(id)&&!VesperBypassRender.active(parent)){hub.mount(screen);return;}
    VesperBypassRender.mark(screen,vanilla(id)||VesperBypassRender.active(parent));
    class_310.method_1551().method_1507(screen);
 }
 static void navigate(String name,class_437 home){
    if(name.equals("Play")){class_310.method_1551().method_1507(home);return;}
    open(switch(name){case "Wardrobe"->WARDROBE;case "Mods"->MODS_HUB;case "Social"->SOCIAL_HUB;default->OPTIONS_HUB;},home);
 }
 public static VesperScreenId returnId(class_437 screen){
    var id=screen instanceof class_442?MAIN_MENU:screen instanceof class_433 pause&&pause.method_53558()?PAUSE_MENU:null;
    if(id==null)return null;
    if(MenuLook.choices().resolve(id)!=VANILLA_MC&&!MenuLook.failed()
            &&!VesperBypassRender.active(screen)&&!(id==MAIN_MENU&&MenuLook.nativeEssential()))return null;
    VesperBypassRender.mark(screen,true);
    return id;
 }
 public static void returnToSleek(class_437 screen,VesperScreenId id){
    if(class_310.method_1551().field_1755!=screen||id==null||returnId(screen)!=id)return;
    var choices=MenuLook.choices();
    choices.returnToSleek(id);
    if(choices.vesper(MenuChoices.Surface.MAIN)&&MenuLook.nativeEssential())choices.update("essential",0);
    MenuLook.resetRouting();
    MenuLook.save();
    // Re-enter as a root. Passing the previous native screen would propagate its bypass.
    open(id,null);
 }
 public static void open(VesperScreenId id,class_437 parent){
    var mc=class_310.method_1551();
    boolean bypass=vanilla(id)||VesperBypassRender.active(parent);
    try{
        if(!bypass&&SettingsRoutes.managed(id)){
            if(parent instanceof SettingsHub hub){hub.inside(id);return;}
            var hub=new SettingsHub(parent);
            VesperBypassRender.mark(hub,false);
            mc.method_1507(hub);
            hub.inside(id);return;
        }
        if(parent instanceof PlayStage play&&(id==MULTIPLAYER_BROWSER||id==SINGLEPLAYER_BROWSER)){
            play.all(id==MULTIPLAYER_BROWSER);return;
        }
        class_437 screen=bypass?null:switch(id){
            case OPTIONS_HUB->new SettingsHub(parent);
            case WARDROBE->new vesper.cosmetics.WardrobeScreen(parent);
            case SOCIAL_HUB->new SocialHub(parent);
            default->null;
        };
        if(screen==null)screen=nativeScreen(id,parent);
        if(screen==null)return;
        VesperBypassRender.mark(screen,bypass);
        mc.method_1507(screen);
    }catch(RuntimeException|LinkageError e){
        System.err.println("Vesper failed to open "+id+" "+e);
        try{
            var fallback=nativeScreen(id,parent);
            if(fallback!=null){VesperBypassRender.mark(fallback,true);mc.method_1507(fallback);}
        }catch(RuntimeException|LinkageError failed){
            System.err.println("Native fallback unavailable "+failed);
            if(mc.field_1755!=parent)mc.method_1507(parent);
        }
    }
 }
 static class_437 nativeScreen(VesperScreenId id,class_437 p){
    var mc=class_310.method_1551();var o=mc.field_1690;
    return switch(id){
       case MAIN_MENU->new class_442();
       case PAUSE_MENU->new class_433(true);
       case VIDEO_SETTINGS,SODIUM_VIDEO->new class_446(p,mc,o);
       case SOUND_OPTIONS->new class_443(p,o);
       case MOUSE_SETTINGS->new class_4288(p,o);
       case KEY_BINDS->new class_6599(p,o);
       case WARDROBE,SKIN_CUSTOMIZATION->new class_440(p,o);
       case LANGUAGE_SELECT->new class_426(p,o,mc.method_1526());
       case FONT_SETTINGS->new class_9246(p,o);
       case CHAT_SETTINGS->new class_404(p,o);
       case SOCIAL_HUB,ONLINE_OPTIONS->new class_6777(p,o);
       case ACCESSIBILITY_OPTIONS->new class_4189(p,o);
       case TELEMETRY_INFO->new class_7944(p,o);
       case CREDITS->new class_8219(p);
       case SINGLEPLAYER_BROWSER->new class_526(p);
       case MULTIPLAYER_BROWSER->new class_500(p);
       case IRIS_SHADERS->{
          try{
             yield (class_437)Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen")
                     .getConstructor(class_437.class).newInstance(p);
          }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
             System.err.println("Iris screen unavailable, opening Video Settings "+error);
             yield new class_446(p,mc,o);
          }
       }
       case MODS_HUB,MOD_CONFIG->{
          var page=ModsScreen.open(p);
          yield page instanceof ModsScreen&&vanilla(id)?new class_429(p,o):page;
       }
       case RESOURCE_PACKS->new class_5375(mc.method_1520(),packs->{
          o.method_49598(packs);mc.method_1507(p);
       },mc.method_1479(),class_2561.method_43471("resourcePack.title"));
       case CONTROLS_HUB->{
          var options=new class_429(p,o);
          if(p==null)yield options;
          options.method_25423(p.field_22789,p.field_22790);
          String label=class_2561.method_43471("options.controls").getString();
          for(var child:options.method_25396())if(child instanceof class_4185 b&&b.field_22763&&b.method_25369().getString().equals(label)){
             b.method_25306(null);
             if(mc.field_1755!=p&&mc.field_1755!=null)VesperBypassRender.mark(mc.field_1755,vanilla(id)||VesperBypassRender.active(p));
             yield null;
          }
          yield options;
       }
       default->new class_429(p,o);
    };
 }
 public static void restoreTitle(class_437 screen,Throwable failure){
    System.err.println("Vesper Play failed, restoring title "+failure);
    VesperBypassRender.mark(screen,true);class_310.method_1551().method_1507(screen);
 }
 public static boolean customPause(){return class_310.method_1551().field_1755 instanceof PauseStage;}
 public static void tick(class_310 mc){
    if(mc.field_1755 instanceof ReturnHost host)host.vesperRecheckReturn();
    if(mc.field_1755 instanceof class_433 pause&&pause.method_53558()&&!VesperBypassRender.active(pause)
        &&!vanilla(PAUSE_MENU)&&pause.field_22789>=320&&pause.field_22790>=180){
        try{mc.method_1507(new PauseStage(pause));}
        catch(RuntimeException|LinkageError e){
            System.err.println("Vesper pause unavailable "+e);
            VesperBypassRender.mark(pause,true);mc.method_1507(pause);
        }
    }
 }
}
