package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/**
 * Startup environment record: which render stack this launch runs on (one of five profiles), the FPS Boost overlay
 * flags, and the per-module version adapters. Built once while {@link Modules} freezes its startup decisions, before
 * any engine mixin is selected and before a GL context exists. Detection is guarded: any problem means the most
 * restrictive answer (every profile's exclusions apply), never a wider one.
 *
 * Safety exclusions (Sodium render-path hooks under VulkanMod) and version adapters always apply. The
 * "environment" module (off by default) only decides whether the user's overrides in vesper-engine.properties
 * (environment.profile, environment.fpsboost) are honoured. An override can only add a profile, so it can switch more
 * hooks off, never back on. Nothing here loads or requires Sodium or VulkanMod, and nothing pairs them.
 */
public final class Environment {
    static final String ID="environment";
    static final String PROFILE_KEY="environment.profile", FPSBOOST_KEY="environment.fpsboost";

    public enum Profile {
        /** Neither Sodium nor VulkanMod: vanilla renderer. */
        STANDALONE("standalone"),
        SODIUM("sodium"),
        VULKANMOD("vulkanmod"),
        /** Sodium and VulkanMod both loaded (the user's choice; the engine never installs either). */
        BOTH("both"),
        /** VulkanMod plus a Sodium-API bridge mod (M15). */
        BRIDGE("bridge");
        final String id;
        Profile(String id) { this.id=id; }
        static Optional<Profile> of(String id) {
            for(Profile p:values())if(p.id.equals(id))return Optional.of(p);
            return Optional.empty();
        }
    }

    static final Set<String> PROFILE_VALUES, FPSBOOST_VALUES=Set.of("auto","on","off");
    static {
        Set<String> values=new LinkedHashSet<>();
        values.add("auto");
        for(Profile p:Profile.values())values.add(p.id);
        PROFILE_VALUES=Collections.unmodifiableSet(values);
    }

    /**
     * Mod ids of Sodium-API bridges for VulkanMod. Empty until the M15 bridge ships a mod id: today the bridge profile
     * is reachable only through environment.profile=bridge (which only adds exclusions).
     */
    static final Set<String> BRIDGE_MODS=Set.of();
    /** FPS Boost overlay flags: mods the engine's modules interact with. Reported, never required. */
    static final List<String> OVERLAY_MODS=List.of("scalablelux","krypton","c2me","voxy","iris","nvidium");
    /** FPS Boost signature when the launcher did not pass -Dvesper.preset (bench and dev launches). */
    static final List<String> FPS_BOOST_SIGNATURE=List.of("scalablelux","krypton","c2me");

    // VulkanMod replaces Sodium's chunk renderer: Sodium classes may still load under BOTH or BRIDGE, but their render
    // path is not the one drawing, so these hooks would either never fire or count work that is not on screen.
    static final Set<Profile> NOT_SODIUM_RENDER=Collections.unmodifiableSet(EnumSet.of(Profile.VULKANMOD,Profile.BOTH,Profile.BRIDGE));
    static final Map<String,Set<Profile>> MODULE_EXCLUSIONS=Map.of(
        "regionscan",NOT_SODIUM_RENDER,  // Sodium ClonedChunkSectionCache / arena hooks
        "renderstack",NOT_SODIUM_RENDER  // Sodium EntityRenderer.renderCuboid
    );
    static final String UPLOAD_MIXIN="vesper.engine.mixin.frameclock.UploadMixin";
    // Per-mixin exclusions: the module stays on, only this hook is skipped (frameclock's Sodium upload counter).
    static final Map<String,Set<Profile>> MIXIN_EXCLUSIONS=Map.of(UPLOAD_MIXIN,NOT_SODIUM_RENDER);

