import java.awt.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.swing.JOptionPane;

/**
 * After a failed launch: explain the cause found by {@link CrashDoctor} in plain words and offer the one fix the
 * launcher can apply safely. Nothing changes without the player's click, and a restore point is saved first
 * (Restore points can undo it). Mods are only turned off, never deleted. Fixes Vesper cannot apply itself
 * (Fabric Loader, Java, graphics driver) are shown as advice.
 */
final class CrashRepair {
    /** What to offer: an applicable fix (action non-null) or advice only. */
    record Plan(String cause,String text,String action,String target,String button){}

    /** Pure decision, unit-tested: findings plus installed mods (mod id -> "version\tjar file name") -> plan. */
    static Plan plan(List<CrashDoctor.Finding> findings,Map<String,String> mods,int ramMb,int maxRamMb){return plan(findings,mods,ramMb,maxRamMb,true);}
    static Plan plan(List<CrashDoctor.Finding> findings,Map<String,String> mods,int ramMb,int maxRamMb,boolean bisectAllowed){
        if(findings.isEmpty())return null;
        var why=new StringBuilder();
        for(var f:findings)why.append("• ").append(f.summary()).append('\n');
        for(var f:findings)for(var fix:f.fixes()){
            switch(fix.action()){
                case "DISABLE_MOD","REMOVE_MOD" -> {
                    String id=fix.target().split(" ")[0],version=fix.target().contains(" ")?fix.target().substring(id.length()+1):null;
                    String jar=jarFor(mods,id,version);
                    if(jar!=null)return new Plan(f.cause(),why+"\nVesper can turn off "+jar+" for this profile.","DISABLE_MOD",jar,"Turn it off");
                }
                case "RAISE_MEMORY" -> {
                    int next=Math.min(maxRamMb,ramMb+2048);
                    if(next>ramMb)return new Plan(f.cause(),why+"\nVesper can give Minecraft "+next/1024+" GB of memory instead of "+ramMb/1024+" GB.","RAISE_MEMORY",Integer.toString(next),"Use "+next/1024+" GB");
                }
                case "RESET_CONFIG" -> {
                    if(fix.target().startsWith("config/")&&!fix.target().contains(".."))
                        return new Plan(f.cause(),why+"\nVesper can move the broken "+fix.target()+" aside so the mod writes a fresh one.","RESET_CONFIG",fix.target(),"Reset this file");
                }
                case "BISECT" -> {
                    if(!bisectAllowed)continue;
                    return new Plan(f.cause(),why+"\nNo single mod is named. Vesper's mod finder can test halves of your mods to find the cause.","BISECT","","Find the mod");
                }
                default -> {}
            }
        }
        return new Plan(findings.get(0).cause(),why+"\n"+advice(findings),null,"",null);
    }
    static String advice(List<CrashDoctor.Finding> findings){
        var out=new StringBuilder();
        for(var f:findings)for(var fix:f.fixes()){
            String line=switch(fix.action()){
                case "UPDATE_LOADER" -> "A mod needs Fabric Loader "+fix.detail()+" or newer. Update Vesper, or turn off the newest mods you added.";
                case "USE_JAVA" -> "A mod needs Java "+fix.detail()+". Turn that mod off, or use a version of it made for Java 21.";
                case "INSTALL_MOD" -> "A required mod is missing: "+fix.target()+". Use Auto-fix under Content to install it.";
                case "UPDATE_DRIVER" -> "Update your graphics driver from your GPU maker's website.";
                case "REMOVE_JVM_FLAGS" -> "Java itself crashed. Remove any extra Java arguments you added (experimental options), then try again.";
                case "UPDATE_JAVA" -> "If it happens again, update Java (Vesper downloads its own Java when you reinstall the profile's runtime).";
                case "USE_DEDICATED_GPU" -> "On laptops, set Vesper to use the dedicated graphics card.";
                case "DISABLE_SHADERS" -> "Turn off the shader pack, then try again.";
                case "REPLACE_MOD" -> "Replace "+fix.target()+" with the version made for Minecraft 1.21.11.";
                default -> null;
            };
            if(line!=null&&out.indexOf(line)<0)out.append(line).append('\n');
        }
        return out.length()==0?"Open the crash report for details.":out.toString().strip();
    }
    static String jarFor(Map<String,String> mods,String id,String version){
        String v=mods.get(id);
        if(v==null)return null;
        String[] parts=v.split("\t",2);
        if(version!=null&&!version.equals(parts[0])){
            String older=mods.get(id+"@"+version);
            return older==null?null:older.split("\t",2)[1];
        }
        return parts[1];
    }

