package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Environment profiles against fake loaders: the five profiles, the user's overrides (honoured only while the
 * environment module is on, and only ever adding exclusions), the VulkanMod exclusions for regionscan, renderstack and
 * frameclock's upload hook, the startup record and its report. No game, Sodium or VulkanMod required.
 */
final class ProfileCheck {
    private ProfileCheck() {}
    private static void check(boolean ok,String what) { if(!ok)throw new AssertionError(what); }
    private static Predicate<String> mods(String... ids) { return Set.of(ids)::contains; }
    private static EngineConfig config(String... lines) {
        List<String> keys=new ArrayList<>();
        keys.add(EngineConfig.MASTER);
        for(Module m:Modules.ALL)keys.add(m.id());
        return EngineConfig.parse(null,List.of(lines),keys);
    }
    private static Module module(String id) { return Modules.module(id).orElseThrow(); }
    private static final Function<String,Optional<String>> V1=id->Optional.of("1.0");

    static void run(EngineMixinPlugin plugin) {
        List<String> props=new ArrayList<>(List.of("vesper.engine","vesper.engine."+Environment.PROFILE_KEY,
                "vesper.engine."+Environment.FPSBOOST_KEY));
        for(Module m:Modules.ALL)props.add("vesper.engine."+m.id());
        Map<String,String> saved=new HashMap<>();
        for(String p:props) {
            String v=System.getProperty(p);
            if(v!=null)saved.put(p,v);
            System.clearProperty(p);
        }
        try {
            profiles();
            exclusions();
            mixins(plugin);
            vulkanHooks(plugin);
            record();
            settings();
        } finally {
            for(String p:props) {
                if(saved.containsKey(p))System.setProperty(p,saved.get(p)); else System.clearProperty(p);
            }
        }
        System.out.println("Vesper engine environment profiles verified.");
    }

