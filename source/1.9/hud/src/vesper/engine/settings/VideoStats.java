package vesper.engine.settings;

import com.google.gson.JsonObject;

public final class VideoStats {
    public static volatile int opens, builds, failures, sodiumPageOpens, replacements;
    private boolean opened;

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
