package vesper.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Predicate;
import vesper.engine.vulkan.OutputMode;

/**
 * The provider matrix: for each render stack (Environment profile) and each renderer.backend request, who draws the
 * game's frames, whether Vesper's Vulkan path can run next to it, and why not. One submitter owns the screen in every
 * row, and it is never Vesper's Vulkan terrain path: that only draws terrain, into its own test window or wherever
 * vesper.vkterrain.output says. The whole game on Vulkan is vkgame, a switch of its own that no request turns on.
 *
 * renderer.backend (config/vesper-engine.properties, or -Dvesper.engine.renderer.backend):
 *   auto    default, changes nothing: the module switches alone decide
 *   opengl  Vesper's Vulkan modules stay off, even when forced on
 *   vulkan  switches on the Vulkan terrain path of this row (a module set to off stays off). Refused rows, and any
 *           failure later on, leave the screen with its own renderer; vesper-engine.json says why under "backend"
 */
final class BackendPlan{
    private BackendPlan(){}
    static final String KEY="renderer.backend", AUTO="auto", OPENGL="opengl", VULKAN="vulkan";
    static final Set<String> VALUES=Collections.unmodifiableSet(new LinkedHashSet<>(List.of(AUTO,OPENGL,VULKAN)));
    static final String BRIDGE=vesper.engine.bridge.SodiumBridge.ID, CONTRACT=vesper.engine.bridge.TerrainBridge.ID;
    /** Modules that create Vulkan objects or feed them. terraincontract is neutral (it also runs without Vulkan). */
    static final Set<String> VULKAN_MODULES=Set.of(VkDevice.ID,VkTerrain.ID,BRIDGE,VkGpu.ID,VkGame.ID);

    enum Provider{
        STANDALONE_GL("standalone-gl"), STANDALONE_VULKAN("standalone-vulkan"), SODIUM("sodium"), SODIUM_VULKAN("sodium-vulkan"),
        VULKANMOD("vulkanmod"), SODIUM_VULKANMOD("sodium+vulkanmod"), BRIDGE("bridge"), UNKNOWN("unknown");
        final String id;
        Provider(String id){this.id=id;}
    }
    enum Support{
        /** Works as asked. */ SUPPORTED("supported"),
        /** Runs next to the screen's renderer, which keeps drawing the game's frames (reported by its output, see json). */
        TEST_WINDOW("test-window"),
        /** Not possible here; the screen keeps the submitter named in the row. */ REFUSED("refused");
        final String id;
        Support(String id){this.id=id;}
    }
    /** submitter: who draws the game's frames. modules: what this row switches on. */
    record Row(Provider provider,Support support,String submitter,Set<String> modules,String reason){}

    /** What Vesper's Vulkan still lacks before it can draw every player's game. vkgame draws the whole game, vkterrain only terrain. */
    static final List<String> MISSING=List.of(
        "a first start of the whole game on Vulkan (vkgame) by a person: until then it has only run outside the game",
        "Vulkan versions of shaders from resource packs and mods; those of the game's 87 pipelines and its post effects exist",
        "Sodium terrain requires the exact supported Sodium version for Vulkan",
        "mods that draw with OpenGL directly: vkgame is refused next to them");

    static String request(EngineConfig config){
        String v=config.choice(KEY).value();
        return VALUES.contains(v)?v:AUTO;
    }

    static Row row(String request,Environment.Profiles profiles,Predicate<String> loaded){
        boolean vulkan=request.equals(VULKAN), opengl=request.equals(OPENGL);
        if(profiles.failure()!=null)
            return new Row(Provider.UNKNOWN,Support.REFUSED,"unknown",Set.of(),"environment detection failed ("+profiles.failure()+")");
        switch(profiles.detected()){
            case BOTH->{
                return new Row(Provider.SODIUM_VULKANMOD,Support.REFUSED,"undefined",Set.of(),
                        "Sodium and VulkanMod replace the same part of the game, so only one of them can load.");
            }
            case BRIDGE->{
                return new Row(Provider.BRIDGE,Support.REFUSED,"undefined",Set.of(),"no working Sodium bridge for VulkanMod exists");
            }
            case VULKANMOD->{
                return new Row(Provider.VULKANMOD,vulkan||opengl?Support.REFUSED:Support.SUPPORTED,"vulkanmod",Set.of(),
                        opengl?"VulkanMod replaces the OpenGL device; remove it to use OpenGL"
                        :vulkan?"VulkanMod already draws the game with Vulkan; Vesper's own Vulkan path needs the OpenGL renderer it reads from"
                        :"VulkanMod draws the game");
            }
            default->{ /* below */ }
        }
        boolean sodium=profiles.detected()==Environment.Profile.SODIUM;
        String screen=sodium?"sodium":"vanilla";
        if(!vulkan)return new Row(sodium?Provider.SODIUM:Provider.STANDALONE_GL,Support.SUPPORTED,screen,Set.of(),screen+" draws the game with OpenGL");
        Provider p=sodium?Provider.SODIUM_VULKAN:Provider.STANDALONE_VULKAN;
        String why=null;
        if(profiles.effective().size()>1)why=Environment.PROFILE_KEY+"="+profiles.override().id+" excludes it";
        for(String id:List.of("iris","nvidium"))if(why==null&&loaded.test(id))why=id+" changes the terrain renderer this path reads from";
        if(why!=null)return new Row(p,Support.REFUSED,screen,Set.of(),why);
        return new Row(p,Support.TEST_WINDOW,screen,Set.of(VkTerrain.ID,sodium?BRIDGE:CONTRACT),
                "Vulkan terrain from "+(sodium?"Sodium's":"vanilla's")+" meshes ("+output().place()+"); "+screen+" keeps drawing the game with OpenGL");
    }

