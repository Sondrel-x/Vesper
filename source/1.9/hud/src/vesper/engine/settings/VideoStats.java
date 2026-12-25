package vesper.engine.settings;

import com.google.gson.JsonObject;

public final class VideoStats {
    public static volatile int opens, builds, failures, sodiumPageOpens, replacements;
    private boolean opened;

    /** The screen or one of its hooks failed: the hooks stand down for this session and the game shows its own screens. */
    public static volatile boolean broken;
    public static void broke(Throwable error){
        failures++;
        broken=true;
        vesper.engine.ModuleGuard.fail("videosettings","settings screen failed",error);
    }

    // One instance per screen. Resize, paging and tab changes rebuild the same screen.
    public void built(boolean sodiumPage){
        builds++;
        if(opened)return;
        opened=true;
        if(sodiumPage)sodiumPageOpens++;
        else replacements++;
        opens++;
    }

    public static void report(JsonObject root){
        JsonObject modules=root.getAsJsonObject("modules");
        if(modules==null)return;
        JsonObject entry=modules.getAsJsonObject("videosettings");
        if(entry==null||!entry.has("state")||!"on".equals(entry.get("state").getAsString()))return;
        entry.addProperty("engaged",opens>0&&failures==0);
        entry.addProperty("screenBuilds",builds);
        entry.addProperty("screenOpens",opens);
        entry.addProperty("sodiumPageOpens",sodiumPageOpens);
        entry.addProperty("videoReplacements",replacements);
        entry.addProperty("failures",failures);
        if(VideoStore.active!=null)entry.addProperty("backend",VideoStore.active.id);
        entry.addProperty("choicesCarried",VideoStore.carried);
        if(VideoStore.error!=null)entry.addProperty("carryError",VideoStore.error);
        if(opens==0||failures!=0){
            entry.addProperty("state","off");
            entry.addProperty("reason",failures!=0?"settings failed":"no settings screen built");
        }
    }
}