    /**
     * A module's supported version range for one mod, as a Fabric {@link VersionPredicate}, optionally pinned to one
     * exact build when the hook reads private fields of that build. Fails closed on any parse problem.
     */
    record Adapter(String module,String mod,String label,String predicate,String exact) {
        Modules.State check(String version) {
            String v=version==null?"":version;
            if(matches(v))return new Modules.State(true,label+" "+v);
            return new Modules.State(false,"unsupported "+label+" "+v);
        }
        boolean matches(String version) {
            if(version==null||version.isEmpty())return false;
            if(exact!=null&&!exact.equals(version))return false;
            try {
                return VersionPredicate.parse(predicate).test(Version.parse(version));
            } catch(Exception|LinkageError unparseable) {
                return false;
            }
        }
    }
    static final List<Adapter> ADAPTERS=List.of(
        // Same pins as before (CullReuse.version, Modules.state, LightBudgetHook.install); now checked before mixins apply.
        new Adapter("regionscan","sodium","Sodium","=0.8.12","0.8.12+mc1.21.11"),
        new Adapter("cullreuse","sodium","Sodium","=0.8.12","0.8.12+mc1.21.11"),
        new Adapter("renderstack","sodium","Sodium","0.8.x",null),
        new Adapter(BackendPlan.BRIDGE,"sodium","Sodium","=0.8.12","0.8.12+mc1.21.11"),
        new Adapter("farbudget","voxy","Voxy","=0.2.16-beta","0.2.16-beta"),
        new Adapter("lightbudget","scalablelux","ScalableLux","=0.1.6","0.1.6+fabric.c25518a")
    );
    static Optional<Adapter> adapter(String module) {
        return ADAPTERS.stream().filter(a->a.module().equals(module)).findFirst();
    }
    /** Applies every adapter registered for the module to a decision that is on. Off decisions pass through. */
    static Modules.State adapt(String module,Modules.State decision,Function<String,Optional<String>> versionOf) {
        if(!decision.on())return decision;
        for(Adapter a:ADAPTERS) {
            if(!a.module().equals(module))continue;
            String v;
            try { v=versionOf.apply(a.mod()).orElse(""); } catch(RuntimeException|LinkageError e) { v=""; }
            Modules.State verdict=a.check(v);
            if(!verdict.on())return verdict;
        }
        return decision;
    }

    // ---- Profiles ----

    static Profile classify(Predicate<String> loaded) {
        boolean vulkan=loaded.test("vulkanmod"), sodium=loaded.test("sodium");
        if(vulkan) {
            for(String id:BRIDGE_MODS)if(loaded.test(id))return Profile.BRIDGE;
            return sodium?Profile.BOTH:Profile.VULKANMOD;
        }
        return sodium?Profile.SODIUM:Profile.STANDALONE;
    }

    /** Detected profile plus an optional (honoured) override; failure means every profile applies. */
    record Profiles(Profile detected,Profile override,String failure) {
        boolean any(Set<Profile> set) {
            return failure!=null||set.contains(detected)||override!=null&&set.contains(override);
        }
        Set<Profile> effective() {
            if(failure!=null)return EnumSet.allOf(Profile.class);
            EnumSet<Profile> s=EnumSet.of(detected);
            if(override!=null)s.add(override);
            return s;
        }
        /** Why a set of profiles excludes something, or null if it does not. */
        String why(Set<Profile> set,String what) {
            if(failure!=null)return what+" excluded: environment detection failed ("+failure+")";
            if(set.contains(detected))return what+" excluded in "+detected.id+" profile (Sodium render path not drawing)";
            if(override!=null&&set.contains(override))return what+" excluded by "+PROFILE_KEY+"="+override.id;
            return null;
        }
    }

    static Profiles profiles(Predicate<String> loaded,EngineConfig config,boolean honourOverrides) {
        try {
            Profile detected=classify(loaded);
            Profile override=null;
            if(honourOverrides)override=Profile.of(config.choice(PROFILE_KEY).value()).orElse(null);
            return new Profiles(detected,override,null);
        } catch(RuntimeException|LinkageError e) {
            return new Profiles(Profile.STANDALONE,null,String.valueOf(e));
        }
    }

    /** Off decision when the module's hooks target a render path this environment does not draw with. */
    static Modules.State exclusion(String module,Profiles profiles) {
        Set<Profile> set=MODULE_EXCLUSIONS.get(module);
        if(set==null||!profiles.any(set))return null;
        return new Modules.State(false,profiles.why(set,module));
    }
    static boolean excludesMixin(String mixin,Profiles profiles) {
        Set<Profile> set=MIXIN_EXCLUSIONS.get(mixin);
        return set!=null&&profiles.any(set);
    }

