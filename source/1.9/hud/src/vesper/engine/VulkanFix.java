package vesper.engine;

import com.google.gson.JsonObject;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Optional audit of real plugin decisions. The compatibility guard itself is unconditional. */
final class VulkanFix {
    static final VulkanFix STARTUP=new VulkanFix();
    private final Set<String> skipped=ConcurrentHashMap.newKeySet();

    void skipped(String name) { skipped.add(name); }

    Modules.State report(JsonObject entry,Environment.Profiles profiles) {
        entry.addProperty("sodiumMixinsSkipped",skipped.size());
        if(profiles.failure()!=null)return new Modules.State(false,"environment detection failed");
        if(!Environment.NOT_SODIUM_RENDER.contains(profiles.detected()))
            return new Modules.State(false,"requires VulkanMod");
        if(!skipped.contains(Environment.UPLOAD_MIXIN)||!skipped.contains("vesper.engine.mixin.uploadbudget.UploadMixin"))
            return new Modules.State(false,"missing upload hook exclusions");
        return new Modules.State(true,"VulkanMod upload hooks excluded");
    }
}
