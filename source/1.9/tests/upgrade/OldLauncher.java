import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Runs inside the Vesper 2.1 launcher's own classes (UpgradeTest compiles them from the tag v2.1), so the data an
 * update starts from is written by the released code and not by a copy of it. Only throwaway folders are used.
 *
 * setup: the profiles, accounts, mods, packs and settings of a 2.1 player.
 * back:  the same folder opened by 2.1 again after 2.2 used it. Prints one "key TAB value" line per finding.
 * hang:  keeps a file open and does not end, to test the time limit.
 */
class OldLauncher {
    /** A small stand-in for a mod: the same bytes for the same name in both launchers. */
    static byte[] jar(String slug,String file)throws IOException{
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            var entry=new ZipEntry("fabric.mod.json");entry.setTime(0);zip.putNextEntry(entry);
            zip.write(("{\"schemaVersion\":1,\"id\":\""+slug.toLowerCase(Locale.ROOT)+"\",\"version\":\"1.0.0\",\"name\":\""+file+"\"}").getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }
    /** The catalog with the real names, groups and dependencies, but small local files that are already downloaded. */
    static Engine local(Path base)throws Exception{
        var e=new Engine(base);var mods=new ArrayList<Engine.Mod>();
        for(var m:e.catalog){
            Path made=Files.write(e.cache.resolve("made.tmp"),jar(m.slug(),m.file()));String hash=Engine.hash(made);
            Files.move(made,e.cache.resolve(hash+".jar"),StandardCopyOption.REPLACE_EXISTING);
            mods.add(new Engine.Mod(m.group(),m.slug(),m.id(),m.file(),hash,"https://localhost:1/x.jar",m.deps()));
        }
        var field=Engine.class.getDeclaredField("catalog");field.setAccessible(true);field.set(e,List.copyOf(mods));
        return e;
    }
    static Path mods(Engine.Profile p){return p.game().resolve("mods");}
    static void write(Path file,String text)throws IOException{Files.createDirectories(file.getParent());Files.writeString(file,text);}
    static void say(String key,Object value){System.out.println(key+"\t"+String.valueOf(value).replace("\r","").replace("\n"," | "));}
    interface Try{void run()throws Exception;}
    static String result(Try t){try{t.run();return "ok";}catch(Exception ex){return ex.getMessage()==null?ex.toString():ex.getMessage();}}
    static String file(Engine e,String slug){return e.catalog.stream().filter(m->m.slug().equals(slug)).findFirst().orElseThrow().file();}

    public static void main(String[] a)throws Exception{
        if(a[0].equals("hang"))try(var held=new FileOutputStream(new File(a[1],"held.txt"))){held.write(1);Thread.sleep(600_000);}
        var e=local(Path.of(a[1]));
        if(a[0].equals("setup"))setup(e);else back(e);
        System.exit(0);
    }
    static void setup(Engine e)throws Exception{
        var fps=e.create("Velocity","FPS Boost");var qol=e.create("Horizon","FPS + QoL");
        var own=e.create("Workshop","Custom");var pvp=e.create("Arena","Competitive PvP");
        for(var p:List.of(fps,qol,own,pvp)){
            write(p.game().resolve("saves/World/level.dat"),"world of "+p.name());
            write(p.game().resolve("options.txt"),"maxFps:120\nresourcePacks:[\"vanilla\"]\nkey_key.jump:key.keyboard.space\n");
            write(p.game().resolve("servers.dat"),"servers of "+p.name());
            e.prepare(p,s->{});
        }
        // Mods: one of the player's own on, one off, and preset mods switched off or removed under Content.
        for(String name:List.of("own-on","own-off")){
            Path src=e.base.resolve(name+".jar");Files.write(src,jar(name,name+".jar"));
            for(var p:List.of(qol,own))e.importMod(p,src);
            Files.delete(src);
        }
        for(var p:List.of(qol,own))Content.change(p,new Content.Item("mods","own-off.jar",true,true,false),false,false);
        Content.change(qol,new Content.Item("mods",file(e,"simple-voice-chat"),true,true,true),false,false);
        Content.change(qol,new Content.Item("mods",file(e,"appleskin"),true,true,true),false,false);
        Content.change(qol,new Content.Item("mods",file(e,"entityculling"),true,true,true),false,true);
        // The HUD off in one profile; installed as a file in another, as "Play via Minecraft Launcher" does.
        Content.change(pvp,new Content.Item("mods",pvp.hudName(),true,true,true),false,false);
        e.installHud(fps);
        // Packs, shared with every profile, and one shader pack.
        Path pack=qol.game().resolve("resourcepacks/Mine.zip");Files.createDirectories(pack.getParent());Files.write(pack,jar("pack","pack"));
        Content.setPack(qol,"Mine.zip",true);SharedPacks.publish(e,qol);
        for(var p:List.of(fps,own,pvp))e.prepare(p,s->{});
        write(qol.game().resolve("shaderpacks/Shader.zip"),"shader");Content.setShader(qol,"Shader.zip",true);
        // Settings, outfit and accounts. The sign-in files hold no real data.
        var personal=new Properties();personal.setProperty("ram","6");personal.setProperty("nickname","Main");personal.setProperty("accent","#aa3366");
        Engine.save(qol.dir().resolve("personal.properties"),personal);
        write(qol.game().resolve("config/vesper-cosmetics.properties"),"style=koi,ember,sin_envy\ncosmeticsEnabled=true\n");
        write(qol.game().resolve("config/sonder-hud.properties"),"fps.x=12\n");
        var launcher=new Properties();launcher.setProperty("lastProfile",qol.dir().getFileName().toString());launcher.setProperty("discordPresence","true");
        Engine.save(e.base.resolve("launcher.properties"),launcher);
        var shelf=new AccountShelf(e.base);
        write(e.base.resolve("microsoft-session.bin"),"fake first account");write(e.base.resolve("verified-player.properties"),"name=First\n");
        var second=shelf.create();write(second.vault(),"fake second account");write(second.base.resolve("verified-player.properties"),"name=Second\n");
        shelf.activate(second);
        say("profiles",e.profiles().size());
    }
    static void back(Engine e)throws Exception{
        var names=new TreeSet<String>();
        for(var p:e.profiles()){
            names.add(p.name());
            say("prepare "+p.name(),result(()->e.prepare(p,s->{})));
            // The installed file only matters for "Play via Minecraft Launcher"; Vesper's own launch brings its HUD along.
            say("hud file "+p.name(),result(()->e.installHud(p)));
            say("launch hud "+p.name(),result(()->{try(var mods=RenderCompatibility.launchMods(p)){
                if(Content.active(Engine.read(Content.stateFile(p)),p.hudName())&&!Files.isRegularFile(mods.dir().resolve("Vesper-HUD.jar")))throw new IOException("no HUD");
            }}));
            // Two versions of one mod that would load together.
            var state=Engine.read(Content.stateFile(p));var seen=new TreeMap<String,List<String>>();
            try(var files=Files.list(mods(p))){
                for(Path f:files.sorted().toList()){
                    String n=f.getFileName().toString();
                    if(!n.endsWith(".jar")||ProfileUpgrade.isHud(n)||!Content.active(state,n))continue;
                    for(var m:Compatibility.read(f))seen.computeIfAbsent(m.id(),k->new ArrayList<>()).add(n);
                }
            }
            seen.values().removeIf(l->l.size()<2);
            say("twice "+p.name(),seen.keySet());
            say("off "+p.name(),new TreeMap<>(state));
        }
        say("profiles",names);
        say("account",new AccountShelf(e.base).current().profile().getProperty("name"));
    }
}
