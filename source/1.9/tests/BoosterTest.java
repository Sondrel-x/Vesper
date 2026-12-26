import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

// Hardware parsing, the Distant Terrain tuning and restore points, without a real game.
class BoosterTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] args)throws Exception{
        // Graphics names and video memory.
        check(Hardware.integrated("Intel(R) UHD Graphics 770"),"Intel UHD is integrated");
        check(Hardware.integrated("AMD Radeon(TM) Graphics"),"Radeon Graphics APU is integrated");
        check(!Hardware.integrated("NVIDIA GeForce RTX 4060 Laptop GPU"),"RTX is dedicated");
        check(!Hardware.integrated("AMD Radeon RX 7800 XT"),"RX is dedicated");
        check(Hardware.integrated("Apple M3"),"Apple silicon shares memory");
        var win=Hardware.windowsParse("NVIDIA GeForce RTX 3070|8589934592\r\nIntel(R) UHD Graphics 630|1073741824\r\nMicrosoft Basic Display Adapter|0\r\n");
        check(win.size()==2&&win.get(0).vramMb()==8192&&!win.get(0).integrated()&&win.get(1).integrated(),"Windows GPUs: "+win);
        var mac=Hardware.macGpus("Graphics/Displays:\n\n    AMD Radeon Pro 5500M:\n      Chipset Model: AMD Radeon Pro 5500M\n      VRAM (Total): 8 GB\n    Intel UHD Graphics 630:\n      Chipset Model: Intel UHD Graphics 630\n      VRAM (Dynamic, Max): 1536 MB\n");
        check(mac.size()==2&&mac.get(0).vramMb()==8192&&!mac.get(0).integrated()&&mac.get(1).integrated(),"Mac GPUs: "+mac);

        // Tiers and distant terrain sizing.
        var gaming=new Hardware.Info("Ryzen 7",16,32,win,"Windows","amd64",21,144,false);
        var laptop=new Hardware.Info("Core i5",8,8,List.of(win.get(1)),"Windows","amd64",21,60,true);
        var apple=new Hardware.Info("Apple M2",8,16,List.of(new Hardware.GpuInfo("Apple M2",0,true)),"macOS 15.5","aarch64",21,120,true);
        check(gaming.tier()==2&&gaming.distantTerrainOk(),"gaming PC is high end");
        check(laptop.tier()==0&&!laptop.distantTerrainOk(),"iGPU laptop is entry level");
        check(apple.distantTerrainOk(),"Apple silicon can run distant terrain");
        var high=DistantTerrain.tune(gaming,false);
        check(high.threads()==8&&high.distance()==16&&high.subdivision()==64,"high tune "+high);
        var low=DistantTerrain.tune(laptop,false);
        check(low.threads()==2&&low.distance()==8&&low.subdivision()==96,"low tune "+low);
        check(DistantTerrain.tune(gaming,true).distance()==8,"battery uses the light tune");
        check(DistantTerrain.tune(new Hardware.Info("old",2,4,List.of(),"Linux","amd64",21,60,false),false).threads()==1,"two threads keep one for Voxy");
        check(PerformanceChoices.skipReason("c2me-fabric",new Hardware.Info("q",4,8,win,"Windows","amd64",21,60,false))!=null,"C2ME skipped on 4 threads");
        check(PerformanceChoices.skipReason("c2me-fabric",gaming)==null,"C2ME kept on 16 threads");

