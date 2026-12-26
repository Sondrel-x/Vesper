import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class CrashDoctorTest {
    static Path fixtures(){
        String override=System.getProperty("crash.fixtures");
        if(override!=null)return Path.of(override);
        for(Path p=Path.of("").toAbsolutePath();p!=null;p=p.getParent()){
            for(String sub:List.of("source/1.9/tests","1.9/tests","tests","")){
                Path dir=p.resolve(sub).resolve("crash-fixtures");
                if(Files.isRegularFile(dir.resolve("expected.tsv")))return dir;
            }
        }
        throw new AssertionError("Cannot find crash-fixtures");
    }

    static List<CrashDoctor.Finding> parse(String json){
        return Arrays.asList(new Gson().fromJson(json,CrashDoctor.Finding[].class));
    }

    public static void main(String[] args)throws Exception{
        assert CrashDoctor.diagnose(List.of("[LWJGL] [ThreadLocalUtil] Unsupported JNI version detected, this may result in a crash."),List.of())
            .stream().anyMatch(f->f.cause().equals("LWJGL_JAVA_MISMATCH")&&f.summary().contains("Java 21"));
        assert CrashDoctor.diagnose(List.of("Unsupported JNI version"),List.of()).isEmpty();
        Path dir=fixtures();
        for(String row:Files.readAllLines(dir.resolve("expected.tsv"))){
            if(row.isBlank() || row.startsWith("#"))continue;
            String[] c=row.split("\t",-1);
            var results=CrashDoctor.diagnose(Files.readAllLines(dir.resolve(c[0])),List.of());
            assert parse(CrashDoctor.json(results)).equals(results):row;
            assert results.stream().map(CrashDoctor.Finding::cause).distinct().count()==results.size():row;
            if(c[1].equals("NONE")){
                assert results.isEmpty():results;
                continue;
            }
            var finding=results.stream().filter(f->f.cause().equals(c[1])).findFirst()
                    .orElseThrow(()->new AssertionError(row+" got "+results));
            assert finding.evidence().size()<=5:row;
            var fix=finding.fixes().getFirst();
            assert fix.action().equals(c[2]):fix;
            assert fix.target().contains(c[3]) || fix.detail().contains(c[3]):fix;
            if(c[1].equals("MISSING_DEPENDENCY"))
                assert finding.fixes().stream().map(CrashDoctor.Fix::target).toList()
                        .equals(List.of("fabric-api","yet_another_config_lib_v3")):finding;
        }
        // Native crash inside the JVM's JIT compiler (real hs_err from an AOT-cache run): Java advice, not the driver.
        var jvm=CrashDoctor.diagnose(List.of(),List.of(dir.resolve("hs_err_pid1-jvm-c2.log")));
        assert jvm.size()==1 && jvm.get(0).cause().equals("JVM_CRASH") && jvm.get(0).fixes().get(0).action().equals("REMOVE_JVM_FLAGS"):jvm;
        var ids=List.of("xaerominimap","xaerolib","sodium","fabric-api","c2me-base");
        assert "xaerolib".equals(CrashDoctor.modFor("xaero.lib.common.event.CommonEvents",ids));
        assert "sodium".equals(CrashDoctor.modFor("net.caffeinemc.mods.sodium.client.render.Foo",ids));
        assert CrashDoctor.modFor("org.example.unknown.Thing",ids)==null;
        assert CrashDoctor.modFor("com.example.core.Renderer",List.of("core"))==null:"generic ids never match";
        // A warning stack trace in a log without a crash report never blames a mod.
        assert CrashDoctor.diagnose(List.of("[WARN] oops","java.lang.RuntimeException: x","\tat xaero.lib.common.Foo.bar(Foo.java:1)"),List.of()).isEmpty();
        Path log=dir.resolve("loader-and-java.log");
        var out=new ByteArrayOutputStream();
        PrintStream saved=System.out;
        try{
            System.setOut(new PrintStream(out,true,StandardCharsets.UTF_8));
            CrashDoctor.main(new String[]{log.toString()});
        }finally{System.setOut(saved);}
        var cli=parse(out.toString(StandardCharsets.UTF_8));
        assert cli.size()==2 && cli.equals(CrashDoctor.diagnose(Files.readAllLines(log),List.of()));
        var java=CrashDoctor.diagnose(List.of("UnsupportedClassVersionError: class file version 69.0"),List.of());
        assert java.getFirst().fixes().getFirst().detail().equals("25");
        Path game=Files.createTempDirectory("doctor");
        Path reports=game.resolve("crash-reports"), report=reports.resolve("crash.txt");
        Path nativeLog=game.resolve("hs_err_pid123.log");
        try{
            Files.createDirectory(reports);
            Files.writeString(report,"Description: unexpected failure");
            long when=Files.getLastModifiedTime(report).toMillis();
            assert CrashDoctor.diagnose(game,when).isEmpty();
            assert CrashDoctor.diagnose(game,when-1).getFirst().cause().equals("UNKNOWN_CRASH");
            Files.writeString(nativeLog,"# SIGSEGV");
            var nativeCrash=CrashDoctor.diagnose(game,0);
            assert nativeCrash.size()==1 && nativeCrash.getFirst().cause().equals("NATIVE_CRASH");
        }finally{
            for(Path path:List.of(nativeLog,report,reports,game))Files.deleteIfExists(path);
        }
        System.out.println("CrashDoctor verified.");
    }
}
