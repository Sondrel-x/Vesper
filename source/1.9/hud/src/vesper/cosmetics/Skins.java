package vesper.cosmetics;

import java.util.*;
import net.minecraft.*;

/**
 * Textures for recolourable pieces, built once per (piece, colours) from the model's indexed pixels
 * and shared by everyone wearing the same colours. Unused textures are released after a minute.
 * Render thread only.
 */
final class Skins {
    record Layers(class_1921 base,class_1921 glow){}
    private static final class Entry{
        final class_2960 baseId,glowId;final Layers layers;long used;
        Entry(class_2960 b,class_2960 g,Layers l){baseId=b;glowId=g;layers=l;}
    }
    private static final Map<String,Entry> entries=new HashMap<>();
    private static final Map<String,Layers> direct=new HashMap<>();
    private static long lastSweep;
    private Skins(){}

    static Layers of(Look.Piece piece,VcmModel model,Cosmetics.Inst inst,long now){
        var item=piece.item();
        if(item.kind().equals("cape")){
            return direct.computeIfAbsent(item.texture(),path->{
                var id=class_2960.method_60655("vesper",path);
                return new Layers(class_12249.method_75994(id),null);
            });
        }
        // Instances reset on outfit changes, so the key is built once per outfit. Keep looking up entries so eviction is safe.
        String k=inst.textureKey;
        if(k==null){
            var key=new StringBuilder(item.id());
            for(int color:piece.colors())key.append('.').append(Integer.toHexString(color));
            inst.textureKey=k=key.toString();
        }
        var e=entries.get(k);
        if(e==null){
            int[] colors=piece.colors();
            String path="cosmetic/"+item.id()+"/"+Integer.toHexString(k.hashCode());
            var baseId=class_2960.method_60655("vesper",path);
            upload(baseId,model,model.texels(colors,false));
            class_2960 glowId=null;
            if((model.flags&VcmModel.EMISSIVE)!=0){
                glowId=class_2960.method_60655("vesper",path+"_glow");
                upload(glowId,model,model.texels(colors,true));
            }
            boolean translucent=(model.flags&VcmModel.TRANSLUCENT)!=0;
            var base=translucent?class_12249.method_76000(baseId):class_12249.method_75994(baseId);
            e=new Entry(baseId,glowId,new Layers(base,glowId==null?null:class_12249.method_76002(glowId)));
            entries.put(k,e);
        }
        e.used=now;
        if(now-lastSweep>10_000_000_000L)sweep(now);
        return e.layers;
    }

    private static void upload(class_2960 id,VcmModel model,int[] argb){
        var image=new class_1011(model.texW,model.texH,false);
        for(int y=0;y<model.texH;y++)for(int x=0;x<model.texW;x++)image.method_61941(x,y,argb[y*model.texW+x]);
        var texture=new class_1043(()->"Vesper cosmetic "+id,image);
        texture.method_4524();
        class_310.method_1551().method_1531().method_4616(id,texture);
    }

    private static void sweep(long now){
        lastSweep=now;
        var tm=class_310.method_1551().method_1531();
        for(var it=entries.values().iterator();it.hasNext();){
            var e=it.next();
            if(now-e.used<60_000_000_000L)continue;
            tm.method_4615(e.baseId);
            if(e.glowId!=null)tm.method_4615(e.glowId);
            it.remove();
        }
    }

    static int count(){return entries.size();}
}