    /**
     * Modules that hook VulkanMod's own renderer (M15 bridge step 1). Fabric refuses Sodium next to VulkanMod (Sodium
     * declares breaks), and both overwrite the same LevelRenderer methods, so these run only in the plain VulkanMod
     * profile: refused when Sodium is loaded, under a bridge or any other override, and when detection failed.
     */
    static final Set<String> VULKANMOD_ONLY=Set.of(VkVisibilityProbe.ID);
    /** Off decision for a VulkanMod-only module outside the plain VulkanMod profile, or null when it may run. */
    static Modules.State vulkanModOnly(String module,Predicate<String> loaded,Profiles profiles) {
        if(!VULKANMOD_ONLY.contains(module))return null;
        if(!loaded.test("vulkanmod"))return new Modules.State(false,"requires VulkanMod");
        if(loaded.test("sodium"))return new Modules.State(false,"refused under Sodium ("+module+" observes VulkanMod's renderer; vulkanmod profile only)");
        if(profiles.failure()!=null)return new Modules.State(false,module+" refused: environment detection failed ("+profiles.failure()+")");
        Set<Profile> effective=profiles.effective();
        if(!effective.equals(EnumSet.of(Profile.VULKANMOD))) {
            List<String> ids=new ArrayList<>();
            for(Profile p:effective)ids.add(p.id);
            return new Modules.State(false,module+" requires the vulkanmod profile only (effective: "+String.join("+",ids)+")");
        }
        return null;
    }

    // ---- The startup record ----

    final Profiles profiles;
    final boolean overridesHonoured, fpsBoost;
    final String fpsBoostSource, preset;
    final Map<String,String> versions;
    final List<JsonObject> adapters;
    final String failure;

    private Environment(Profiles profiles,boolean overridesHonoured,boolean fpsBoost,String fpsBoostSource,String preset,
                        Map<String,String> versions,List<JsonObject> adapters,String failure) {
        this.profiles=profiles;
        this.overridesHonoured=overridesHonoured;
        this.fpsBoost=fpsBoost;
        this.fpsBoostSource=fpsBoostSource;
        this.preset=preset;
        this.versions=Collections.unmodifiableMap(new LinkedHashMap<>(versions));
        this.adapters=List.copyOf(adapters);
        this.failure=failure;
    }

    boolean excludesMixin(String mixin) { return excludesMixin(mixin,profiles); }

    /** Used by Modules' static initialiser (game) and by ProfileCheck (fake loaders). Never throws. */
    static Environment detect(Predicate<String> loaded,Function<String,Optional<String>> versionOf,EngineConfig config,
                              boolean honourOverrides,String preset) {
        try {
            Profiles profiles=profiles(loaded,config,honourOverrides);
            Map<String,String> versions=new LinkedHashMap<>();
            Set<String> mods=new LinkedHashSet<>(List.of("sodium","vulkanmod"));
            mods.addAll(BRIDGE_MODS);
            mods.addAll(OVERLAY_MODS);
            mods.addAll(ProviderPolicy.IDS);
            for(Adapter a:ADAPTERS)mods.add(a.mod());
            for(String id:mods)if(loaded.test(id))versions.put(id,versionOf.apply(id).orElse(""));
            List<JsonObject> adapters=new ArrayList<>();
            for(Adapter a:ADAPTERS) {
                JsonObject o=new JsonObject();
                o.addProperty("module",a.module());
                o.addProperty("mod",a.mod());
                o.addProperty("requires",a.predicate()+(a.exact()==null?"":" (build "+a.exact()+")"));
                String v=versions.get(a.mod());
                if(v!=null)o.addProperty("version",v);
                o.addProperty("match",v!=null&&a.matches(v));
                adapters.add(o);
            }
            boolean fps;
            String source;
            String forced=honourOverrides?config.choice(FPSBOOST_KEY).value():"auto";
            if(forced.equals("on")||forced.equals("off")) {
                fps=forced.equals("on");
                source=FPSBOOST_KEY+"="+forced;
            } else if(preset!=null&&!preset.isEmpty()) {
                fps=preset.equals("fps-boost");
                source="preset "+preset;
            } else if(FPS_BOOST_SIGNATURE.stream().allMatch(loaded)) {
                fps=true;
                source="signature mods "+String.join("+",FPS_BOOST_SIGNATURE);
            } else {
                fps=false;
                source="none";
            }
            return new Environment(profiles,honourOverrides,fps,source,preset==null?"":preset,versions,adapters,profiles.failure());
        } catch(RuntimeException|LinkageError e) {
            return failed(String.valueOf(e));
        }
    }
    static Environment failed(String why) {
        return new Environment(new Profiles(Profile.STANDALONE,null,why),false,false,"none","",Map.of(),List.of(),why);
    }

