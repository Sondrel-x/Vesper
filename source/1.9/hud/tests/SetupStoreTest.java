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
            check(SetupStore.approach(0,1,150,30)==.5f);
            check(SetupStore.approach(1,0,900,30)==0);
            check(SetupStore.approach(0,1,0,0)==1);
            check(SetupStore.percent(a.read(),"shieldHeight",100)==100);
            check(SetupStore.moveFocus(0,258,true,13)==12);
            check(SetupStore.moveFocus(12,258,false,13)==0);
            for(int k=262;k<=265;k++)check(SetupStore.moveFocus(0,k,false,13)==(k%2==1?12:1));
            check(a.fresh()&&b.fresh()&&a.last().isEmpty());
            Properties values=new Properties();
            for(String k:SetupStore.KEYS)values.setProperty(k,"1");
            values.setProperty("music","0.25");values.setProperty("light","true");
            values.setProperty("layout","never copied");
            values.setProperty("fireHeight","60");
            values.setProperty("editorShortcut","true");
            values.setProperty("fullbright","true");
            values.setProperty("brightFade","30");
            values.setProperty("shieldHeight","80");
            values.setProperty("watermark","110");
            a.save(values);
            check(SetupStore.percent(a.read(),"fireHeight",100)==60);
            check(SetupStore.percent(a.read(),"watermark",0)==0);
            check(SetupStore.percent(b.read(),"fireHeight",100)==100);
            check(!Boolean.parseBoolean(b.read().getProperty("editorShortcut")));
            check(SetupStore.percent(a.read(),"shieldHeight",100)==80);
            check(SetupStore.percent(b.read(),"shieldHeight",100)==100);
            check(!Boolean.parseBoolean(b.read().getProperty("fullbright")));
            check(SetupStore.percent(a.read(),"fireFade",0)==0);
            values.remove("layout");
            check(!a.fresh()&&a.read().equals(values));
            check(b.fresh()&&b.read().isEmpty()&&b.last().equals(values));
            check(Files.notExists(b.profile().resolve(SetupStore.FILE)));
            byte[] before=Files.readAllBytes(a.profile().resolve(SetupStore.FILE));
            b.save(null);
            check(!b.fresh()&&b.read().isEmpty()&&a.last().isEmpty());
            check(Arrays.equals(before,Files.readAllBytes(a.profile().resolve(SetupStore.FILE))));
            var copied=create(root);
            Files.write(copied.profile().resolve(SetupStore.FILE),before);
            check(copied.read().isEmpty());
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
