package vesper.cosmetics;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The cosmetic catalog (assets/vesper/cosmetics/catalog.json, baked from art/cosmetics/catalog.json). */
public final class Catalog {
    public static final String[] CHANNELS={"primary","secondary","accent","glow"};

    /** extra: the animal skin of this style, empty for everything else. */
    public record Variant(String name,int[] colors,String extra){}
    public record Item(String id,String name,String slot,String kind,String model,String texture,String anim,
                       String collection,int[] colors,boolean[] channels,List<Variant> variants,List<String> legacy,
                       String wire,List<String> conflicts,int minScale,int maxScale,int offset,List<String> poses,
                       List<String> tags,String owner,String extra,String blurb,int height,
                       int shift,int tilt,List<String> parts){
        public boolean recolourable(){for(boolean b:channels)if(b)return true;return false;}
        public boolean matches(String query){
            if(query.isEmpty())return true;
            String q=query.toLowerCase(Locale.ROOT);
            if(name.toLowerCase(Locale.ROOT).contains(q)||slot.contains(q)||collection.contains(q))return true;
            for(String t:tags)if(t.contains(q))return true;
            return false;
        }
    }
    public record Collection(String id,String name,String blurb,int color){}
    public record Slot(String id,String name,String attach){}

    public final List<Item> items;
    public final Map<String,Item> byId;
    public final Map<String,Item> byLegacy;
    public final List<Collection> collections;
    public final List<Slot> slots;

    private static Catalog instance;
    public static synchronized Catalog get(){
        if(instance==null){
            try(var in=Catalog.class.getResourceAsStream("/assets/vesper/cosmetics/catalog.json")){
                instance=new Catalog(new InputStreamReader(Objects.requireNonNull(in,"catalog.json"),StandardCharsets.UTF_8));
            }catch(IOException e){throw new UncheckedIOException(e);}
        }
        return instance;
    }

    public Catalog(Reader reader){
        var root=JsonParser.parseReader(reader).getAsJsonObject();
        var slotList=new ArrayList<Slot>();
        for(var e:root.getAsJsonArray("slots")){var o=e.getAsJsonObject();slotList.add(new Slot(str(o,"id"),str(o,"name"),str(o,"attach")));}
        slots=List.copyOf(slotList);
        var cols=new ArrayList<Collection>();
        for(var e:root.getAsJsonArray("collections")){var o=e.getAsJsonObject();
            cols.add(new Collection(str(o,"id"),str(o,"name"),str(o,"blurb"),rgb(str(o,"color"))));}
        collections=List.copyOf(cols);
        var list=new ArrayList<Item>();var ids=new LinkedHashMap<String,Item>();var legacy=new HashMap<String,Item>();
        for(var e:root.getAsJsonArray("items")){
            var o=e.getAsJsonObject();
            int[] colors=new int[4];boolean[] used=new boolean[4];
            var c=o.has("colors")?o.getAsJsonObject("colors"):new JsonObject();
            var ch=o.has("channels")?o.getAsJsonArray("channels"):new JsonArray();
            for(int i=0;i<4;i++){
                colors[i]=c.has(CHANNELS[i])?rgb(c.get(CHANNELS[i]).getAsString()):0x808080;
                for(var x:ch)if(x.getAsString().equals(CHANNELS[i]))used[i]=true;
            }
            var variants=new ArrayList<Variant>();
            if(o.has("variants"))for(var v:o.getAsJsonArray("variants")){
                var vo=v.getAsJsonObject();int[] vc=colors.clone();var map=vo.getAsJsonObject("colors");
                for(int i=0;i<4;i++)if(map.has(CHANNELS[i]))vc[i]=rgb(map.get(CHANNELS[i]).getAsString());
                variants.add(new Variant(str(vo,"name"),vc,str(vo,"extra")));
            }
            var item=new Item(str(o,"id"),str(o,"name"),str(o,"slot"),o.has("kind")?str(o,"kind"):"mesh",
                str(o,"model"),str(o,"texture"),str(o,"anim"),str(o,"collection"),colors,used,List.copyOf(variants),
                strings(o,"legacy"),str(o,"wire"),strings(o,"conflicts"),
                o.has("scale")?o.getAsJsonArray("scale").get(0).getAsInt():100,
                o.has("scale")?o.getAsJsonArray("scale").get(1).getAsInt():100,
                o.has("offset")?o.get("offset").getAsInt():0,strings(o,"poses"),strings(o,"tags"),str(o,"owner"),str(o,"extra"),str(o,"blurb"),o.has("height")?o.get("height").getAsInt():0,
                o.has("shift")?Math.clamp(o.get("shift").getAsInt(),0,4):0,o.has("tilt")?Math.clamp(o.get("tilt").getAsInt(),0,30):0,strings(o,"parts"));
            list.add(item);ids.put(item.id,item);
            for(String l:item.legacy)legacy.putIfAbsent(l,item);
        }
        items=List.copyOf(list);byId=Collections.unmodifiableMap(ids);byLegacy=Map.copyOf(legacy);
    }

    public Slot slot(String id){for(var s:slots)if(s.id.equals(id))return s;return null;}
    public Collection collection(String id){for(var c:collections)if(c.id.equals(id))return c;return null;}

    private static String str(JsonObject o,String key){return o.has(key)&&!o.get(key).isJsonNull()?o.get(key).getAsString():"";}
    private static List<String> strings(JsonObject o,String key){
        if(!o.has(key))return List.of();
        var out=new ArrayList<String>();for(var e:o.getAsJsonArray(key))out.add(e.getAsString());return List.copyOf(out);
    }
    static int rgb(String hex){
        if(hex==null||hex.isEmpty())return 0x808080;
        return Integer.parseInt(hex.startsWith("#")?hex.substring(1):hex,16)&0xffffff;
    }
}
