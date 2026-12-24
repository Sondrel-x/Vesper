import java.nio.file.*;
import java.util.*;

// Launcher wardrobe: a 2.1 outfit survives the first click, 2.2 customisation is kept, owner-locked capes stay locked.
class LauncherWardrobeTest {
    static LauncherWardrobe.Item item(List<LauncherWardrobe.Item> items,String id){
        return items.stream().filter(i->i.id().equals(id)).findFirst().orElseThrow();
    }
    public static void main(String[] args)throws Exception{
        String guest="00000000000000000000000000000000";
        var items=LauncherWardrobe.items(guest);
        for(String cape:List.of("slwi_rose","nug_hoard","rtg_crossroads","sondrel_void"))
            assert items.stream().noneMatch(i->i.id().equals(cape)):cape+" must stay locked";
        assert items.size()>=60:items.size();
        assert LauncherWardrobe.items("3cbc5769407a44fba76febdabd0ba19b").stream().anyMatch(i->i.id().equals("slwi_rose"));
        var ids=new HashSet<String>();for(var i:items)ids.add(i.id());
        var seen=new HashSet<String>();
        for(var i:items)for(String old:i.legacy())assert seen.add(old)&&!ids.contains(old):old+" maps twice or shadows a real id";

        var file=Files.createTempDirectory("wardrobe").resolve("vesper-cosmetics.properties");
        var p=new Properties();
        p.setProperty("style","jay,twilight,corona,luna,nug_hoard");p.setProperty("look0","koi");p.setProperty("favourites","comet");p.setProperty("quality.distance","48");
        Engine.save(file,p);
        var worn=LauncherWardrobe.equipped(p,items).keySet();
        // luna is a second pair of wings; nug_hoard belongs to someone else.
        assert worn.equals(Set.of("seraph_wings","twilight","vesper_crown")):worn;
        LauncherWardrobe.toggle(file,item(items,"scarf"),items);
        var after=Engine.read(file);
        assert Set.of(after.getProperty("look").split(",")).equals(Set.of("seraph_wings","twilight","vesper_crown","scarf")):after;
        for(String key:List.of("look0","favourites","quality.distance"))assert p.getProperty(key).equals(after.getProperty(key)):key;

        after.setProperty("look","phoenix_wings~s95~a2,twilight");Engine.save(file,after);
        LauncherWardrobe.toggle(file,item(items,"tide"),items); // swaps the cape, keeps the customised wings
        assert Engine.read(file).getProperty("look").equals("phoenix_wings~s95~a2,tide"):Engine.read(file);
        LauncherWardrobe.toggle(file,item(items,"tide"),items);
        assert Engine.read(file).getProperty("look").equals("phoenix_wings~s95~a2");
        System.out.println("LauncherWardrobeTest passed");
    }
}