    static Environment startup(boolean honourOverrides) {
        try {
            FabricLoader loader=FabricLoader.getInstance();
            return detect(loader::isModLoaded,Environment::installedVersion,EngineConfig.current(),honourOverrides,
                    System.getProperty("vesper.preset"));
        } catch(RuntimeException|LinkageError e) {
            return failed("loader unavailable: "+e);
        }
    }

    static Optional<String> installedVersion(String mod) {
        try {
            return FabricLoader.getInstance().getModContainer(mod).map(m->m.getMetadata().getVersion().getFriendlyString());
        } catch(RuntimeException|LinkageError e) {
            return Optional.empty();
        }
    }

    /** Root "environment" section of vesper-engine.json. Written whether or not the module is on. */
    JsonObject json() {
        JsonObject o=new JsonObject();
        o.addProperty("profile",profiles.detected().id);
        JsonArray effective=new JsonArray();
        for(Profile p:profiles.effective())effective.add(p.id);
        o.add("profiles",effective);
        if(profiles.override()!=null)o.addProperty("override",profiles.override().id);
        o.addProperty("overridesHonoured",overridesHonoured);
        o.addProperty("fpsBoost",fpsBoost);
        o.addProperty("fpsBoostSource",fpsBoostSource);
        if(!preset.isEmpty())o.addProperty("preset",preset);
        JsonObject overlay=new JsonObject();
        for(String id:OVERLAY_MODS)overlay.addProperty(id,versions.containsKey(id));
        o.add("overlay",overlay);
        // Loaded only: whether a provider (or a Vesper hook it gates) engaged is in the hooks' own counters, never here.
        JsonObject providers=new JsonObject();
        for(String id:ProviderPolicy.IDS)providers.addProperty(id,versions.containsKey(id));
        o.add("providersLoaded",providers);
        if(failure==null){
            String blocker=ProviderPolicy.particleBlocker(versions::containsKey);
            o.addProperty("particleHookEligible",blocker==null);
            if(blocker!=null)o.addProperty("particleHookBlockedBy",blocker);
            o.addProperty("multipleLodProviders",ProviderPolicy.multipleLods(versions::containsKey));
        }
        JsonObject v=new JsonObject();
        versions.forEach(v::addProperty);
        o.add("versions",v);
        JsonArray list=new JsonArray();
        adapters.forEach(list::add);
        o.add("adapters",list);
        JsonObject excludedModules=new JsonObject();
        MODULE_EXCLUSIONS.keySet().stream().sorted().forEach(id->{
            String why=profiles.why(MODULE_EXCLUSIONS.get(id),id);
            if(why!=null)excludedModules.addProperty(id,why);
        });
        o.add("excludedModules",excludedModules);
        JsonArray excludedMixins=new JsonArray();
        MIXIN_EXCLUSIONS.keySet().stream().sorted().forEach(m->{if(excludesMixin(m))excludedMixins.add(m);});
        o.add("excludedMixins",excludedMixins);
        if(failure!=null)o.addProperty("failure",failure);
        return o;
    }

    /** modules.environment entry: engaged only when the record was built without a failure. */
    Modules.State report(JsonObject entry,Modules.State state) {
        entry.addProperty("profile",profiles.detected().id);
        entry.addProperty("overridesHonoured",overridesHonoured);
        entry.addProperty("adaptersChecked",adapters.size());
        entry.addProperty("fpsBoost",fpsBoost);
        if(failure!=null)return new Modules.State(false,"environment detection failed: "+failure);
        if(!state.on())return state;
        if(!overridesHonoured)return new Modules.State(false,"environment record built before the module was on");
        return state;
    }
}
