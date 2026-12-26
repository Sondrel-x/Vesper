import java.nio.file.*;
import java.util.*;

// Nvidium is picked only for NVIDIA mesh-shader GPUs, only by Optimal FPS, and the crash fallback turns it off.
class GpuRendererTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static Hardware.Info pc(String os,Hardware.GpuInfo... gpus){
        return new Hardware.Info("CPU",12,32,List.of(gpus),os,"amd64",21,144,false);
    }
    public static void main(String[] args)throws Exception{
        for(String yes:new String[]{"NVIDIA GeForce RTX 3060","NVIDIA GeForce RTX 4090 Laptop GPU","NVIDIA GeForce RTX 5070 Ti",
                "NVIDIA GeForce GTX 1660 SUPER","NVIDIA GeForce GTX 1650","NVIDIA GeForce MX450","NVIDIA Quadro RTX 4000",
                "NVIDIA RTX A2000","NVIDIA RTX 4000 Ada Generation","NVIDIA T1000","NVIDIA Quadro T2000","NVIDIA TITAN RTX","NVIDIA GeForce RTX 2060"})
            check(GpuRenderer.meshShaders(yes),yes);
        for(String no:new String[]{"NVIDIA GeForce GTX 1080 Ti","NVIDIA GeForce GTX 1060 6GB","NVIDIA GeForce GTX 970","NVIDIA GeForce MX350",
                "NVIDIA TITAN V","AMD Radeon RX 7900 XTX","Intel(R) Arc(TM) A770 Graphics","Intel(R) UHD Graphics 770","Apple M3 Pro","",null})
            check(!GpuRenderer.meshShaders(no),String.valueOf(no));

        var rtx=new Hardware.GpuInfo("NVIDIA GeForce RTX 3070",8192,false);
        var igpu=new Hardware.GpuInfo("Intel(R) UHD Graphics 630",128,true);
        var amd=new Hardware.GpuInfo("AMD Radeon RX 6700 XT",12288,false);
        var gtx=new Hardware.GpuInfo("NVIDIA GeForce GTX 1070",8192,false);
        check(GpuRenderer.supported(pc("Windows",igpu,rtx)),"hybrid laptop with RTX");
        check(!GpuRenderer.supported(pc("Windows",amd)),"AMD");
        check(!GpuRenderer.supported(pc("Windows",gtx)),"Pascal");
        check(!GpuRenderer.supported(pc("Windows",igpu)),"integrated only");
        check(!GpuRenderer.supported(pc("Windows")),"no GPU detected");
        check(!GpuRenderer.supported(null),"hardware not read yet");
        var nv=pc("Windows",rtx);
        check(GpuRenderer.autoEnable("nvidium",PerformanceChoices.Preset.OPTIMAL,nv),"Optimal on RTX");
        check(!GpuRenderer.autoEnable("nvidium",PerformanceChoices.Preset.DISTANT,nv),"Distant stays off");
        check(!GpuRenderer.autoEnable("nvidium",PerformanceChoices.Preset.COMPETITIVE,nv),"Competitive stays off");
        check(!GpuRenderer.autoEnable("sodium",PerformanceChoices.Preset.OPTIMAL,nv),"only Nvidium");
        check(!GpuRenderer.autoEnable("nvidium",PerformanceChoices.Preset.OPTIMAL,pc("Windows",amd)),"Optimal on AMD");

        // Crash fallback on a throwaway Fabric profile.
        Path dir=Files.createTempDirectory("vesper-gpu");
        var p=new Engine.Profile(dir,"Test","Custom",Engine.MC,"Fabric");
        Path mods=p.game().resolve("mods");Files.createDirectories(mods);
        Files.writeString(dir.resolve("vesper.properties"),"name=Test\nkind=Custom\n");
        Path jar=mods.resolve("nvidium-0.4.3-beta13-1.21.11.jar");Files.write(jar,new byte[]{1});
        Path report=dir.resolve("crash.txt");
        Files.writeString(report,"Description: Rendering overlay\n\tat me.cortex.nvidium.RenderPipeline.render(RenderPipeline.java:1)\n");
        check(GpuRenderer.blamed(p,new CrashReport(report,"Rendering overlay","")),"stack trace names Nvidium");
        Path other=dir.resolve("other.txt");Files.writeString(other,"Description: Ticking entity\n\tat net.minecraft.class_1297\n");
        check(!GpuRenderer.blamed(p,new CrashReport(other,"Ticking entity","")),"unrelated crash");
        check(GpuRenderer.blamed(p,new CrashReport(other,"x","Nvidium")),"Fabric suspect");
        Path hs=dir.resolve("hs_err_pid42.log");Files.writeString(hs,"# Problematic frame:\n# C  [nvoglv64.dll+0xabc]\n");
        check(GpuRenderer.blamed(p,new CrashReport(hs,"Java crashed","")),"NVIDIA driver crash with Nvidium on");
        check(!GpuRenderer.blamed(p,null),"no crash report");
        String name=GpuRenderer.disable(p);
        check(name.equals(jar.getFileName().toString()),"disabled the Nvidium jar");
        check(!Content.active(Engine.read(Content.stateFile(p)),name),"marked off in content.properties");
        check(Files.exists(jar)||Files.exists(Content.parked(p,name)),"jar kept for switching back on");
        check(!GpuRenderer.blamed(p,new CrashReport(report,"Rendering overlay","")),"no longer blamed once off");
        // Vesper Render: off by default, marker per launch, auto-off after a launch that never finished starting.
        var said=new ArrayList<String>();
        Path marker=GpuRenderer.marker(p);
        GpuRenderer.launchAborted(p);
        check(Files.notExists(marker),"abort before launch is harmless");
        check(!GpuRenderer.renderOn(p)&&GpuRenderer.launchArgs(p,said::add).isEmpty(),"off by default");
        GpuRenderer.setRender(p,true);
        check(GpuRenderer.launchArgs(p,said::add).equals(List.of("-Dvesper.render=on")),"on: passes the flag");
        check(Files.exists(marker),"marker written before launch");
        GpuRenderer.launchAborted(p);
        check(Files.notExists(marker)&&GpuRenderer.renderOn(p),"abort clears marker and keeps render on");
        GpuRenderer.launchAborted(p);
        check(Files.notExists(marker)&&GpuRenderer.renderOn(p),"repeat abort is harmless");
        check(GpuRenderer.launchArgs(p,said::add).equals(List.of("-Dvesper.render=on"))&&said.isEmpty(),"silent retry after abort");
        check(Files.exists(marker),"retry writes a new marker");
        Files.writeString(marker,"another launch");
        GpuRenderer.launchAborted(p);
        check(Files.readString(marker).equals("another launch"),"abort preserves a replacement marker");
        Files.delete(marker);
        check(GpuRenderer.launchArgs(p,said::add).size()==1,"launch before a good start");
        Files.delete(marker); // the game clears it after a good start
        check(GpuRenderer.launchArgs(p,said::add).size()==1&&said.isEmpty(),"good start keeps it on");
        // The child crashed before clearing the marker, so the launcher never calls launchAborted.
        check(GpuRenderer.launchArgs(p,said::add).isEmpty(),"marker left behind: falls back");
        check(!GpuRenderer.renderOn(p)&&!Files.exists(GpuRenderer.marker(p))&&said.size()==1,"switched off and told the player");
        // Per-optimization switches: defaults add nothing, choices persist and reach the game as -D flags.
        GpuRenderer.setRender(p,true);
        check(GpuRenderer.f3Interval(p).equals("250")&&!GpuRenderer.particleCulling(p)&&GpuRenderer.optionArgs(p).isEmpty(),"defaults add no flags");
        GpuRenderer.setOptions(p,"off",true);
        check(GpuRenderer.optionArgs(p).equals(List.of("-Dvesper.render.f3=off","-Dvesper.render.particles=on")),"chosen switches "+GpuRenderer.optionArgs(p));
        check(GpuRenderer.launchArgs(p,said::add).equals(List.of("-Dvesper.render=on","-Dvesper.render.f3=off","-Dvesper.render.particles=on")),"launch passes the switches");
        Files.deleteIfExists(GpuRenderer.marker(p));
        GpuRenderer.setOptions(p,"bogus",false);
        check(GpuRenderer.f3Interval(p).equals("250")&&GpuRenderer.optionArgs(p).isEmpty(),"unknown value falls back to default");
        GpuRenderer.setRender(p,false);
        check(GpuRenderer.lastCheck(p)==null,"no report yet");
        Files.writeString(GpuRenderer.report(p),"{\"status\":\"inactive\",\"renderer\":\"llvmpipe\",\"reason\":\"no indirect parameters\"}");
        check(GpuRenderer.lastCheck(p).equals("Last GPU check: inactive on llvmpipe (no indirect parameters)"),GpuRenderer.lastCheck(p));
        System.out.println("GPU renderer choice and Nvidium crash fallback verified.");
    }
}