    private static void vulkanHooks(EngineMixinPlugin plugin) {
        var vulkan=Environment.profiles(mods("vulkanmod"),config(),false);
        var sodium=Environment.profiles(mods("sodium"),config(),false);
        var forced=Modules.snapshot(Modules.ALL,m->new Modules.State(true,"forced"));
        var audit=new VulkanFix();
        check(!audit.report(new JsonObject(),vulkan).on(),"no plugin callbacks");
        for(String id:List.of("regionscan","renderstack","cullreuse","uploadbudget"))
            check(!Modules.state(module(id),mods("vulkanmod"),config(id+"=on")).on(),id+" requires Sodium");
        for(String hook:List.of("regionscan.ArenaMixin","regionscan.ResourcesMixin","regionscan.SectionCacheMixin",
                "renderstack.CuboidStackMixin","cullreuse.OcclusionCullerMixin","cullreuse.RenderSectionMixin",
                "frameclock.UploadMixin","uploadbudget.UploadMixin")) {
            String name="vesper.engine.mixin."+hook;
            String target="net.caffeinemc.mods.sodium.client.Test";
            check(!plugin.select(target,name,forced,vulkan,audit),"VulkanMod rejected "+name);
            check(plugin.select(target,name,forced,sodium,audit),"Sodium allowed "+name);
        }
        JsonObject entry=new JsonObject();
        check(audit.report(entry,vulkan).on()&&entry.get("sodiumMixinsSkipped").getAsInt()==8,"guard audit");
        check(plugin.select("net.minecraft.class_310","vesper.engine.mixin.latencyprobe.FrameMixin",
                forced,vulkan,audit),"vanilla latency hook");
    }
    private static void profiles() {
        check(Environment.classify(mods())==Environment.Profile.STANDALONE,"standalone");
        check(Environment.classify(mods("sodium"))==Environment.Profile.SODIUM,"sodium");
        check(Environment.classify(mods("vulkanmod"))==Environment.Profile.VULKANMOD,"vulkanmod");
        check(Environment.classify(mods("sodium","vulkanmod"))==Environment.Profile.BOTH,"both");
        // Bridge is detected only through a bridge mod id next to VulkanMod (none ships yet), or chosen by override.
        for(String bridge:Environment.BRIDGE_MODS) {
            check(Environment.classify(mods("vulkanmod",bridge))==Environment.Profile.BRIDGE,"bridge "+bridge);
            check(Environment.classify(mods("vulkanmod","sodium",bridge))==Environment.Profile.BRIDGE,"bridge+sodium "+bridge);
            check(Environment.classify(mods(bridge))!=Environment.Profile.BRIDGE,"bridge without VulkanMod");
        }
        check(Environment.Profile.values().length==5,"five profiles");
        List<String> values=new ArrayList<>(List.of("auto"));
        for(Environment.Profile p:Environment.Profile.values()) {
            check(Environment.Profile.of(p.id).orElseThrow()==p,"round trip "+p.id);
            values.add(p.id);
        }
        check(List.copyOf(Environment.PROFILE_VALUES).equals(values),"profile values");
        check(Environment.Profile.of("auto").isEmpty()&&Environment.Profile.of("").isEmpty(),"auto is no override");

        // Guarded detection: a loader that throws means every profile's exclusions apply.
        var broken=Environment.profiles(id->{throw new IllegalStateException("loader gone");},config(),false);
        check(broken.failure()!=null&&broken.any(Environment.NOT_SODIUM_RENDER),"failure is most restrictive");
        check(broken.effective().equals(EnumSet.allOf(Environment.Profile.class)),"failure covers all profiles");
        check(broken.why(Environment.NOT_SODIUM_RENDER,"x").contains("detection failed"),"failure reason");

        var sodium=Environment.profiles(mods("sodium"),config(),false);
        check(sodium.failure()==null&&sodium.override()==null&&!sodium.any(Environment.NOT_SODIUM_RENDER),"sodium profile");
        check(sodium.why(Environment.NOT_SODIUM_RENDER,"x")==null,"sodium excludes nothing");
        // Not honoured: the override is read only while the environment module is on.
        var ignored=Environment.profiles(mods("sodium"),config("environment.profile=vulkanmod"),false);
        check(ignored.override()==null&&!ignored.any(Environment.NOT_SODIUM_RENDER),"override ignored while off");
        var honoured=Environment.profiles(mods("sodium"),config("environment.profile=vulkanmod"),true);
        check(honoured.override()==Environment.Profile.VULKANMOD&&honoured.any(Environment.NOT_SODIUM_RENDER),"override honoured");
        check(honoured.effective().equals(EnumSet.of(Environment.Profile.SODIUM,Environment.Profile.VULKANMOD)),"override adds");
        check(Environment.profiles(mods("sodium"),config("environment.profile=auto"),true).override()==null,"auto override");
    }

