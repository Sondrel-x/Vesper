import java.io.IOException;
import java.nio.file.*;

/**
 * Moves and deletes mod jars that Windows may be holding open, usually because a
 * Minecraft started earlier is still running. Tries a few times, then reports the
 * file as locked instead of failing the launch.
 */
final class ModFiles {
    static final String LOCKED="locked-off";
    /** True when the file was moved (or is already gone), false when it stayed locked. */
    static boolean move(Path from,Path to)throws IOException{
        for(int attempt=0;;attempt++){
            try{
                if(!Files.exists(from))return true;
                Files.createDirectories(to.getParent());
                Files.move(from,to,StandardCopyOption.REPLACE_EXISTING);return true;
            }catch(FileSystemException ex){
                if(!locked(ex))throw ex;
                if(attempt>=4)return false;
                pause();
            }
        }
    }
    static boolean delete(Path file)throws IOException{
        for(int attempt=0;;attempt++){
            try{Files.deleteIfExists(file);return true;}
            catch(FileSystemException ex){
                if(!locked(ex))throw ex;
                if(attempt>=4)return false;
                pause();
            }
        }
    }
    /** Windows reports a held file as "being used by another process" (or access denied). */
    static boolean locked(FileSystemException ex){
        if(ex instanceof NoSuchFileException||ex instanceof FileAlreadyExistsException||ex instanceof DirectoryNotEmptyException)return false;
        String reason=String.valueOf(ex.getReason()).toLowerCase(java.util.Locale.ROOT);
        return ex instanceof AccessDeniedException||reason.contains("used by another process")||reason.contains("access is denied")||reason.contains("locked");
    }
    static String stillRunning(String file){
        return "Minecraft (or another program) is still using "+file+". Close any open Minecraft window, then launch again.";
    }
    private static void pause(){try{Thread.sleep(400);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
}
