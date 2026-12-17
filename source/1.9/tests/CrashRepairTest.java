import java.util.*;

/** Decision logic of the launcher's crash repair offer (no Swing, no files). */
class CrashRepairTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static CrashDoctor.Finding f(String cause,CrashDoctor.Fix... fixes){return new CrashDoctor.Finding(cause,cause+" summary",List.of(),List.of(fixes));}
    static CrashDoctor.Fix fix(String a,String t,String d,int r){return new CrashDoctor.Fix(a,t,d,r);}
    public static void main(String[] a){
        for(String line:List.of("at net.vulkanmod.Renderer","vulkan-1.dll","libvulkan.so","VK_ERROR_DEVICE_LOST"))
            check(CrashRepair.vulkan(List.of(line)).button().equals("Switch back to OpenGL"),line);
        check(CrashRepair.vulkan(List.of("unrelated"))==null,"unrelated failure");
        // The mod list in every crash report names VulkanMod; that alone must not hide the real diagnosis.
        check(CrashRepair.vulkan(List.of("\tVulkanMod (vulkanmod) 0.6.8+1.21.11","java.lang.OutOfMemoryError: Java heap space"))==null,"mod list only");
        var mods=new LinkedHashMap<String,String>();
        mods.put("particleculling","1.0.0\tparticleculling-1.0.0.jar");
        mods.put("sodium","0.8.12+mc1.21.11\tsodium-0.8.12.jar");
        mods.put("sodium@0.8.12+mc1.21.11","0.8.12+mc1.21.11\tsodium-0.8.12.jar");
        mods.put("sodium@0.8.10+mc1.21.11","0.8.10+mc1.21.11\tsodium-0.8.10.jar");
        check(CrashRepair.plan(List.of(),mods,4096,12288)==null,"nothing found: no plan");
        var p=CrashRepair.plan(List.of(f("MIXIN_FAILURE",fix("DISABLE_MOD","particleculling","",1))),mods,4096,12288);
        check("DISABLE_MOD".equals(p.action())&&p.target().equals("particleculling-1.0.0.jar"),"mixin failure turns the named mod off");
        p=CrashRepair.plan(List.of(f("DUPLICATE_MOD",fix("REMOVE_MOD","sodium 0.8.10+mc1.21.11","",1))),mods,4096,12288);
        check(p.target().equals("sodium-0.8.10.jar"),"duplicate: the older copy is turned off, not the one in use");
        p=CrashRepair.plan(List.of(f("MOD_CONFLICT",fix("REMOVE_MOD","not-installed","",1))),mods,4096,12288);
        check(p.action()==null,"a mod that is not installed is never targeted");
        p=CrashRepair.plan(List.of(f("OUT_OF_MEMORY",fix("RAISE_MEMORY","","",0))),mods,4096,12288);
        check("RAISE_MEMORY".equals(p.action())&&p.target().equals("6144"),"memory goes up by 2 GB");
        p=CrashRepair.plan(List.of(f("OUT_OF_MEMORY",fix("RAISE_MEMORY","","",0),fix("LOWER_RENDER_DISTANCE","","",1))),mods,12288,12288);
        check(p.action()==null,"memory already at the safe maximum: advice only");
        p=CrashRepair.plan(List.of(f("INVALID_CONFIG",fix("RESET_CONFIG","config/voxy-config.json","",1))),mods,4096,12288);
        check("RESET_CONFIG".equals(p.action()),"broken config can be reset");
        p=CrashRepair.plan(List.of(f("INVALID_CONFIG",fix("RESET_CONFIG","../options.txt","",1))),mods,4096,12288);
        check(p.action()==null,"never touches files outside config/");
        p=CrashRepair.plan(List.of(f("LOADER_TOO_OLD",fix("UPDATE_LOADER","","0.20.1",0)),f("JAVA_TOO_OLD",fix("USE_JAVA","","25",0))),mods,4096,12288);
        check(p.action()==null&&p.text().contains("0.20.1")&&p.text().contains("Java 25"),"loader and Java: clear advice, nothing applied");
        p=CrashRepair.plan(List.of(f("UNKNOWN_CRASH",fix("BISECT","","",1))),mods,4096,12288);
        check("BISECT".equals(p.action()),"unknown crash offers the mod finder");
        p=CrashRepair.plan(List.of(f("UNKNOWN_CRASH",fix("BISECT","","",1))),mods,4096,12288,false);
        check(p.action()==null,"a running mod search is never restarted");
        System.out.println("Crash repair decisions verified.");
    }
}
