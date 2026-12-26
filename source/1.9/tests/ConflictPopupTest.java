import java.nio.file.*;
import java.util.*;

class ConflictPopupTest {
    static BenchmarkAdvisor.Row row(String label, double fps) {
        var setup = new BenchmarkAdvisor.Setup(label,"spin","preset","normal","flags","off","scene","opengl");
        return new BenchmarkAdvisor.Row(setup,fps,fps/2,fps/3,2,0);
    }

    public static void main(String[] args) throws Exception {
        assert ConflictPopup.clean(null).isEmpty();
        try {
            ConflictPopup.show(null,null,null,null,null,null,null,null);
            throw new AssertionError("off EDT");
        } catch (IllegalStateException expected) {}
        var rows = new ArrayList<BenchmarkAdvisor.Row>();
        for (int i=0;i<3;i++) {
            rows.add(row("a",100));
            rows.add(row("b",120));
        }
        assert ConflictPopup.measured(rows,"a","b").keep()==ConflictPopup.Choice.SECOND;
        assert ConflictPopup.measured(rows,"a","c")==null;
        rows.removeLast();
        assert ConflictPopup.measured(rows,"a","b")==null;

        Path root=Files.createTempDirectory("conflict-test");
        try {
            var p=new Engine.Profile(root.resolve("original"),"Original","vesper",Engine.MC,"Fabric");
            Files.createDirectories(p.game().resolve("mods"));
            Files.writeString(p.dir().resolve("vesper.properties"),"name=Original\nkind=vesper\n");
            Files.writeString(p.game().resolve("mods/xaerolib-1.0.jar"),"fixture");
            var metadata=com.google.gson.JsonParser.parseString("{\"id\":\"a\",\"version\":\"1\"}").getAsJsonObject();
            var a=new Compatibility.Mod(null,metadata,false);
            var other=metadata.deepCopy();
            other.addProperty("id","b");
            var b=new Compatibility.Mod(null,other,false);
            var csv=p.game().resolve("vesper-benchmarks.csv");
            String run="now,100,50,20,6000,balanced,fast,2.5,,,,,,,,mod:"+p.version()
                    +":a@1,menus,render=on;f3=default;particles=default,0.6,12,18,9,14,6,scene,opengl\n";
            Files.writeString(csv,run.repeat(3)+run.replace(":a@",":b@").replace(",100,",",120,").repeat(3));
            assert Compatibility.advice(p,a,b).keep()==ConflictPopup.Choice.SECOND;
            other.addProperty("version","2");
            assert Compatibility.advice(p,a,b)==null;
            var baseline=RepairLog.inventory(p);
            var fixed=Compatibility.snapshot(p,root.resolve("fixed"));
            Content.change(fixed,new Content.Item("mods","xaerolib-1.0.jar",true,true,false),false,false);
            Path added=fixed.game().resolve("mods/new.jar");
            Files.writeString(added,"fixture");
            var changes=RepairLog.publish(p,fixed,baseline);
            assert !Content.active(Engine.read(Content.stateFile(p)),"xaerolib-1.0.jar");
            assert Files.exists(p.game().resolve("mods/new.jar"));
            changes.undo();
            assert Files.notExists(Content.stateFile(p));
            assert Files.notExists(p.game().resolve("mods/new.jar"));
            assert Files.exists(p.game().resolve("mods/xaerolib-1.0.jar"));
        } finally { Modpack.removeTree(root); }
    }
}
