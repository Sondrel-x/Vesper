package vesper.party;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import net.minecraft.class_310;
import net.minecraft.class_642;

/**
 * Tells the launcher which multiplayer server this game is on, for friends and parties (the launcher shares it only as the
 * player chose). Once a second it writes vesper-session.json in the game folder: {"server":"host[:port]"|null,"pid":n}.
 * Singleplayer and LAN-hosted worlds are reported as null; only a changed value is written.
 */
public final class ServerStatus {
    private ServerStatus(){}
    private static int ticks;
    private static String last="\u0000";

    public static void tick(class_310 mc){
        if(++ticks<20)return;ticks=0;
        String server=null;
        try{
            class_642 entry=mc.method_1558();
            if(entry!=null&&!mc.method_1542())server=entry.field_3761;
        }catch(Throwable ignored){}
        if(server!=null&&!server.matches("[A-Za-z0-9.:\\[\\]-]{1,255}"))server=null;
        if(java.util.Objects.equals(server,last))return;
        last=server;
        String json="{\"server\":"+(server==null?"null":"\""+server+"\"")+",\"pid\":"+ProcessHandle.current().pid()+"}";
        Path tmp=null;
        try{
            // A new, uniquely named file (never an existing path or link), then an atomic replace.
            Path dir=mc.field_1697.toPath();
            tmp=Files.createTempFile(dir,"vesper-session",".tmp");
            Files.writeString(tmp,json,StandardCharsets.UTF_8);
            Files.move(tmp,dir.resolve("vesper-session.json"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            tmp=null;
        }catch(Exception ignored){last="\u0000";}
        finally{if(tmp!=null)try{Files.deleteIfExists(tmp);}catch(Exception ignored){}}
    }
}
