package vesper.play;

import net.minecraft.*;

/** What the main menu needs from Minecraft's title screen. TitleMixin implements it. */
public interface TitleHost {
    void vesperAdd(class_339 widget);
    void vesperRemove(class_339 widget);
    /** Builds the screen again, as after a resize. */
    void vesperRebuild();
    /** Why this account cannot play multiplayer, or null. */
    class_2561 vesperNoMultiplayer();
}