    private static void exclusions() {
        check(Environment.MODULE_EXCLUSIONS.keySet().equals(Set.of("regionscan","renderstack")),"excluded modules");
        for(String id:Environment.MODULE_EXCLUSIONS.keySet())check(Modules.module(id).isPresent(),"registered "+id);
        check(Environment.NOT_SODIUM_RENDER.equals(EnumSet.of(Environment.Profile.VULKANMOD,Environment.Profile.BOTH,
                Environment.Profile.BRIDGE)),"VulkanMod, Both and Bridge");

        Module env=module(Environment.ID), render=module("renderstack"), region=module("regionscan");
        // The environment module itself: off by default and under auto, on only when asked; never excluded.
        for(Predicate<String> loaded:List.of(mods(),mods("sodium"),mods("vulkanmod"),mods("sodium","vulkanmod"))) {
            check(!Modules.state(env,loaded,config()).on(),"environment off by default");
            check(Modules.state(env,loaded,config("environment=on")).equals(new Modules.State(true,"config on")),"environment on");
            // Every module stays off by default in every profile, the environment overrides included.
            for(Module m:Modules.ALL) {
                check(!Modules.state(m,loaded,config()).on(),m.id()+" off by default");
                check(!Modules.state(m,loaded,config("environment=on","environment.profile=sodium")).on()||m.id().equals(Environment.ID),
                        m.id()+" not switched on by a profile override");
            }
        }

        EngineConfig forced=config("renderstack=on");
        check(Modules.state(render,mods("sodium"),forced).equals(new Modules.State(true,"config on")),"renderstack on Sodium");
        check(Modules.state(render,mods("vulkanmod"),forced).equals(new Modules.State(false,"requires Sodium")),"renderstack VulkanMod");
        var both=Modules.state(render,mods("sodium","vulkanmod"),forced);
        check(!both.on()&&both.reason().equals("renderstack excluded in both profile (Sodium render path not drawing)"),"renderstack Both");
        // Overrides: honoured only with environment=on, and only ever switch hooks off.
        check(Modules.state(render,mods("sodium"),config("renderstack=on","environment.profile=vulkanmod")).on(),"ignored override");
        var overridden=Modules.state(render,mods("sodium"),config("renderstack=on","environment=on","environment.profile=vulkanmod"));
        check(!overridden.on()&&overridden.reason().equals("renderstack excluded by environment.profile=vulkanmod"),"override off");
        check(!Modules.state(render,mods("sodium"),config("renderstack=on","environment=on","environment.profile=bridge")).on(),"bridge");
        check(!Modules.state(render,mods("sodium","vulkanmod"),config("renderstack=on","environment=on","environment.profile=sodium")).on(),
                "an override never removes the detected profile");
        check(Modules.state(render,mods("sodium"),config("renderstack=on","environment=on","environment.profile=standalone")).on(),
                "standalone override excludes nothing");
        // A -D flag beats the file, as for module switches.
        System.setProperty("vesper.engine."+Environment.PROFILE_KEY,"both");
        check(!Modules.state(render,mods("sodium"),config("renderstack=on","environment=on")).on(),"-D override");
        System.setProperty("vesper.engine.environment","off");
        check(Modules.state(render,mods("sodium"),config("renderstack=on","environment=on")).on(),"-D environment off");
        System.clearProperty("vesper.engine.environment");
        System.clearProperty("vesper.engine."+Environment.PROFILE_KEY);
        // A forced -D on is still excluded: the hook would target a render path VulkanMod replaced.
        System.setProperty("vesper.engine.renderstack","on");
        check(!Modules.state(render,mods("sodium","vulkanmod"),config()).on(),"-D on excluded under Both");
        System.clearProperty("vesper.engine.renderstack");

        // regionscan: excluded before its Sodium version is read (no Fabric loader needed on this path).
        EngineConfig regionOn=config("regionscan=on");
        check(Modules.state(region,mods("vulkanmod"),regionOn).equals(new Modules.State(false,"requires Sodium")),"regionscan VulkanMod");
        var regionBoth=Modules.state(region,mods("sodium","vulkanmod"),regionOn);
        check(!regionBoth.on()&&regionBoth.reason().startsWith("regionscan excluded in both profile"),"regionscan Both");
        check(Modules.state(module("cullreuse"),mods("sodium","vulkanmod"),config("cullreuse=on"))
                .equals(new Modules.State(false,"conflicts with vulkanmod")),"cullreuse unchanged");
        check(Environment.exclusion("frameclock",Environment.profiles(mods("vulkanmod"),config(),false))==null,"frameclock module stays");

        // Auto reasons name the profile (diagnostic only).
        check(Modules.state(render,mods("sodium","vulkanmod"),config()).reason().contains("profile=both"),"auto reason profile");
    }

    private static void mixins(EngineMixinPlugin plugin) {
        String upload=Environment.UPLOAD_MIXIN, frame="vesper.engine.mixin.frameclock.FrameMixin";
        check(upload.equals("vesper.engine.mixin.frameclock.UploadMixin"),"upload mixin name");
        check(Environment.MIXIN_EXCLUSIONS.keySet().equals(Set.of(upload)),"mixin exclusions");
        var on=Map.of("frameclock",new Modules.State(true,"explicit on"));
        var off=Map.of("frameclock",new Modules.State(false,"explicit off"));
        var standalone=Environment.profiles(mods(),config(),false);
        var sodium=Environment.profiles(mods("sodium"),config(),false);
        var vulkan=Environment.profiles(mods("vulkanmod"),config(),false);
        var both=Environment.profiles(mods("sodium","vulkanmod"),config(),false);
        var overridden=Environment.profiles(mods("sodium"),config("environment.profile=bridge"),true);
        var failed=new Environment.Profiles(Environment.Profile.STANDALONE,null,"boom");
        check(plugin.applies(upload,on,sodium)&&plugin.applies(upload,on,standalone),"upload on Sodium");
        check(!plugin.applies(upload,on,vulkan)&&!plugin.applies(upload,on,both),"upload skipped under VulkanMod");
        check(!plugin.applies(upload,on,overridden),"upload skipped by override");
        check(!plugin.applies(upload,on,failed),"upload skipped when detection failed");
        check(plugin.applies(frame,on,vulkan)&&plugin.applies(frame,on,both)&&plugin.applies(frame,on,failed),"other hooks stay");
        check(!plugin.applies(upload,off,sodium)&&!plugin.applies(frame,off,sodium),"module off wins");
        check(plugin.applies(upload,on)&&plugin.applies(upload,on,null),"no environment: module decision only");
        check(!plugin.applies("vesper.engine.mixin.renderstack.Test",Map.of("renderstack",new Modules.State(false,"x")),sodium),
                "module decision first");
    }

