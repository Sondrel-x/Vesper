package vesper.hud;

import java.nio.file.*;
import java.util.*;

public final class SetupStoreTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static SetupStore create(Path root)throws Exception{
        Path p=root.resolve("instances/vesper-"+UUID.randomUUID());
        Files.createDirectories(p.resolve(".minecraft/logs"));
        Files.writeString(p.resolve("vesper.properties"),"name=Same name");
        Files.writeString(p.resolve(".minecraft/options.txt"),"enableVsync:true");
        return new SetupStore(p);
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("vesper-setup-test");
        try{
            var a=create(root);var b=create(root);
            check(a.fresh()&&b.fresh()&&a.last().isEmpty());
            Properties values=new Properties();
            for(String k:SetupStore.KEYS)values.setProperty(k,"1");
            values.setProperty("music","0.25");values.setProperty("light","true");
            values.setProperty("layout","never copied");
            a.save(values);values.remove("layout");
            check(!a.fresh()&&a.read().equals(values));
            check(b.fresh()&&b.read().isEmpty()&&b.last().equals(values));
            check(Files.notExists(b.profile().resolve(SetupStore.FILE)));
            byte[] before=Files.readAllBytes(a.profile().resolve(SetupStore.FILE));
            b.save(null);
            check(!b.fresh()&&b.read().isEmpty()&&a.last().isEmpty());
            check(Arrays.equals(before,Files.readAllBytes(a.profile().resolve(SetupStore.FILE))));
            check(Files.readString(b.profile().resolve(".minecraft/options.txt")).equals("enableVsync:true"));
            var old=create(root);
            Files.createFile(old.profile().resolve(".minecraft/logs/old.log.gz"));
            check(!old.fresh());
            var p=new Properties();p.setProperty("vesper.preset","custom");
            check(SetupStore.interactive(new String[0],p));
            for(String flag:List.of("--quickPlaySingleplayer","--quickPlayMultiplayer","--quickPlayRealms","--server"))
                check(!SetupStore.interactive(new String[]{flag},p));
            for(String key:List.of("vesper.bench.join","vesper.render.probe","fabric.gameTest")){
                p.setProperty(key,"1");check(!SetupStore.interactive(new String[0],p));p.remove(key);
            }
            for(int width:new int[]{320,360,427,640,960}){
                int panel=SetupStore.width(width);
                check((panel-32)/4>=49 && width-panel-(width-panel)/6>=72);
            }
            System.out.println("SetupStoreTest passed");
        }finally{
            try(var paths=Files.walk(root)){for(var p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
        }
    }
}
