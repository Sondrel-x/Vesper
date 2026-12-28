package vesper.play;
record SettingsRoutes(String section,String tab){
    static SettingsRoutes resolve(VesperScreenId id){
        return switch(id){
            case VIDEO_SETTINGS->new SettingsRoutes("Video","Advanced");
            case SOUND_OPTIONS->new SettingsRoutes("Sound","Mixer");
            case CONTROLS_HUB,MOUSE_SETTINGS->new SettingsRoutes("Controls","Mouse");
            case SKIN_CUSTOMIZATION->new SettingsRoutes("Skin","Layers");
            case CHAT_SETTINGS->new SettingsRoutes("Chat","Advanced");
            case ACCESSIBILITY_OPTIONS->new SettingsRoutes("Accessibility","Effects");
            case ONLINE_OPTIONS->new SettingsRoutes("Online","Privacy");
            case FONT_SETTINGS->new SettingsRoutes("Language","Fonts");
            case IRIS_SHADERS->new SettingsRoutes("Shaders","General");
            case SODIUM_VIDEO->new SettingsRoutes("Video","Performance");
            default->null;
        };
    }
}
