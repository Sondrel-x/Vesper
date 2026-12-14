import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class ProfileUpgrade {
    // Preview 7 only published its marker after the last complete profile.
    // Never traverse game files or use an incomplete copy as the source of truth.
    static Path home(Path current) {
        if(Files.exists(current.resolve("profile-import-v1.done")))return current;
        Path old=current.resolveSibling(".sonder-client");
        if(Files.isDirectory(old,NOFOLLOW_LINKS) &&
           (Files.isDirectory(old.resolve("instances"),NOFOLLOW_LINKS) ||
            Files.isDirectory(old.resolve("Prism/instances"),NOFOLLOW_LINKS) ||
            Files.isRegularFile(old.resolve("launcher.properties")) ||
            Files.isDirectory(old.resolve("accounts"),NOFOLLOW_LINKS)))return old;
        return current;
    }
    static boolean lock(Path base)throws IOException{
        Files.createDirectories(base);
        var channel=FileChannel.open(base.resolve("launcher.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        try{
            var lock=channel.tryLock();
            if(lock==null){channel.close();return false;}
            Runtime.getRuntime().addShutdownHook(new Thread(()->{try{lock.release();channel.close();}catch(IOException ignored){}}));
            return true;
        }catch(IOException|RuntimeException e){channel.close();throw e;}
    }
    static Path settings(Path dir,String preferred){
        Path current=dir.resolve(preferred),old=dir.resolve("sonder.properties");
        return !Files.exists(current)&&Files.isRegularFile(old)?old:current;
    }
    static String hud(Path dir,String preferred){
        return settings(dir,"vesper.properties").endsWith("sonder.properties")?"Sonder-HUD.jar":preferred;
    }
    static String display(String text){
        String base=Path.of(System.getProperty("user.home"),".sonder-client").toString();
        for(String suffix:new String[]{"Prism/instances","instances"}){
            String root=Path.of(base,suffix).toString()+java.io.File.separator;
            text=text.replace(root+"sonder-","Vesper profiles/vesper-").replace(root,"Vesper profiles/");
        }
        return text.replace(base,"Vesper data");
    }
    static boolean isHud(String file){
        return file.equalsIgnoreCase("Sonder-HUD.jar")||file.equalsIgnoreCase("Vesper-HUD.jar");
    }
}