    private static void record() {
        var fps=Environment.detect(mods("sodium","scalablelux","krypton","c2me"),V1,config(),false,null);
        JsonObject json=fps.json();
        check(fps.failure==null&&fps.fpsBoost&&fps.fpsBoostSource.startsWith("signature"),"FPS Boost by signature");
        check(json.get("profile").getAsString().equals("sodium")&&!json.has("override")&&!json.has("failure"),"record profile");
        check(json.getAsJsonArray("profiles").size()==1,"one effective profile");
        JsonObject overlay=json.getAsJsonObject("overlay");
        check(overlay.get("scalablelux").getAsBoolean()&&overlay.get("krypton").getAsBoolean()&&!overlay.get("voxy").getAsBoolean(),"overlay");
        check(overlay.keySet().equals(new HashSet<>(Environment.OVERLAY_MODS)),"overlay flags");
        check(json.getAsJsonObject("versions").get("sodium").getAsString().equals("1.0")
                &&!json.getAsJsonObject("versions").has("vulkanmod"),"versions of loaded mods only");
        check(json.getAsJsonArray("adapters").size()==Environment.ADAPTERS.size(),"adapters listed");
        for(var a:json.getAsJsonArray("adapters"))check(!a.getAsJsonObject().get("match").getAsBoolean(),"1.0 matches no pin");
        check(json.getAsJsonObject("excludedModules").size()==0&&json.getAsJsonArray("excludedMixins").isEmpty(),"Sodium excludes nothing");

        check(Environment.detect(mods("sodium"),V1,config(),false,"fps-boost").fpsBoostSource.equals("preset fps-boost"),"preset");
        check(!Environment.detect(mods("scalablelux","krypton","c2me"),V1,config(),false,"quality").fpsBoost,"preset beats signature");
        check(!Environment.detect(mods("scalablelux","krypton"),V1,config(),false,"").fpsBoost,"partial signature");
        var forcedOff=config("environment.fpsboost=off");
        check(!Environment.detect(mods("sodium"),V1,forcedOff,true,"fps-boost").fpsBoost,"fpsboost override honoured");
        check(Environment.detect(mods("sodium"),V1,forcedOff,false,"fps-boost").fpsBoost,"fpsboost override ignored while off");
        check(Environment.detect(mods(),V1,config("environment.fpsboost=on"),true,null).fpsBoostSource.equals("environment.fpsboost=on"),"on");

        JsonObject both=Environment.detect(mods("sodium","vulkanmod"),V1,config(),false,null).json();
        check(both.get("profile").getAsString().equals("both"),"both record");
        check(both.getAsJsonObject("excludedModules").keySet().equals(Set.of("regionscan","renderstack")),"both excludes modules");
        JsonArray mixins=both.getAsJsonArray("excludedMixins");
        check(mixins.size()==1&&mixins.get(0).getAsString().equals(Environment.UPLOAD_MIXIN),"both excludes upload hook");

        var honoured=Environment.detect(mods("sodium"),V1,config("environment.profile=vulkanmod"),true,null);
        JsonObject h=honoured.json();
        check(h.get("override").getAsString().equals("vulkanmod")&&h.get("overridesHonoured").getAsBoolean(),"override recorded");
        check(h.getAsJsonArray("profiles").size()==2&&h.getAsJsonObject("excludedModules").get("renderstack").getAsString()
                .equals("renderstack excluded by environment.profile=vulkanmod"),"override exclusions recorded");
        check(!Environment.detect(mods("sodium"),V1,config("environment.profile=vulkanmod"),false,null).json().has("override"),"ignored");

        // Never throws: a broken loader or version lookup gives a failed record with every exclusion applied.
        var failed=Environment.detect(id->{throw new IllegalStateException("x");},V1,config(),true,null);
        check(failed.failure!=null&&failed.json().has("failure")&&failed.json().getAsJsonArray("profiles").size()==5,"failed record");
        check(failed.excludesMixin(Environment.UPLOAD_MIXIN),"failed record skips the upload hook");
        var noVersion=Environment.detect(mods("sodium"),id->{throw new IllegalStateException("y");},config(),false,null);
        check(noVersion.failure!=null,"failed version lookup");

        // Engagement: on only with a clean record built while the module was on.
        var on=new Modules.State(true,"config on");
        check(honoured.report(new JsonObject(),on).equals(on),"engaged");
        JsonObject entry=new JsonObject();
        honoured.report(entry,on);
        check(entry.get("profile").getAsString().equals("sodium")&&entry.get("adaptersChecked").getAsInt()==Environment.ADAPTERS.size(),"entry");
        var stale=fps.report(new JsonObject(),on);
        check(!stale.on()&&stale.reason().contains("before the module was on"),"record not honoured");
        var broken=failed.report(new JsonObject(),on);
        check(!broken.on()&&broken.reason().startsWith("environment detection failed"),"failure not engaged");
        var offState=new Modules.State(false,"explicit off");
        check(honoured.report(new JsonObject(),offState).equals(offState),"off passes through");

        JsonObject root=new JsonObject();
        EngineReport.environment(root,honoured);
        check(root.getAsJsonObject("environment").get("profile").getAsString().equals("sodium"),"report section");
        JsonObject missing=new JsonObject();
        EngineReport.environment(missing,null);
        check(missing.getAsJsonObject("environment").has("failure"),"missing record reported as failed");
        // The real startup record exists (whatever this JVM's loader said) and serialises.
        check(Modules.ENVIRONMENT!=null&&Modules.ENVIRONMENT.json().has("profile"),"startup record");
        // modules.environment in the real report: an explicit-off entry keeps its reason.
        check(EngineReport.json(Map.of(Environment.ID,offState)).getAsJsonObject("modules").getAsJsonObject(Environment.ID)
                .get("reason").getAsString().equals("explicit off"),"report off");
    }

