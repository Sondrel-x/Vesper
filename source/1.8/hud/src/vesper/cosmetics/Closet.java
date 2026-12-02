package vesper.cosmetics;
import java.util.*;
import net.minecraft.*;

final class Closet {
    record Item(String id,String name,String group,int color) {}
    private static final List<Item> original=List.of(
        new Item("slwi_rose","Velvet Rose","Capes",0xcf4261),
        new Item("nug_hoard","Nug's Hoard","Capes",0xffffff),
        new Item("rtg_crossroads","Crossroads","Capes",0xffffff),
        new Item("sondrel_void","Event Horizon","Capes",0xffffff),
        new Item("sin_greed","Greed","Capes",0xffffff),
        new Item("sin_wrath","Wrath","Capes",0xffffff),
        new Item("sin_envy","Envy","Capes",0xffffff),
        new Item("sin_pride","Pride","Capes",0xffffff),
        new Item("sin_lust","Lust","Capes",0xffffff),
        new Item("sin_gluttony","Gluttony","Capes",0xffffff),
        new Item("sin_sloth","Sloth","Capes",0xffffff),
        new Item("twilight","Moonveil","Capes",0xab9fff),new Item("tide","Abyssal Iris","Capes",0x60dbc0),
        new Item("solstice","Gilt Reliquary","Capes",0xffb650),new Item("rose","Briar Rose","Capes",0xfa87a9),
        new Item("midnight","Black Chapel","Capes",0x719dff),new Item("summit","Wolf Standard","Capes",0xa3d79c),
        new Item("luna","Ravenflight","Wings",0xafdfad),new Item("koi","Ash Phoenix","Wings",0xff935c),
        new Item("prism","Gloam Moth","Wings",0xb991ff),new Item("jay","Frost Rook","Wings",0x7db7ed),
        new Item("aurora","Dusk Ram","Headwear",0x74efce),new Item("ember","Cinder Horns","Headwear",0xffab63),
        new Item("corona","Briar Crown","Headwear",0xffda75),new Item("binary","Night Fox","Headwear",0xcab3ff),
        new Item("frost","Frost Steps","Trails",0x93d9ff),new Item("petal","Rose Ash","Trails",0xfb9bc7),
        new Item("comet","Cinderwake","Trails",0xfbc774),new Item("wisp","Grave Lights","Trails",0x9cf5b3));
    static final List<Item> items = loadItems();
    private static List<Item> loadItems(){
        var result=new ArrayList<>(original);
        try(var input=Closet.class.getResourceAsStream("/assets/vesper/collection.tsv");
            var reader=new java.io.BufferedReader(new java.io.InputStreamReader(Objects.requireNonNull(input),java.nio.charset.StandardCharsets.UTF_8))){
            for(String line:reader.lines().toList()){
                var p=line.split("\t");
                result.add(new Item(p[0],p[1],p[2],Integer.parseInt(p[3],16)));
            }
        }catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
        return List.copyOf(result);
    }
    static String legacy(String style){
        var result=new ArrayList<String>();
        for(var id:style.split(","))if(original.stream().anyMatch(i->i.id.equals(id)))result.add(id);
        return result.isEmpty()?"badge":String.join(",",result);
    }
    static final List<String> groups=List.of("Capes","Wings","Headwear","Trails","Halos","Companions");
    static final Map<String,Item> byId=new LinkedHashMap<>();
    static { for (Item item:items) byId.put(item.id,item); }
    static boolean valid(String s){
        if(s==null||s.length()>64)return false;
        if(s.equals("badge"))return true;
        var seen=new HashSet<String>();
        for(String id:s.split(",",-1)){Item item=byId.get(id);if(item==null||!seen.add(item.group))return false;}
        return true;
    }
    static String slot(String s,String group){
        if(s!=null)for(String id:s.split(",")){Item item=byId.get(id);if(item!=null&&item.group.equals(group))return id;}
        return "";
    }
    static String toggle(String s,Item item){
        var ids=new ArrayList<String>();
        for(String group:groups){
            String old=slot(s,group);
            String id=group.equals(item.group)?(old.equals(item.id)?"":item.id):old;
            if(!id.isEmpty())ids.add(id);
        }
        return ids.isEmpty()?"badge":String.join(",",ids);
    }
}
