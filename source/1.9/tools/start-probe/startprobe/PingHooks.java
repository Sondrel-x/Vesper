package startprobe;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Developer tool: latencyprobe's ping hooks in the game's own classes, without starting the game and without a network. The real
 * mixin library changes the game's keepalive handler and player entry, then PingRun calls them (vesper.engine.PingRun).
 * Argument: "on" (latencyprobe=on), or "auto" for the defaults, where no hook may be in either class.
 * Class path as for StartProbe, plus the game's other libraries (its registries are loaded): logging, jtracy, netty, log4j,
 * commons-lang3, lz4-java. Exit code 0 = as expected, 1 = not.
 */
public final class PingHooks{
    private PingHooks(){}

    public static void main(String[] args) throws Throwable{
        String how=args[0];
        Path dir=Files.createTempDirectory("vesper-ping-"+how);
        Files.createDirectory(dir.resolve("config"));
        Files.writeString(dir.resolve("config/vesper-engine.properties"),"latencyprobe="+how+"\n");
        StartProbe.fabric(dir,false,null);

        GameLoader loader=new GameLoader();
        Service.game=loader;
        Thread.currentThread().setContextClassLoader(loader);
        MixinBootstrap.init();
        var transformer=Service.transformer();
        // Fabric does this for every mod. ArrivalMixin wraps a method.
        Class.forName("com.llamalad7.mixinextras.MixinExtrasBootstrap").getMethod("init").invoke(null);
        Mixins.addConfiguration("vesper-engine.mixins.json");
        var phase=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null,MixinEnvironment.Phase.INIT);
        phase.invoke(null,MixinEnvironment.Phase.DEFAULT);
        loader.mixins=transformer;
        try{
            Class.forName("vesper.engine.PingRun",true,loader).getMethod("run",boolean.class).invoke(null,how.equals("on"));
        }catch(InvocationTargetException e){
            System.out.println("FAIL "+e.getCause());
            e.getCause().printStackTrace(System.out);
            Runtime.getRuntime().halt(1);
        }
        System.out.println("ping hooks \""+how+"\": as expected");
        Runtime.getRuntime().halt(0);
    }
}
