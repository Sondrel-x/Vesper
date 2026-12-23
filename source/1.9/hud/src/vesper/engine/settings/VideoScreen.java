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
    private boolean error;
    private final VideoStats stats=new VideoStats();

    public VideoScreen(class_437 parent,class_437 original){
        super(class_2561.method_43470("Video Settings"));
        this.parent=parent;
        this.original=original;
        if(original==null)tab=ENGINE_TAB;
        Preferences loaded=null;
        try{
            loaded=new Preferences(FabricLoader.getInstance().getConfigDir().resolve("vesper-engine.properties"));
        }catch(IOException|RuntimeException e){error=true;VideoStats.failures++;}
        prefs=loaded;
    }

    private void button(int x,int y,int width,String text,Runnable action){
        class_4185 b=class_4185.method_46430(class_2561.method_43470(text),ignored->action.run())
                .method_46434(x,y,width,20).method_46431();
        b.field_22763=action!=null;
        method_37063(b);
    }

    @Override protected void method_25426(){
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
                button(right,y+22*row,196,key+"   "+v,override!=null||error?null:()->{
                    try{prefs.cycle(key);}catch(IOException|RuntimeException e){error=true;VideoStats.failures++;}
                    method_41843();
                });
            }
            button(right,y+110,96,"Previous",page==0?null:()->{page--;method_41843();});
            button(right+100,y+110,96,"Next",(page+1)*5>=count?null:()->{page++;method_41843();});
            button(right,y+132,196,error?"Config error - reopen":"Saved on change - restart required",null);
        }else{
            class_7172<?>[] options=switch(tab){
                case 0 -> new class_7172<?>[]{o.method_42503(),o.method_42510(),o.method_42473(),o.method_42524(),o.method_42433()};
                case 1 -> new class_7172<?>[]{o.method_42528(),o.method_41792(),o.method_42435(),o.method_41805()};
                case 2 -> new class_7172<?>[]{o.method_42517(),o.method_42475(),o.method_61970()};
                default -> new class_7172<?>[]{o.method_41798()};
            };
            for(int i=0;i<options.length;i++)method_37063(options[i].method_18520(o,right,y+i*22,196));
            if(tab==3){
                button(right,y+22,196,"Renderer: change in launcher",null);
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
