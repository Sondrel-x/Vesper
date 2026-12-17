package vesper.engine;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

/** Invoked only at device/pool setup or a Voxy configuration change, never per job. */
public final class ThreadPlanHook {
    private ThreadPlanHook() {}
    private static final int CPUs=Runtime.getRuntime().availableProcessors();
    private static ThreadPlan plan=ThreadPlan.choose(CPUs,"");
    private static String gpu;
    private static final Map<String,Integer> chosen=new TreeMap<>();
    private static JsonObject snapshot;
    private static Path output;

    public static synchronized void renderer(String renderer) {
        if(renderer==null||renderer.isBlank())return;
        plan=ThreadPlan.choose(CPUs,renderer);
        gpu=renderer;
        refresh();
    }

    public static synchronized int limit(String pool,int stock) {
        if(stock<=0)return stock;
        try {
            FabricLoader loader=FabricLoader.getInstance();
            boolean auto=switch(pool) {
                case "sodium" -> gpu!=null&&version(loader,"sodium","0.8.12+mc1.21.11");
                case "scalablelux" -> !loader.isModLoaded("c2me")
                        &&version(loader,"scalablelux","0.1.6+fabric.c25518a");
                case "c2me" -> version(loader,"c2me","0.4.0-alpha.0.28+1.21.11")
                        &&automaticC2me(loader.getConfigDir().resolve("c2me.toml"));
                case "voxyService" -> gpu!=null&&version(loader,"voxy","0.2.16-beta")
                        &&Integer.getInteger("vesper.adaptiveTerrain",0)<=0&&stock==voxyDefault();
                default -> false;
            };
            if(!auto)return stock;
            int result=Math.min(stock,plan.ceiling(pool));
            if(!Objects.equals(chosen.put(pool,result),result))refresh();
            return result;
        } catch(ReflectiveOperationException|IOException|RuntimeException|LinkageError unavailable) {
            return stock;
        }
    }

    private static boolean version(FabricLoader loader,String id,String version) {
        return loader.getModContainer(id).map(mod->mod.getMetadata().getVersion().getFriendlyString())
                .filter(version::equals).isPresent();
    }

    // The config stores a number even for auto. Compare against Voxy's own topology
    // (physical cores where available), not Runtime's logical processor count.
    private static int voxyDefault() throws ReflectiveOperationException {
        Class<?> layout=Class.forName("me.cortex.voxy.common.util.cpu.CpuLayout");
        int cores=(int)layout.getMethod("getCoreCount").invoke(null);
        return Math.max(1,cores*2/3);
    }

    private static boolean automaticC2me(Path path) throws IOException {
        String prefix="c2me.base.config.override.";
        if(System.getProperty(prefix+"globalExecutorParallelism")!=null
                ||System.getProperty(prefix+"defaultGlobalExecutorParallelismExpression")!=null)return false;
        return Files.notExists(path)||defaultSettings(Files.readAllLines(path));
    }

    /** Accept only the generated default markers. Leave unfamiliar formatting and custom expressions alone. */
    static boolean defaultSettings(List<String> lines) {
        for(String line:lines) {
            String s=line.strip();
            if(s.startsWith("#"))continue;
            if((s.contains("globalExecutorParallelism")||s.contains("defaultGlobalExecutorParallelismExpression"))
                    &&!s.matches("(globalExecutorParallelism|defaultGlobalExecutorParallelismExpression)\\s*=\\s*\"default\""))
                return false;
        }
        return true;
    }

    // EngineReport precedes GPU/world creation and has no shutdown writer with only
    // threadplan active. Refresh its snapshot on first observation or a changed count.
    public static synchronized void report(JsonObject root,Path path) {
        snapshot=root;
        output=path;
        describe(root.getAsJsonObject("modules").getAsJsonObject("threadplan"),plan,gpu,chosen);
    }

    private static void refresh() {
        if(snapshot==null)return;
        try {
            report(snapshot,output);
            Files.writeString(output,snapshot.toString());
        } catch(IOException|RuntimeException ignored) {
            // A read-only game directory must not affect worker startup.
        }
    }

    static void describe(JsonObject entry,ThreadPlan plan,String renderer,Map<String,Integer> counts) {
        if(entry==null)return;
        entry.addProperty("processors",plan.processors());
        if(renderer!=null) {
            entry.addProperty("renderer",renderer);
            entry.addProperty("tier",plan.tier().name());
        }
        counts.forEach(entry::addProperty);
        entry.addProperty("state",counts.isEmpty()?"off":"on");
        entry.addProperty("reason",counts.isEmpty()?"no automatic pool observed":"automatic worker limits");
    }
}
