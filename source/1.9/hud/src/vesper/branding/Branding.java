package vesper.branding;

public final class Branding {
    public static final String TITLE=title(System.getProperty("vesper.clientVersion",""),
        System.getProperty("vesper.gameVersion",""));
    public static final boolean LOADING=TITLE!=null&&Boolean.getBoolean("vesper.loading");

    public static String title(String client,String game){
        client=client.replace("%20"," ");
        if(!client.matches("[0-9][A-Za-z0-9. +_-]{0,47}")||!game.matches("[0-9][A-Za-z0-9._-]{0,31}"))return null;
        return "Vesper "+client+" - Minecraft "+game;
    }
}
