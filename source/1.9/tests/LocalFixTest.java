import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
class LocalFixTest {
 static String ver="1.0.0-beta.5+mc1.21.11";
 static void jar(Path f,String id,String version,String deps)throws Exception{
   Files.createDirectories(f.getParent());
   try(var z=new ZipOutputStream(Files.newOutputStream(f))){
    z.putNextEntry(new ZipEntry("fabric.mod.json"));
    z.write(("{\"schemaVersion\":1,\"id\":\""+id+"\",\"version\":\""+version+"\",\"depends\":{"+deps+"}}").getBytes());
   }
 }
 static String dep(String id){return "\""+id+"\":\""+ver+"\"";}
 public static void main(String[] args)throws Exception{
    var base=Files.createTempDirectory("horizon");var engine=new Engine(base);
    for(var mode:List.of("disabled","parked","wrong","removed","backend-off","ambiguous","chain","undo","breaks")){
      var dir=Files.createDirectories(base.resolve(mode));
      var p=new Engine.Profile(dir,"Horizon","FPS Boost",Engine.MC,"Fabric");
      Files.writeString(dir.resolve("vesper.properties"),"name=Horizon\nkind=FPS Boost\n");
      var mods=p.game().resolve("mods");
      jar(mods.resolve("interop.jar"),"nuit_interop",ver,dep("nuit"));
      boolean parked=mode.equals("parked");
      var nuit=parked?Content.parked(p,"sky.jar"):mods.resolve("sky.jar");
      jar(nuit,"nuit",mode.equals("wrong")?"1.0.0-beta.4":ver,mode.equals("chain")?dep("extra"):mode.equals("breaks")?dep("missing"):"");
      if(mode.equals("ambiguous"))jar(mods.resolve("second.jar"),"nuit",ver,"");
      jar(mods.resolve("other.jar"),"extra",ver,"");
      Files.writeString(Content.stateFile(p),"mods/other.jar=disabled\n"+(parked?"":"mods/sky.jar="+(Set.of("removed","backend-off").contains(mode)?mode:"disabled")+"\n")+(mode.equals("ambiguous")?"mods/second.jar=disabled\n":""));
      var original=RepairLog.inventory(p);
      var trial=Compatibility.stageRepair(engine,p,dir.resolve("start"),List.of(),original);
      var before=Compatibility.inspect(trial,List.of());
      assert before.issues().size()==1 && before.issues().getFirst().target().equals("nuit"):before.issues();
      var local=Compatibility.snapshot(trial,dir.resolve("local"),true);
      var ok=Compatibility.restoreLocal(local,List.of(),before);
      assert ok==Set.of("disabled","parked","undo","chain").contains(mode):mode;
      assert original.equals(RepairLog.inventory(p));
      if(ok){
        try{Compatibility.confirm(p,local,original,x->!mode.equals("undo"));assert !mode.equals("undo");}
        catch(IOException ex){if(!mode.equals("undo")||!ex.getMessage().contains("undone"))throw ex;}
        if(mode.equals("undo"))assert original.equals(RepairLog.inventory(p));
        else{
          assert Compatibility.inspect(p,List.of()).issues().isEmpty();
          assert Content.active(Engine.read(Content.stateFile(p)),"other.jar")==mode.equals("chain");
        }
      }
      System.out.println(mode+" passed");
    }
    Modpack.removeTree(base);
 }
}
