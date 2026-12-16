import java.nio.file.Path;

/**
 * On laptops with two graphics chips, Windows often starts Java on the slower
 * integrated one. This sets the per-user Windows graphics preference for the
 * game's Java executable to "High performance", the same switch as
 * Settings > System > Display > Graphics. It changes nothing on other systems.
 */
final class Gpu {
    static volatile boolean enabled=true;
    static final String KEY="HKCU\\Software\\Microsoft\\DirectX\\UserGpuPreferences";
    static void prefer(Path exe){
        if(!enabled||!System.getProperty("os.name","").startsWith("Windows"))return;
        try{
            var proc=new ProcessBuilder("reg","add",KEY,"/v",exe.toAbsolutePath().toString(),"/t","REG_SZ","/d","GpuPreference=2;","/f")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            proc.waitFor(5,java.util.concurrent.TimeUnit.SECONDS);
        }catch(Exception ignored){ /* The game still starts on the default GPU. */ }
    }
}
