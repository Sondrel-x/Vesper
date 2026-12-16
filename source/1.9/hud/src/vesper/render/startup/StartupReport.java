package vesper.render.startup;

import com.google.gson.*;

/** One launch. History is oldest first and includes the latest snapshot exactly once. */
public final class StartupReport{
    private final JsonObject latest=new JsonObject(),marks=new JsonObject(),phases=new JsonObject();
    private final JsonArray history=new JsonArray(),reloads=new JsonArray();

    public StartupReport(long start,String previous){
        try{
            JsonArray old=JsonParser.parseString(previous).getAsJsonObject().getAsJsonArray("history");
            if(old!=null)for(JsonElement entry:old){
                if(!entry.isJsonObject())continue;
                JsonObject launch=entry.getAsJsonObject();
                if(!launch.has("jvmStartEpochMs")||!launch.has("milestonesMs"))continue;
                history.add(launch);
                if(history.size()>9)history.remove(0);
            }
        }catch(JsonParseException|IllegalStateException|ClassCastException ignored){}
        latest.addProperty("jvmStartEpochMs",start);
        latest.add("milestonesMs",marks);
        latest.add("phasesMs",phases);
        latest.add("reloadsMs",reloads);
        history.add(latest);
    }

    public boolean mark(String name,long ms){
        if(marks.has(name))return false;
        marks.addProperty(name,ms);
        if(name.equals("clientInit"))phases.addProperty("jvmToClientInit",ms);
        phase("clientInit","loadFinished","initToLoad");
        phase("loadFinished","firstScreen","loadToScreen");
        phase("worldJoin","playerFrame","joinToPlayerFrame");
        return true;
    }

    private void phase(String from,String to,String key){
        if(!marks.has(from)||!marks.has(to))return;
        long elapsed=marks.get(to).getAsLong()-marks.get(from).getAsLong();
        if(elapsed>=0)phases.addProperty(key,elapsed);
    }

    public void reload(long durationMs){reloads.add(durationMs);}
    public String summary(){return phases.toString()+" ms";}

    public String json(){
        JsonObject root=new JsonObject();
        root.add("latest",latest);
        root.add("history",history);
        return root.toString();
    }
}