    static Plan vulkan(List<String> lines){
        for(String line:lines){
            String s=line.toLowerCase(Locale.ROOT);
            // Crash reports list every loaded mod, so a bare "vulkanmod" says nothing: look for its code or the Vulkan driver.
            if(s.contains("net.vulkanmod.")||s.contains("vulkan-1.dll")||s.contains("libvulkan")||s.contains("vk_error"))
                return new Plan("VULKAN","The log mentions VulkanMod or the Vulkan driver. Try OpenGL for this profile.","OPENGL","","Switch back to OpenGL");
        }
        return null;
    }

    /** Called from the failed-launch handler. Returns true when it handled the dialog. */
    static void afterVulkanFailure(Engine.Profile p,boolean retry)throws IOException{
        RenderBackend.write(p,retry?RenderBackend.ENGINE_VULKAN:RenderBackend.OPENGL);
    }
    static boolean failedVulkanStart(Engine.Profile p,long started,List<String> lines)throws IOException{
        Path marker=p.game().resolve("vesper-vulkan-running");
        return RenderBackend.read(p)==RenderBackend.ENGINE_VULKAN && Files.isRegularFile(marker)
            && Files.getLastModifiedTime(marker).toMillis()>=started
            && lines.stream().noneMatch(line->line.contains("Vesper engine: vkgame shows the game with Vulkan"));
    }
    static boolean offer(RepairGuard guard,Component parent,Engine engine,Engine.Profile p,long started,String result){
        Plan plan;
        try{
            var lines=new ArrayList<String>();
            Path log=Game.launchLog(p);
            if(Files.isRegularFile(log))lines.addAll(CrashDoctor.lines(log));
            var files=new ArrayList<Path>();
            for(var dir:List.of(p.game(),p.game().resolve("crash-reports")))if(Files.isDirectory(dir))try(var s=Files.list(dir)){
                for(Path f:s.toList()){String n=f.getFileName().toString();
                    if((n.startsWith("hs_err_pid")||dir.endsWith("crash-reports")&&n.endsWith(".txt"))&&Files.getLastModifiedTime(f).toMillis()>started-2000)files.add(f);}
            }
            var props=Engine.personalSettings(p);
            int ram=Integer.parseInt(props.getProperty("ram",Tuning.defaultMemory()));
            int max=(int)Math.max(ram,Math.min(16384,Tuning.systemMemoryGb()*1024*3/4));
            plan=null;
            if(failedVulkanStart(p,started,lines)){
                String[] options={"Stay with OpenGL","Try Vulkan again"};
                int retry=JOptionPane.showOptionDialog(parent,"The game failed to start with Vulkan. It goes back to OpenGL after a failed start.",
                    "Vesper engine",JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,options,options[0]);
                afterVulkanFailure(p,retry==1);
                return true;
            }
            if(RenderBackend.read(p)==RenderBackend.VULKAN){
                plan=vulkan(lines);
                for(Path file:files)if(plan==null)plan=vulkan(CrashDoctor.lines(file));
            }
            if(plan==null)plan=plan(CrashDoctor.diagnose(lines,files),installed(p),ram,max,!Bisect.running(p)); // never restart a search in progress
        }catch(Exception ex){return false;}
        if(plan==null)return false;
        String[] choices=plan.action()==null?new String[]{"Show crash details","Close"}:new String[]{plan.button(),"Show crash details","Close"};
        int choice=JOptionPane.showOptionDialog(parent,result+"\n\n"+plan.text(),"Vesper Launcher",JOptionPane.DEFAULT_OPTION,
            JOptionPane.ERROR_MESSAGE,null,choices,choices[0]);
        if(choice<0||choices[choice].equals("Close"))return true;
        if(choices[choice].equals("Show crash details"))return false;
        if(!guard.begin(p.dir(),plan.cause(),plan.target())){
            JOptionPane.showMessageDialog(parent,"This repair was already attempted for this profile. Review the crash details or use Restore points before trying again.");
            return false;
        }
        try{
            // A restore point only brings back files that existed: make sure the file this fix writes is captured.
            if("RAISE_MEMORY".equals(plan.action())&&!Files.exists(p.dir().resolve("personal.properties")))Engine.personalSettings(p,new Properties());
            RestorePoints.create(p,"Before crash fix ("+plan.cause().toLowerCase(Locale.ROOT).replace('_',' ')+")");
            String done=apply(engine,p,plan);
            JOptionPane.showMessageDialog(parent,done+"\nPress Play to try again. Restore points can undo this.");
        }catch(Exception ex){
            guard.release(p.dir(),plan.cause(),plan.target());
            JOptionPane.showMessageDialog(parent,"The fix could not be applied: "+ex.getMessage(),"Vesper Launcher",JOptionPane.ERROR_MESSAGE);
        }
        return true;
    }
    static String apply(Engine engine,Engine.Profile p,Plan plan)throws Exception{
        Engine.checkSettings(p);
        switch(plan.action()){
            case "OPENGL" -> {
                RenderBackend.write(p,RenderBackend.OPENGL);
                return "Switched "+p.name()+" back to OpenGL.";
            }
            case "DISABLE_MOD" -> {
                // Same path as the Content page's switch: Vesper profiles select enabled files at launch, others park the jar.
                Content.change(p,new Content.Item("mods",plan.target(),true,true,false),false,false);
                return plan.target()+" is turned off for "+p.name()+".";
            }
            case "RAISE_MEMORY" -> {
                var props=Engine.personalSettings(p);props.setProperty("ram",plan.target());Engine.personalSettings(p,props);
                return "Minecraft now gets "+Integer.parseInt(plan.target())/1024+" GB of memory.";
            }
            case "RESET_CONFIG" -> {
                Path root=p.game().resolve("config").toRealPath(),file=p.game().resolve(plan.target()).normalize();
                if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException(plan.target()+" is no longer there.");
                // Real paths: a junction or link inside config/ must not lead the rename outside the profile.
                if(!file.getParent().toRealPath().startsWith(root))throw new IOException("not a config file");
                String kept=file.getFileName()+".broken-"+System.currentTimeMillis();
                Files.move(file,file.resolveSibling(kept));
                return plan.target()+" was moved aside (kept as "+kept+"); the mod will write a fresh one.";
            }
            case "BISECT" -> {return Bisect.start(engine,p);}
            default -> throw new IOException("unknown fix "+plan.action());
        }
    }
    /** Installed top-level mods: id -> "version\tjar", plus "id@version" entries so duplicates can be told apart. */
    static Map<String,String> installed(Engine.Profile p){
        var out=new LinkedHashMap<String,String>();var nested=new LinkedHashMap<String,String>();
        Path dir=p.game().resolve("mods");
        if(!Files.isDirectory(dir))return out;
        Properties state;try{state=Engine.read(Content.stateFile(p));}catch(IOException ex){state=new Properties();}
        final Properties controls=state;
        try(var s=Files.list(dir)){
            // Only jars that will actually launch: Vesper profiles keep turned-off jars in mods/.
            for(Path jar:s.filter(f->f.toString().endsWith(".jar")&&Content.active(controls,f.getFileName().toString())).sorted().toList())try{
                for(var m:Compatibility.read(jar)){
                    String v=m.version()+"\t"+jar.getFileName();
                    if(m.nested()){nested.putIfAbsent(m.id(),v);continue;} // a bundled library maps to the jar that carries it
                    out.putIfAbsent(m.id(),v);out.put(m.id()+"@"+m.version(),v);
                }
            }catch(Exception ignored){}
        }catch(IOException ignored){}
        nested.forEach(out::putIfAbsent);
        return out;
    }
}
