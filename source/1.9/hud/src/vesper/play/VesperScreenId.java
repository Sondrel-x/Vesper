package vesper.play;
import static vesper.play.MenuChoices.Surface.*;
public enum VesperScreenId {
 MAIN_MENU(MAIN), PAUSE_MENU(PAUSE), OPTIONS_HUB(SETTINGS), MULTIPLAYER_BROWSER(SERVERS), SINGLEPLAYER_BROWSER(WORLDS),
 MODS_HUB,SOCIAL_HUB,WARDROBE,VIDEO_SETTINGS,SOUND_OPTIONS,CONTROLS_HUB,MOUSE_SETTINGS,KEY_BINDS,SKIN_CUSTOMIZATION,
 LANGUAGE_SELECT,FONT_SETTINGS,CHAT_SETTINGS,ONLINE_OPTIONS,RESOURCE_PACKS,ACCESSIBILITY_OPTIONS,TELEMETRY_INFO,CREDITS,
 SODIUM_VIDEO,IRIS_SHADERS,MOD_CONFIG;
 final MenuChoices.Surface legacy;
 VesperScreenId(){this(null);}
 VesperScreenId(MenuChoices.Surface s){legacy=s;}
 static VesperScreenId of(MenuChoices.Surface s){
    if(s==null)return null;
    for(var id:values())if(id.legacy==s)return id;
    return null;
 }
}