    private static void settings() {
        String template=EngineConfig.template(Modules.ALL);
        check(template.contains("# environment.profile=auto|standalone|sodium|vulkanmod|both|bridge\n"),"template profile");
        check(template.contains("# environment.fpsboost=auto|off|on\n"),"template fpsboost");
        check(template.contains("environment=auto\n"),"template module");
        var cfg=config("environment.profile=Bridge","environment.fpsboost=on","environment.profile=gpu","environment.fpsboost=auto");
        check(cfg.values.get(Environment.PROFILE_KEY).equals("bridge"),"lower-cased profile");
        check(cfg.values.get(Environment.FPSBOOST_KEY).equals("auto"),"last fpsboost wins");
        check(cfg.ignored.size()==2&&cfg.ignored.get(0).startsWith("line 3: bad value for environment.profile (gpu), expected auto|"),
                "bad profile reported");
        check(config("environment.profile=on").ignored.size()==1,"on|off is not a profile");
        // Settings are known whatever module list the file was parsed against.
        check(EngineConfig.parse(null,List.of("environment.fpsboost=off"),List.of(EngineConfig.MASTER)).ignored.isEmpty(),"always known");
        JsonObject root=new JsonObject();
        System.setProperty("vesper.engine."+Environment.PROFILE_KEY,"vulkanmod");
        cfg.report(root);
        System.clearProperty("vesper.engine."+Environment.PROFILE_KEY);
        check(root.getAsJsonObject("config").getAsJsonObject("overrides").get(Environment.PROFILE_KEY).getAsString().equals("vulkanmod"),
                "-D setting reported");
    }
}
