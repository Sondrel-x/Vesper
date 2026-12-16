import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Finds the crash report a failed launch left behind and names the likely cause. */
record CrashReport(Path file,String description,String suspect){
    static CrashReport find(Engine.Profile p,long since){
        try{
            Path newest=null;long best=since-2000;
            var candidates=new ArrayList<Path>();
            Path reports=p.game().resolve("crash-reports");
            if(Files.isDirectory(reports))try(var list=Files.list(reports)){list.filter(f->f.toString().endsWith(".txt")).forEach(candidates::add);}
            try(var list=Files.list(p.game())){list.filter(f->f.getFileName().toString().startsWith("hs_err_pid")).forEach(candidates::add);}
            for(Path f:candidates){long m=Files.getLastModifiedTime(f).toMillis();if(m>best){best=m;newest=f;}}
            return newest==null?null:read(newest);
        }catch(IOException ex){return null;}
    }
    static CrashReport read(Path file)throws IOException{
        var lines=Files.readAllLines(file,StandardCharsets.UTF_8).stream().limit(4000).toList();
        String description="",suspect="";
        boolean jvm=file.getFileName().toString().startsWith("hs_err");
        for(int i=0;i<lines.size();i++){
            String line=lines.get(i).strip();
            if(line.startsWith("Description:"))description=line.substring(12).strip();
            // Fabric lists the mods whose code appears in the stack trace.
            if(line.startsWith("Suspected Mod")&&i+1<lines.size()){
                String next=lines.get(i+1).strip();
                if(!next.isEmpty()&&!next.startsWith("None"))suspect=next.replaceFirst("\\s*\\(.*$","");
            }
            if(suspect.isEmpty()&&line.contains("Mixin apply for mod ")){
                int at=line.indexOf("Mixin apply for mod ")+20;suspect=line.substring(at).split("\\s+")[0];
            }
            if(jvm&&description.isEmpty()&&line.startsWith("# Problematic frame:")&&i+1<lines.size())
                description="Java crashed in native code: "+lines.get(i+1).replaceFirst("^#\\s*","").strip();
        }
        if(jvm&&description.isEmpty())description="Java crashed. A graphics driver update often fixes this.";
        return new CrashReport(file,description,suspect);
    }
    String summary(){
        var text=new StringBuilder(description.isEmpty()?"Minecraft wrote a crash report.":description);
        if(!suspect.isEmpty())text.append("\nLikely cause: ").append(suspect).append(". Try disabling it under Content.");
        return text.toString();
    }
}
