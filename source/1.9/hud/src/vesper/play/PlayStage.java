package vesper.play;

import net.minecraft.*;

public final class PlayStage extends class_437 implements TitleHost {
    private final class_442 title;
    private final TitleHost parent;
    private final PlayMenu menu;
    public PlayStage(class_442 title,TitleHost parent){
        super(class_2561.method_43470("Vesper Play"));
        Scene.scan();this.title=title;this.parent=parent;menu=new PlayMenu(this,title,this);
    }
    static final java.util.List<String> titles=java.util.List.of("Play","Wardrobe","Mods","Social","Settings");
    void quick(boolean multiplayer){menu.chooseTab(multiplayer);field_22787.method_1507(this);}
    void all(boolean multiplayer){menu.all(multiplayer);}
    void options(){menu.vanillaOptions();}
    void navigate(String name){
        switch(name){
            case "Play" -> field_22787.method_1507(this);
            case "Wardrobe" -> field_22787.method_1507(new vesper.cosmetics.WardrobeScreen(this));
            case "Mods" -> field_22787.method_1507(ModsScreen.open(this));
            case "Social" -> field_22787.method_1507(new SocialHub(this));
            case "Settings" -> {
                if(MenuLook.choices().vesper(MenuChoices.Surface.SETTINGS))field_22787.method_1507(new SettingsHub(this));
                else options();
            }
        }
    }
    public void vesperAdd(class_339 w){method_37063(w);}
    public void vesperRemove(class_339 w){method_37066(w);}
    public void vesperRebuild(){method_41843();}
    public class_2561 vesperNoMultiplayer(){return parent.vesperNoMultiplayer();}
    @Override public boolean method_25422(){return false;}
    @Override protected void method_25426(){menu.init();}
    @Override protected void method_48640(){method_41843();}
    @Override public void method_25393(){
        if(MenuLook.nativeEssential()){field_22787.method_1507(title);return;}
        if(!menu.showing()){
            if(MenuLook.choices().vesper(MenuChoices.Surface.MAIN)&&PlayLayout.fits(field_22789,field_22790))MenuLook.broken=true;
            field_22787.method_1507(title);return;
        }
        menu.tick();
    }
    @Override public void method_25432(){menu.close();Scene.close();}
    @Override public boolean method_25401(double x,double y,double dx,double dy){return menu.scroll(x,y,dy)||super.method_25401(x,y,dx,dy);}
    @Override public void method_25420(class_332 g,int x,int y,float dt){
        if(!Scene.draw(g,field_22789,field_22790,x,y))method_57728(g,dt);
    }
    @Override public void method_25394(class_332 g,int x,int y,float dt){
        menu.background(g);super.method_25394(g,x,y,dt);
    }
}
