package startprobe;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Developer tool: the Play menu on Minecraft's own title screen without starting the game. The real mixin library puts
 * vesper-play.mixins.json into the game's classes; vesper.play.PlayRun then opens, clicks and draws them with a stand-in
 * client. No window, GPU, account or network. Argument: a folder for the pictures.
 * Class path: as for StartProbe, with mixinextras, the compiled HUD and hud/resources. See hud/PLAY-MENU.md.
 */
public final class PlayProbe {
    public static void main(String[] args) throws Throwable{
        // Minecraft asks Realms and its account services from many places. Nothing may leave this machine, whatever is touched.
        java.net.URL.setURLStreamHandlerFactory(protocol->!protocol.startsWith("http")?null:new java.net.URLStreamHandler(){
            @Override protected java.net.URLConnection openConnection(java.net.URL url){return refuse(url);}
            @Override protected java.net.URLConnection openConnection(java.net.URL url,java.net.Proxy proxy){return refuse(url);}
            private java.net.URLConnection refuse(java.net.URL url){
                new Exception("FAIL the probe tried to reach "+url.getHost()).printStackTrace(System.out);
                System.out.flush();
                Runtime.getRuntime().halt(1);
                return null;
            }
        });
        Path dir=Files.createTempDirectory("vesper-play"),pictures=Path.of(args[0]).toAbsolutePath();
        Files.createDirectory(dir.resolve("config"));
        Files.createDirectories(pictures);
        StartProbe.fabric(dir,false,null);
        GameLoader loader=new GameLoader();
        Service.game=loader;
        Thread.currentThread().setContextClassLoader(loader);
        MixinBootstrap.init();
        var transformer=Service.transformer();
        Class.forName("com.llamalad7.mixinextras.MixinExtrasBootstrap").getMethod("init").invoke(null);
        Mixins.addConfiguration("vesper-play.mixins.json");
        var phase=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null,MixinEnvironment.Phase.INIT);
        phase.invoke(null,MixinEnvironment.Phase.DEFAULT);
        loader.mixins=transformer;
        int code=0;
        try{Class.forName("vesper.play.PlayRun",true,loader).getMethod("run",Path.class,Path.class).invoke(null,dir,pictures);}
        catch(InvocationTargetException e){System.out.println("FAIL "+e.getCause());e.getCause().printStackTrace(System.out);code=1;}
        System.out.flush();
        Runtime.getRuntime().halt(code);
    }
}
