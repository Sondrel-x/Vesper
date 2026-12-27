package vesper.engine.settings;

import java.io.IOException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import vesper.engine.Modules;

/** Independent layout using Minecraft option widgets. Sodium 0.8.12 (PolyForm Shield
 * 1.0.0) retains its own screen. No Sodium implementation or assets included. */
public final class VideoScreen extends class_437 {
    private static final String[] TABS={"General","Quality","Performance","Advanced",VideoAccess.LABEL};
    private static final int ENGINE_TAB=TABS.length-1;
    private final class_437 parent, original;
    private final Preferences prefs;
    private int tab,page;
    /** A real fault: no more changes from this screen. A read or save error only sets the note, and can be tried again. */
    private boolean error;
    private String note;
    private final VideoStats stats=new VideoStats();

    public VideoScreen(class_437 parent,class_437 original){
        super(class_2561.method_43470("Video Settings"));
        this.parent=parent;
        this.original=original;
        if(original==null)tab=ENGINE_TAB;
        Preferences loaded=null;
        try{
            loaded=new Preferences(FabricLoader.getInstance().getConfigDir().resolve("vesper-engine.properties"));
        }catch(IOException e){
            note="File not readable - reopen settings";
            System.err.println("Vesper engine: settings not read: "+e);
        }catch(RuntimeException e){error=true;VideoStats.broke(e);}
        prefs=loaded;
    }

    /** The button in the game's options. After a failure it does nothing, also while it is still visible. */
    public static void open(class_437 parent){
        if(VideoStats.broken)return;
        VideoScreen screen;
        try{screen=new VideoScreen(parent,null);}
        catch(RuntimeException|LinkageError e){VideoStats.broke(e);return;}
        if(!VideoStats.broken)class_310.method_1551().method_1507(screen);
    }

    private void button(int x,int y,int width,String text,Runnable action){button(x,y,width,text,null,action);}
    private void button(int x,int y,int width,String text,String note,Runnable action){
        class_4185 b=class_4185.method_46430(class_2561.method_43470(text),ignored->action.run())
                .method_46434(x,y,width,20).method_46431();
        b.field_22763=action!=null;
        note(b,note);
        method_37063(b);
    }
    private static void note(class_339 widget,String note){
        if(note!=null)widget.method_47400(class_7919.method_47407(class_2561.method_43470(note)));
    }

    private static class_7172<?> option(class_315 o,VideoOption option){
        return switch(option){
            case RENDER_DISTANCE -> o.method_42503();
            case SIMULATION_DISTANCE -> o.method_42510();
            case BRIGHTNESS -> o.method_42473();
            case MAX_FPS -> o.method_42524();
            case VSYNC -> o.method_42433();
            case CLOUDS -> o.method_42528();
            case SMOOTH_LIGHTING -> o.method_41792();
            case ENTITY_SHADOWS -> o.method_42435();
            case BIOME_BLEND -> o.method_41805();
            case ENTITY_DISTANCE -> o.method_42517();
            case PARTICLES -> o.method_42475();
            case INACTIVITY_LIMIT -> o.method_61970();
            case CHUNK_UPDATES -> o.method_41798();
        };
    }

    /** A fault while building must not reach the game's screen code: offer the way back and the game's own screen. */
    @Override protected void method_25426(){
        try{build();}
        catch(RuntimeException|LinkageError e){
            VideoStats.broke(e);
            method_37067();
            int x=(field_22789-200)/2,y=field_22790/2-22;
            if(original!=null)button(x,y,200,"Open the original settings",()->class_310.method_1551().method_1507(original));
            button(x,y+22,200,"Done",this::method_25419);
        }
    }

    private void build(){
        int x=(field_22789-304)/2,y=(field_22790-176)/2;
        for(int i=0;i<TABS.length;i++){
            int index=i;
            if(original!=null||i==ENGINE_TAB)button(x,y+22*i,100,TABS[i],tab==i?null:()->{
                tab=index;
                method_41843();
            });
        }
        int right=x+108;
        class_315 o=class_310.method_1551().field_1690;
        if(tab==ENGINE_TAB){
            int count=Modules.ALL.size()+1;
            for(int row=0;row<5;row++){
                int index=page*5+row;
                if(index>=count)break;
                String key=index==0?"engine":Modules.ALL.get(index-1).id();
                String override=System.getProperty(key.equals("engine")?"vesper.engine":"vesper.engine."+key);
                String v=override!=null?"JVM "+override:prefs==null?"unavailable":prefs.get(key);
                // The saved value is kept, so it applies again on a backend that supports the module.
                String refused=index==0||override!=null?null:Modules.refusal(Modules.ALL.get(index-1));
                // "auto" says what it means in this setup. On or off, the reason is one hover away.
                if(index>0&&v.equals("auto"))v="auto: "+(Modules.automatic(Modules.ALL.get(index-1))?"on":"off");
                String note=index==0?"off: the whole engine is off, only this screen stays.\nauto or on: each part follows its own setting.\n"+Modules.session()
                        :Modules.ALL.get(index-1).name()+(refused==null?"":"\nNot available here: "+refused)
                                +"\n"+Modules.session(Modules.ALL.get(index-1));
                button(right,y+22*row,196,key+"   "+(refused==null?v:"unavailable"),note,override!=null||error||prefs==null||refused!=null?null:()->{
                    try{this.note=prefs.click(key);if(key.equals(vesper.engine.VkGame.ID))vesper.engine.VkGame.switched(prefs.get(key),FabricLoader.getInstance().getGameDir());}catch(RuntimeException e){error=true;VideoStats.broke(e);}
                    method_41843();
                });
            }
            button(right,y+110,96,"Previous",page==0?null:()->{page--;method_41843();});
            button(right+100,y+110,96,"Next",(page+1)*5>=count?null:()->{page++;method_41843();});
            button(right,y+132,196,error?"Not saved - see the game log":this.note!=null?this.note:"Saved on change - restart required",null);
        }else{
            VideoBackend backend=VideoBackend.provider(FabricLoader.getInstance()::isModLoaded);
            VideoBackend renderer=VideoBackend.detect(FabricLoader.getInstance()::isModLoaded,vesper.engine.VkGame.drawing());
            int row=0;
            for(VideoOption option:VideoOption.onTab(tab)){
                int top=y+22*row++;
                var support=option.on(backend);
                if(!support.editable()){
                    button(right,top,196,option.label+": see "+backend.label,support.note(),null);
                    continue;
                }
                class_339 widget=option(o,option).method_18520(o,right,top,196);
                note(widget,support.note());
                method_37063(widget);
            }
            if(tab==3){
                button(right,y+22,196,"Renderer: "+renderer.label,"Change the renderer in the Vesper launcher.",null);
                button(right,y+44,196,"Low latency: change in launcher",null);
            }
            button(right,y+132,196,original instanceof class_446?"More video settings":"VulkanMod settings",
                    ()->class_310.method_1551().method_1507(original));
        }
        button(x,y+154,100,"Done",this::method_25419);
        stats.built(original==null);
    }

    @Override public void method_25432(){class_310.method_1551().field_1690.method_1640();}
    @Override public void method_25419(){class_310.method_1551().method_1507(parent);}
}
