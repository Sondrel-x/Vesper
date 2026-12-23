package vesper.engine.settings;

import java.nio.file.*;
import java.io.IOException;

public final class VideoSettingsCheck {
    public static void main(String[] args)throws IOException{
        var middle=VideoAccess.placement(320,240,java.util.List.of(
                new VideoAccess.Box(0,0,100,240),new VideoAccess.Box(220,0,100,240)));
        if(middle==null||middle.x()<102||middle.x()+middle.w()>218)throw new AssertionError();
        if(VideoAccess.replace(true,true)||!VideoAccess.replace(true,false)
                ||VideoAccess.replace(false,false)||VideoAccess.replace(false,true))throw new AssertionError();
        var blocked=new VideoAccess.Box(0,210,320,30);
        var box=VideoAccess.placement(320,240,java.util.List.of(blocked));
        if(box==null||box.overlaps(blocked)||VideoAccess.placement(100,100,java.util.List.of())!=null)
            throw new AssertionError();
        checkReport();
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

    private static com.google.gson.JsonObject report(){
        var root=new com.google.gson.JsonObject();
        var modules=new com.google.gson.JsonObject();
        var entry=new com.google.gson.JsonObject();
        root.add("modules",modules);
        modules.add("videosettings",entry);
        entry.addProperty("state","on");
        VideoStats.report(root);
        return entry;
    }

    private static void checkReport(){
        try{
            if(!report().get("state").getAsString().equals("off"))throw new AssertionError();
            var screen=new VideoStats();
            screen.built(false);
            screen.built(false);
            new VideoStats().built(true);
            var entry=report();
            if(!entry.get("engaged").getAsBoolean()||!entry.get("state").getAsString().equals("on")
                    ||entry.get("screenBuilds").getAsInt()!=3||entry.get("screenOpens").getAsInt()!=2
                    ||entry.get("videoReplacements").getAsInt()!=1||entry.get("sodiumPageOpens").getAsInt()!=1)
                throw new AssertionError();
            VideoStats.failures++;
            if(report().get("engaged").getAsBoolean()||!report().get("state").getAsString().equals("off"))throw new AssertionError();
        }finally{
            VideoStats.opens=VideoStats.builds=VideoStats.failures=VideoStats.replacements=VideoStats.sodiumPageOpens=0;
        }
    }
}
