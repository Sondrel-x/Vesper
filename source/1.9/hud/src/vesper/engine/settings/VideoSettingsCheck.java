package vesper.engine.settings;

import java.nio.file.*;
import java.io.IOException;

public final class VideoSettingsCheck {
    public static void main(String[] args)throws IOException{
        Path f=Files.createTempFile("video-check",".properties");
        try{
            Files.writeString(f,"\ufeffENGINE : ON\n# keep\nengine=off\nengine=bad\nfuture=x\n");
            Preferences p=new Preferences(f);
            if(!p.get("engine").equals("off")||!p.get("missing").equals("auto"))throw new AssertionError();
            for(String expected:new String[]{"auto","on","off"}){
                p.cycle("engine");
                if(!new Preferences(f).get("engine").equals(expected)
                        ||!Files.readString(f).contains("# keep")||!Files.readString(f).contains("future=x"))
                    throw new AssertionError();
            }
            Files.writeString(f,"external=edit");
            try{p.cycle("engine");throw new AssertionError();}catch(IOException expected){}
            if(!Files.readString(f).equals("external=edit"))throw new AssertionError();
        }finally{Files.deleteIfExists(f);}
    }
}
