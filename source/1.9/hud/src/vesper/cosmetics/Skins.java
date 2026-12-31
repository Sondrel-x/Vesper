package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/**
 * Shade tiles for recolourable pieces, built once per (model, colours, finish, glow) and shared by
 * everyone wearing the same. Unused textures are released after a minute, or after a few seconds
 * while someone drags a colour slider through many of them.
 * Render thread only.
 */
final class Skins {
    /** base holds solid and lit faces, clear the see-through ones, glow is the extra emissive layer. */
    record Layers(class_1921 base,class_1921 clear,class_1921 glow){}
    private static final class Entry{
        final class_2960 id;final Layers layers;long used;
        Entry(class_2960 i,Layers l){id=i;layers=l;}
    }
    private static final Map<String,Entry> entries=new HashMap<>();
    private static final Map<String,Layers> direct=new HashMap<>();
    private static final int CROWDED=96;
    private static long lastSweep;
    private Skins(){}

    static Layers of(Look.Piece piece,VcmModel model,Cosmetics.Inst inst,long now){
        var item=piece.item();
        if(item.kind().equals("cape")){
            return direct.computeIfAbsent(item.texture(),path->{
                var id=class_2960.method_60655("vesper",path);
                return new Layers(class_12249.method_75994(id),null,null);
            });
        }
        // Instances reset on outfit changes, so the key is built once per outfit. Keep looking up entries so eviction is safe.
        String k=inst.textureKey;
        if(k==null){
            var key=new StringBuilder(model.name);
            for(int color:piece.colors())key.append('.').append(Integer.toHexString(color));
            key.append('.').append(piece.fit().finish()).append('.').append(piece.fit().glow());
            inst.textureKey=k=key.toString();
        }
        var e=entries.get(k);
        if(e==null){
            // The key is already a valid path: ids, dots and hex digits.
            var id=class_2960.method_60655("vesper","cosmetic/"+k);
            upload(id,model.channel.length*ShadeMap.TILE,ShadeMap.TILE,
                ShadeMap.atlas(model,piece.colors(),piece.fit().finish(),piece.fit().glow()));
            e=new Entry(id,new Layers(class_12249.method_75994(id),
                model.has(VcmModel.CLEAR)?class_12249.method_76000(id):null,
                model.has(VcmModel.LIT)&&piece.fit().glow()>1?class_12249.method_76002(id):null));
            entries.put(k,e);
        }
        e.used=now;
        if(now-lastSweep>(entries.size()>CROWDED?1_000_000_000L:10_000_000_000L))sweep(now);
        return e.layers;
    }

    private static void upload(class_2960 id,int w,int h,int[] argb){
        var image=new class_1011(w,h,false);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)image.method_61941(x,y,argb[y*w+x]);
        var texture=new class_1043(()->"Vesper cosmetic "+id,image);
        texture.method_4524();
        class_310.method_1551().method_1531().method_4616(id,texture);
    }

    private static void sweep(long now){
        lastSweep=now;
        long keep=entries.size()>CROWDED?3_000_000_000L:60_000_000_000L;
        var tm=class_310.method_1551().method_1531();
        for(var it=entries.values().iterator();it.hasNext();){
            var e=it.next();
            if(now-e.used<keep)continue;
            tm.method_4615(e.id);
            it.remove();
        }
    }

    static int count(){return entries.size();}
}