    /** Same setting as VkTerrain.OUTPUT, read here because this also runs before VkTerrain may be loaded. */
    private static OutputMode output(){return OutputMode.of(System.getProperty("vesper.vkterrain.output"));}

    /** What the setting decides for a module that is not set to off: on, off, or null (its own switch decides). */
    static Modules.State gate(String module,boolean forced,Predicate<String> loaded,EngineConfig config){
        String request=request(config);
        if(request.equals(AUTO))return null;
        if(request.equals(OPENGL))return VULKAN_MODULES.contains(module)?new Modules.State(false,KEY+"="+OPENGL):null;
        if(forced||!VULKAN_MODULES.contains(module)&&!module.equals(CONTRACT)||module.equals(VkDevice.ID))return null;
        Row row=row(request,Modules.profiles(loaded,config),loaded);
        if(row.modules().contains(module))return new Modules.State(true,KEY+"="+VULKAN);
        return module.equals(VkTerrain.ID)?new Modules.State(false,KEY+"="+VULKAN+" refused: "+row.reason()):null;
    }

    /**
     * Root "backend" section of vesper-engine.json. modules: the report's modules section, whose vkterrain entry says
     * whether Vulkan terrain was really drawn.
     */
    static JsonObject json(String request,Row row,JsonObject modules){
        JsonObject o=new JsonObject();
        JsonObject game=modules==null?null:modules.getAsJsonObject(VkGame.ID);
        boolean drawing=game!=null&&game.has("drawsTheGame")?game.get("drawsTheGame").getAsBoolean():VkGame.drawing();
        if(drawing){
            o.addProperty("activeRenderer","engine_vulkan");
            o.addProperty("requested",VULKAN);
            o.addProperty("provider",VkGame.ID);
            o.addProperty("support","experimental");
            o.addProperty("reason","Vesper draws the game with Vulkan");
            o.addProperty("screenSubmitter",VkGame.ID);
            o.addProperty("vesperVulkanPresentsGameFrames",VkGame.presents());
            return o;
        }
        if(row.provider()==Provider.VULKANMOD)o.addProperty("activeRenderer","vulkanmod");
        else if(!row.submitter().equals("undefined")&&!row.submitter().equals("unknown")){
            o.addProperty("activeRenderer","opengl");
            JsonArray reasons=game==null?null:game.getAsJsonArray("reasonsForOpenGl");
            if(reasons!=null&&reasons.size()>0)o.add("fallbackReason",reasons.get(0));
        }
        o.addProperty("requested",request);
        o.addProperty("provider",row.provider().id);
        JsonObject vk=modules!=null&&modules.has(VkTerrain.ID)?modules.getAsJsonObject(VkTerrain.ID):null;
        // No output reported = the default, its own test window.
        OutputMode output=OutputMode.of(vk!=null&&vk.has("output")?vk.get("output").getAsString():null);
        o.addProperty("support",row.support()==Support.TEST_WINDOW&&output.inGame()?"test-in-game-window":row.support().id);
        o.addProperty("reason",row.reason());
        // The rows know nothing of vkgame, which decides at the window, long after them.
        o.addProperty("screenSubmitter",row.submitter());
        o.addProperty("vesperVulkanPresentsGameFrames",VkGame.presents());
        boolean engaged=vk!=null&&"on".equals(vk.get("state").getAsString());
        // window = its own test window; inset/full = copied over the OpenGL frame; frame = drawn into it with depth, next to
        // the game's own terrain. None of them is the game's frame in Vulkan.
        if(vk!=null&&vk.has("output"))o.add("vulkanOutput",vk.get("output"));
        o.addProperty(output.inGame()?"vulkanInGameWindow":"vulkanTestWindow",engaged?"drawing terrain":"not drawing"+(vk==null?"":": "+vk.get("reason").getAsString()));
        if(request.equals(VULKAN)&&!engaged)o.addProperty("fallback","the screen stays with "+row.submitter());
        JsonArray missing=new JsonArray();
        MISSING.forEach(missing::add);
        o.add("missingForGameFrames",missing);
        return o;
    }
    static void report(JsonObject root){
        try{
            EngineConfig config=EngineConfig.current();
            String request=request(config);
            Environment.Profiles profiles=Modules.ENVIRONMENT.profiles;
            Predicate<String> loaded=Modules.ENVIRONMENT.versions::containsKey;
            root.add("backend",json(request,row(request,profiles,loaded),root.getAsJsonObject("modules")));
        }catch(RuntimeException|LinkageError e){
            JsonObject failed=new JsonObject();
            failed.addProperty("failure","backend report failed: "+e);
            root.add("backend",failed);
        }
    }
}