        // Restore points put mods, settings and configs back, and never delete jars.
        var base=Files.createTempDirectory("booster-test");
        var p=new Engine.Profile(base.resolve("profile"),"Test","FPS Boost","1.20.1","Fabric");
        Path mods=p.game().resolve("mods"),config=p.game().resolve("config");
        Files.createDirectories(mods);Files.createDirectories(config);
        Files.writeString(mods.resolve("a.jar"),"a");Files.writeString(mods.resolve("b.jar"),"b");
        Files.writeString(p.game().resolve("options.txt"),"maxFps:120\nenableVsync:false\n");
        Files.writeString(config.resolve("sodium-options.json"),"{\"quality\":1}");
        Files.writeString(p.dir().resolve("vesper.properties"),"name=Test\nkind=FPS Boost\nextras=fps-defaults\n");
        var point=RestorePoints.create(p,"Before Optimal FPS");
        // A preset turns b off (non-Fabric-HUD profiles park the file) and changes settings.
        Path hold=p.dir().resolve("disabled-mods");Files.createDirectories(hold);
        Files.move(mods.resolve("b.jar"),hold.resolve("b.jar"));
        Files.writeString(p.game().resolve("options.txt"),"maxFps:260\n");
        Files.writeString(config.resolve("sodium-options.json"),"{\"quality\":0}");
        Files.writeString(p.dir().resolve("vesper.properties"),"name=Test\nkind=FPS Boost\nextras=terrain\n");
        Files.writeString(mods.resolve("new.jar"),"n");
        check(DistantTerrain.targetFps(p,gaming)==144,"uncapped without VSync aims for the display");
        String result=RestorePoints.restore(p,point);
        check(Files.isRegularFile(mods.resolve("b.jar"))&&!Files.exists(hold.resolve("b.jar")),"b is back on");
        check(Files.isRegularFile(mods.resolve("new.jar")),"mods added later stay");
        check(Files.readString(p.game().resolve("options.txt")).contains("maxFps:120"),"options restored");
        check(Files.readString(config.resolve("sodium-options.json")).contains("\"quality\":1"),"config restored");
        check(Files.readString(p.dir().resolve("vesper.properties")).contains("fps-defaults"),"preset choices restored");
        check(DistantTerrain.targetFps(p,gaming)==120,"an FPS cap is the target");
        var modes=new Properties();
        check(DistantTerrain.targetFps(p,gaming,modes)==120,"refresh mode is the default");
        modes.setProperty("terrainProtection","max");
        check(DistantTerrain.targetFps(p,gaming,modes)==120,"max FPS respects an FPS cap");
        modes.setProperty("terrainProtection","quality");
        check(DistantTerrain.targetFps(p,gaming,modes)==72,"terrain quality aims lower");
        modes.setProperty("terrainProtection","custom");modes.setProperty("terrainTargetFps","9999");
        check(DistantTerrain.targetFps(p,gaming,modes)==500,"custom target is clamped");
        modes.setProperty("terrainProtection","nonsense");
        check(DistantTerrain.protection(modes).equals("refresh"),"unknown modes fall back");
        var points=RestorePoints.list(p);
        check(points.size()==2&&points.get(0).label().startsWith("Before restoring"),"restoring saves the current state first: "+points);
        for(int i=0;i<RestorePoints.KEEP+3;i++)RestorePoints.create(p,"Point "+i);
        check(RestorePoints.list(p).size()==RestorePoints.KEEP,"old points are pruned");
        check(!RestorePoints.safe("../x.jar")&&RestorePoints.safe("x.jar"),"file names stay inside the profile");
        // Duplicate jars of one mod: keep the newest, move the rest, never delete.
        var engine=new Engine(Files.createTempDirectory("dup-engine"));
        var custom=new Engine.Profile(base.resolve("custom"),"Dupes","Custom","1.21.11","Fabric");
        Path cm=custom.game().resolve("mods");Files.createDirectories(cm);
        Files.writeString(custom.dir().resolve("vesper.properties"),"name=Dupes\nkind=Custom\n");
        jar(cm.resolve("fabric-api-0.141.6.jar"),"fabric-api","0.141.6");
        jar(cm.resolve("fabric-api-0.141.7.jar"),"fabric-api","0.141.7");
        jar(cm.resolve("c2me-0.3.6.jar"),"c2me","0.3.6.0.0");
        jar(cm.resolve("c2me-0.4.0.jar"),"c2me","0.4.0-alpha.0.28");
        jar(cm.resolve("sodium.jar"),"sodium","0.8.12");
        var cleaned=ModManager.auto(engine,custom,ModManager.RunPoint.PRE_LAUNCH);
        // A check that could not run also reports "changed" but records nothing: show its reason, not an empty history.
        var cleanups=ModActions.history(custom);
        check(cleaned.changed()&&cleanups.size()==1&&cleanups.getFirst().steps()==2,"two mods cleaned: "+cleaned+" "+cleanups);
        check(Files.exists(cm.resolve("fabric-api-0.141.7.jar"))&&!Files.exists(cm.resolve("fabric-api-0.141.6.jar")),"newest fabric-api kept");
        check(Files.exists(cm.resolve("c2me-0.4.0.jar"))&&!Files.exists(cm.resolve("c2me-0.3.6.jar")),"newest c2me kept");
        check(Files.exists(cm.resolve("sodium.jar")),"single copies untouched");
        try(var moved=Files.walk(custom.dir().resolve("disabled-mods"))){check(moved.filter(f->f.toString().endsWith(".jar")).count()==2,"extras kept in disabled-mods");}
        check(ModManager.auto(engine,custom,ModManager.RunPoint.PRE_LAUNCH).equals(new ModManager.Notice("",false)),"second run finds nothing");
        // Windows' "in use" error counts as locked; a missing file does not.
        check(ModFiles.locked(new java.nio.file.FileSystemException("a.jar",null,"The process cannot access the file because it is being used by another process")),"in-use is locked");
        check(!ModFiles.locked(new java.nio.file.NoSuchFileException("a.jar")),"missing is not locked");
        check(ModFiles.move(cm.resolve("gone.jar"),cm.resolve("x/gone.jar")),"moving a missing file is fine");
        System.out.println("Hardware detection, distant terrain tuning and restore points passed ("+result+")");
    }
    static void jar(Path file,String id,String version)throws Exception{
        try(var z=new ZipOutputStream(Files.newOutputStream(file))){
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\""+id+"\",\"version\":\""+version+"\"}").getBytes());
        }
    }
}
