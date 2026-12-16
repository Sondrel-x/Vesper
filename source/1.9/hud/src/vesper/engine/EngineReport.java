package vesper.engine;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class EngineReport implements ClientModInitializer{
    static JsonObject json(Map<String,Modules.State> states){
        JsonObject root=new JsonObject(),modules=new JsonObject();
        root.add("modules",modules);
        states.forEach((id,state)->{
            JsonObject entry=new JsonObject();
            entry.addProperty("state",state.label());
            entry.addProperty("reason",state.reason());
            modules.add(id,entry);
        });
        return root;
    }
    @Override public void onInitializeClient(){
        var states=Modules.STARTUP;
        StringJoiner line=new StringJoiner(", ");
        states.forEach((id,s)->line.add(id+"="+s.label()+" ("+s.reason()+")"));
        System.out.println("Vesper engine: "+line.setEmptyValue("no modules"));
        try{
            Files.writeString(FabricLoader.getInstance().getGameDir().resolve("vesper-engine.json"),json(states).toString());
        }catch(IOException|SecurityException e){
            System.err.println("Vesper engine: cannot write report: "+e);
        }
    }
}
