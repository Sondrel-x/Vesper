package vesper.engine;
import java.util.*;
import com.google.gson.JsonParser;

public final class EngineCheck{
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        Module m=new Module("particles","Particles",Set.of("particle_core"),true,Optional.empty());
        String master="vesper.engine",key=master+"."+m.id();
        Properties original=System.getProperties();
        System.setProperties((Properties)original.clone());
        try{
            System.clearProperty(master);
            System.clearProperty(key);
            System.clearProperty(master+".cullreuse");
            // Resolve the optional mod against a fake loader in LightBudgetCheck, even if
            // the launching shell has enabled the experiment via JAVA_TOOL_OPTIONS.
            System.clearProperty(master+".lightbudget");
            System.clearProperty(master+".farbudget");
            System.clearProperty(master+".frameclock");
            check(Modules.state(m,id->false).on());
            System.setProperty(key,"auto");
            var provided=Modules.state(m,"particle_core"::equals);
            check(provided.equals(new Modules.State(false,"provided by particle_core")));
            System.setProperty(key,"off");
            check(!Modules.state(m,id->false).on());
            System.setProperty(key,"on");
            var on=Modules.state(m,id->false);
            check(on.equals(new Modules.State(true,"explicit on")));
            check(Modules.state(m,id->true).equals(new Modules.State(false,"conflicts with particle_core")));
            System.setProperty(master,"off");
            check(!Modules.state(m,id->false).on());

            EngineMixinPlugin plugin=new EngineMixinPlugin();
            plugin.onLoad("vesper.engine.mixin");
            check(!plugin.shouldApplyMixin("Target","vesper.engine.mixin.unknown.Test"));
            check(!plugin.shouldApplyMixin("Target","vesper.engine.mixin.lightbudget.LightQueueMixin"));
            String mixin="vesper.engine.mixin.particles.sub.Test";
            check(plugin.applies(mixin,Map.of(m.id(),on)));
            check(!plugin.applies(mixin,Map.of(m.id(),provided)));
            check(EngineReport.json(Map.of(m.id(),provided)).equals(JsonParser.parseString("""
                {"modules":{"particles":{"state":"off","reason":"provided by particle_core"}}}
                """)));
            check(EngineReport.json(Map.of()).equals(JsonParser.parseString("{\"modules\":{}}")));

            System.clearProperty(master);
            Module task=Modules.ALL.stream().filter(module->module.id().equals("taskbudget")).findFirst().orElseThrow();
            String taskMixin="vesper.engine.mixin.taskbudget.PacketApplyBatcherMixin";
            check(plugin.shouldApplyMixin("net.minecraft.class_11980",taskMixin)
                    =="on".equals(System.getProperty(master+".taskbudget")));
            for(String mode:List.of("auto","off","on")){
                System.setProperty(master+".taskbudget",mode);
                var state=Modules.state(task,id->false);
                check(plugin.applies(taskMixin,Map.of(task.id(),state))==mode.equals("on"));
            }
            TaskBudgetCheck.run();
            CullReuseCheck.run(plugin);
            LightBudgetCheck.run(plugin);
            FarBudgetCheck.run(plugin);
            EntityVisCheck.run();
            FrameClockCheck.run(plugin);
        }finally{System.setProperties(original);}
        System.out.println("Vesper engine modules verified.");
    }
}
