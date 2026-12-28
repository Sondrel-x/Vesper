package vesper.play;

import net.minecraft.class_437;

/**
 * The Play panel has a Replays tab only when an installed replay mod is supported here. Vesper records nothing itself, and no
 * provider is built in: none has been checked with 1.21.11 yet. A replay mod's own title button stays visible either way.
 */
public final class Replays {
    public interface Provider {
        String name();
        /** Asked each time the main menu opens. */
        boolean available();
        /** Open the provider's own list; "back" must return to parent. */
        void open(class_437 parent);
    }
    private static Provider provider;
    private Replays(){}
    public static void provide(Provider p){provider=p;}
    static Provider present(){
        try{return provider!=null&&provider.available()?provider:null;}
        catch(RuntimeException|LinkageError e){System.err.println("Vesper menus: replay provider left out: "+e);provider=null;return null;}
    }
}
