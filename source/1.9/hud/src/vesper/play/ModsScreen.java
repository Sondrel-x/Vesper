package vesper.play;

import java.lang.reflect.Method;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/** "Mods" in the top bar: Mod Menu's page when it is installed, otherwise a plain list of what this profile has loaded. */
final class ModsScreen extends VesperScreen {
    private static boolean looked;
    private static Method modMenu;
    private final List<String[]> mods=new ArrayList<>();
    private int first,rows;

    private ModsScreen(class_437 parent){
        super("Mods",parent);
        for(var mod:FabricLoader.getInstance().getAllMods()){
            var m=mod.getMetadata();
            if(mod.getContainingMod().isEmpty()&&!m.getType().equals("builtin"))mods.add(new String[]{m.getName(),m.getVersion().getFriendlyString()});
        }
        mods.sort(Comparator.comparing(m->m[0],String.CASE_INSENSITIVE_ORDER));
    }
    static class_437 open(class_437 parent){
        if(modMenu())try{
            if(modMenu.invoke(null,parent) instanceof class_437 page)return page;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){System.err.println("Vesper menus: Mod Menu's page did not open: "+e);modMenu=null;}
        return new ModsScreen(parent);
    }
    /** Mod Menu's public API: ModMenuApi.createModsScreen(previous screen). */
    static boolean modMenu(){
        if(!looked){
            looked=true;
            if(FabricLoader.getInstance().isModLoaded("modmenu"))try{
                modMenu=Class.forName("com.terraformersmc.modmenu.api.ModMenuApi").getMethod("createModsScreen",class_437.class);
            }catch(ReflectiveOperationException|LinkageError e){System.err.println("Vesper menus: this Mod Menu is not supported, showing a plain list: "+e);}
        }
        return modMenu!=null;
    }

    @Override protected void method_25426(){
        var p=page(316,224);
        rows=Math.max(1,(p.h()-60)/11);
        first=Math.clamp(first,0,Math.max(0,mods.size()-1)/rows*rows);
        int w=(p.w()-28)/3,x=p.x()+10,y=p.bottom()-28;
        button(x,y,w,"Previous",()->{first-=rows;method_41843();}).field_22763=first>0;
        button(x+w+4,y,w,"Next",()->{first+=rows;method_41843();}).field_22763=first+rows<mods.size();
        button(x+2*(w+4),y,w,"Done",this::method_25419).primary=true;
    }
    /** The narrator reads the visible part of the list. */
    @Override public class_2561 method_25435(){
        var s=new StringBuilder("Mods");
        for(int i=first;i<Math.min(mods.size(),first+rows);i++)s.append(". ").append(mods.get(i)[0]);
        return class_2561.method_43470(s.toString());
    }
    @Override protected void content(class_332 g){
        String count=mods.size()+" loaded";
        text(g,count,page.right()-10-field_22793.method_1727(count),page.y()+9,0xffb9aec8);
        for(int i=0;i<rows&&first+i<mods.size();i++){
            var m=mods.get(first+i);
            int y=page.y()+26+i*11,half=page.w()*3/5;
            text(g,PlayButton.fit(m[0],half-14),page.x()+10,y,0xffe8def4);
            text(g,PlayButton.fit(m[1],page.w()-half-10),page.x()+half,y,0xff9a90a8);
        }
    }
}
