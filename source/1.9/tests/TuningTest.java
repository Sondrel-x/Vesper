import java.nio.file.*;
import java.util.*;

// Every preset must start the JVM this test runs on (Java 21 in CI, Java 25 on macOS).
class TuningTest {
    public static void main(String[] args)throws Exception{
        int feature=Runtime.version().feature();
        Path java=Path.of(System.getProperty("java.home"),"bin","java");
        // Memory and collector only: no preset may change how the game connects or how its threads are scheduled.
        for(String mode:Tuning.MODES)for(int version:new int[]{21,25})for(String arg:Tuning.jvm(4,version,mode))
            if(!arg.startsWith("-Xm")&&!arg.startsWith("-XX:")||arg.contains("ThreadPriority"))
                throw new AssertionError(mode+": "+arg);
        for(String mode:Tuning.MODES){
            var cmd=new ArrayList<String>();cmd.add(java.toString());
            cmd.addAll(Tuning.jvm(2,feature,mode));cmd.add("-version");
            var proc=new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out=new String(proc.getInputStream().readAllBytes());
            if(proc.waitFor()!=0||out.contains("Ignoring option")||out.contains("Unrecognized"))
                throw new AssertionError(mode+" on Java "+feature+":\n"+out);
        }
        if(Tuning.recommendedMemory(8,20,false,false)!=3)throw new AssertionError("8 GB computer");
        if(Tuning.recommendedMemory(16,20,false,false)!=4)throw new AssertionError("16 GB computer");
        if(Tuning.recommendedMemory(4,20,false,false)!=2)throw new AssertionError("4 GB computer");
        if(Tuning.recommendedMemory(32,150,true,true)!=9)throw new AssertionError("large profile");
        if(Tuning.recommendedMemory(16,40,true,false)!=6)throw new AssertionError("distant terrain");
        System.out.println("Java tuning presets start on Java "+feature);
    }
}
