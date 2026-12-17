package vesper.engine;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class EngineReport implements ClientModInitializer{
    static JsonObject json(Map<String,Modules.State> states){
        return json(states,null);
    }
    static JsonObject json(Map<String,Modules.State> states,TaskBudget budget){
        JsonObject root=new JsonObject(),modules=new JsonObject();
        root.add("modules",modules);
        states.forEach((id,state)->{
            JsonObject entry=new JsonObject();
            if(id.equals("taskbudget")&&budget!=null){
                if(budget.failure!=null)state=new Modules.State(false,budget.failure);
                entry.addProperty("ceilingMs",budget.ceiling/1e6);
                entry.addProperty("framesBudgeted",budget.framesBudgeted);
                entry.addProperty("framesDeferred",budget.framesDeferred);
                entry.addProperty("tasksDeferred",budget.tasksDeferred);
                entry.addProperty("maxDeferralMs",budget.maxDeferralNs/1e6);
                entry.addProperty("fullDrainsByCap",budget.fullDrainsByCap);
                entry.addProperty("fullDrainsByVeto",budget.fullDrainsByVeto);
            }
            entry.addProperty("state",state.label());
            entry.addProperty("reason",state.reason());
            modules.add(id,entry);
        });
        return root;
    }
    @Override public void onInitializeClient(){
        var states=new LinkedHashMap<>(Modules.STARTUP);
        Path path=FabricLoader.getInstance().getGameDir().resolve("vesper-engine.json");
        TaskBudget budget=null;
        if(states.get("taskbudget").on()){
            try{
                budget=TaskBudgetHook.install();
            }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
                states.put("taskbudget",new Modules.State(false,"packet hook unavailable: "+e));
            }
        }
        StringJoiner line=new StringJoiner(", ");
        states.forEach((id,s)->line.add(id+"="+s.label()+" ("+s.reason()+")"));
        System.out.println("Vesper engine: "+line.setEmptyValue("no modules"));
        write(path,states,budget);
        if(budget!=null){
            TaskBudget counters=budget;
            // The local harness archives this file after process exit. No per-frame file I/O.
            try{
                Runtime.getRuntime().addShutdownHook(new Thread(()->write(path,states,counters),"Vesper engine report"));
            }catch(IllegalStateException|SecurityException e){
                System.err.println("Vesper engine: cannot register final report: "+e);
            }
        }
    }
    private static void write(Path path,Map<String,Modules.State> states,TaskBudget budget){
        try{
            Files.writeString(path,json(states,budget).toString());
        }catch(IOException|SecurityException e){
            System.err.println("Vesper engine: cannot write report: "+e);
        }
    }
}
