package vesper.engine;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class EngineConfigCheck{
    private EngineConfigCheck(){}
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void run(){
        Module m=new Module("particles","Particles",Set.of("particle_core"),true,Optional.empty());
        Module off=new Module("quiet","Quiet",Set.of(),false,Optional.empty());
        List<Module> modules=List.of(m,off);
        List<String> known=List.of(EngineConfig.MASTER,m.id(),off.id());
        String master="vesper.engine",key=master+"."+m.id(),offKey=master+"."+off.id();
        System.clearProperty(master);
        System.clearProperty(key);
        System.clearProperty(offKey);

        // Malformed lines: comments, blanks, case and whitespace are tolerated; the rest is reported.
        EngineConfig cfg=EngineConfig.parse(null,List.of(
                "# comment","! also comment","","  PARTICLES =  OFF  ","quiet:on",
                "nonsense","particles=maybe","unknown=on","quiet=auto","quiet=on"),known);
        check(cfg.source.equals("file"));
        check(cfg.values.equals(Map.of("particles","off","quiet","on")));
        check(cfg.ignored.size()==5);
        check(cfg.ignored.get(0).startsWith("line 6: no '='"));
        check(cfg.ignored.get(1).startsWith("line 7: bad value for particles"));
        check(cfg.ignored.get(2).equals("line 8: unknown key unknown"));
        check(cfg.ignored.get(3).startsWith("line 9: duplicate quiet"));
        check(cfg.ignored.get(4).startsWith("line 10: duplicate quiet"));

        // Defaults: no entry means the module's built-in default.
        EngineConfig empty=EngineConfig.parse(null,List.of(),known);
        check(Modules.state(m,id->false,empty).equals(new Modules.State(true,"default")));
        check(Modules.state(off,id->false,empty).equals(new Modules.State(false,"default")));

        // File values apply and are labelled as config.
        check(Modules.state(m,id->false,cfg).equals(new Modules.State(false,"config off")));
        check(Modules.state(off,id->false,cfg).equals(new Modules.State(true,"config on")));
        check(Modules.state(off,"particle_core"::equals,cfg).on());
        EngineConfig forced=EngineConfig.parse(null,List.of("particles=on"),known);
        check(Modules.state(m,"particle_core"::equals,forced).equals(new Modules.State(false,"conflicts with particle_core")));

        // Precedence: a -D flag beats the file, including -D...=auto.
        System.setProperty(key,"on");
        check(Modules.state(m,id->false,cfg).equals(new Modules.State(true,"explicit on")));
        System.setProperty(key,"auto");
        check(Modules.state(m,id->false,cfg).equals(new Modules.State(true,"default")));
        System.clearProperty(key);
        System.setProperty(offKey,"off");
        check(Modules.state(off,id->false,cfg).equals(new Modules.State(false,"explicit off")));
        System.clearProperty(offKey);

        // Master switch from the file, and -D overriding it.
        EngineConfig disabled=EngineConfig.parse(null,List.of("engine=off","quiet=on"),known);
        check(Modules.state(off,id->false,disabled).equals(new Modules.State(false,"engine disabled in config")));
        System.setProperty(master,"on");
        check(Modules.state(off,id->false,disabled).equals(new Modules.State(true,"config on")));
        System.setProperty(master,"off");
        check(Modules.state(off,id->false,cfg).equals(new Modules.State(false,"engine disabled")));
        System.clearProperty(master);

        // The generated file lists every module at its default and parses cleanly.
        String template=EngineConfig.template(Modules.ALL);
        EngineConfig round=EngineConfig.parse(null,template.lines().toList(),keys(Modules.ALL));
        check(round.ignored.isEmpty());
        check(round.values.size()==Modules.ALL.size()+1);
        check(round.values.values().stream().allMatch("auto"::equals));
        for(Module module:Modules.ALL){
            check(round.values.containsKey(module.id()));
            check(template.contains("# "+module.name()+" (auto: "));
        }
        check(template.chars().allMatch(c->c<128));

        // Disk: missing -> created with defaults; existing -> read; unreadable -> defaults.
        Path dir=null;
        try{
            dir=Files.createTempDirectory("vesper-engine-config");
            Path file=dir.resolve("config").resolve(EngineConfig.FILE);
            EngineConfig created=EngineConfig.load(file,modules);
            check(created.source.equals("created")&&created.values.isEmpty()&&created.error==null);
            check(Files.readString(file,StandardCharsets.US_ASCII).equals(EngineConfig.template(modules)));
            Files.writeString(file,"\u00ef\u00bb\u00bfquiet=on\nbogus\n",StandardCharsets.ISO_8859_1);
            EngineConfig read=EngineConfig.load(file,modules);
            check(read.source.equals("file")&&read.values.equals(Map.of("quiet","on"))&&read.ignored.size()==1);
            Path folder=dir.resolve("folder.properties");
            Files.createDirectory(folder);
            EngineConfig broken=EngineConfig.load(folder,modules);
            check(broken.source.equals("defaults")&&broken.values.isEmpty()&&broken.error.startsWith("unreadable"));
            check(Modules.state(m,id->false,broken).equals(new Modules.State(true,"default")));

            // Report lists values, -D overrides and ignored lines.
            System.setProperty(offKey,"off");
            JsonObject root=new JsonObject();
            read.report(root);
            System.clearProperty(offKey);
            JsonObject report=root.getAsJsonObject("config");
            check(report.get("source").getAsString().equals("file"));
            check(report.getAsJsonObject("values").get("quiet").getAsString().equals("on"));
            check(report.getAsJsonObject("overrides").get("quiet").getAsString().equals("off"));
            check(report.getAsJsonArray("ignored").size()==1);
            JsonObject brokenRoot=new JsonObject();
            broken.report(brokenRoot);
            check(brokenRoot.getAsJsonObject("config").get("error").getAsString().startsWith("unreadable"));
        }catch(IOException e){
            throw new AssertionError(e);
        }finally{
            if(dir!=null)try(var walk=Files.walk(dir)){
                walk.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});
            }catch(IOException ignored){}
        }

        // Unit checks run outside a game launch: startup must not have read or written a file.
        check(EngineConfig.current().path==null&&EngineConfig.current().values.isEmpty());
    }
    private static List<String> keys(List<Module> modules){
        List<String> keys=new ArrayList<>();
        keys.add(EngineConfig.MASTER);
        for(Module module:modules)keys.add(module.id());
        return keys;
    }
}
