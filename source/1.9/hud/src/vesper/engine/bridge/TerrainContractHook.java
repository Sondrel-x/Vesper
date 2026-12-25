package vesper.engine.bridge;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.class_10896;
import net.minecraft.class_11282;
import net.minecraft.class_11515;
import net.minecraft.class_11517;
import net.minecraft.class_11532;
import net.minecraft.class_4076;
import net.minecraft.class_9799;
import net.minecraft.class_9801;
import vesper.engine.bridge.TerrainContract.Layer;

/**
 * Minecraft glue for the terraincontract producer (only loaded from its mixins). Reads vanilla's objects and hands
 * plain data to TerrainBridge; never changes a vanilla object, list or buffer. Any exception stops the module.
 */
public final class TerrainContractHook {
    private TerrainContractHook() {}

    /** Index = TerrainContract.Layer ordinal. */
    private static final class_11515[] LAYERS={class_11515.field_60923, class_11515.field_60925, class_11515.field_60926};
    private static final Layer[] CONTRACT=Layer.values();

    private static Layer layer(class_11515 layer) {
        for (int i=0; i<LAYERS.length; i++) if (layer==LAYERS[i]) return CONTRACT[i];
        return null; // tripwire and anything else stays outside the contract
    }

    private static boolean renderThread() {
        try {
            if (RenderSystem.isOnRenderThread()) return true;
            TerrainBridge.offThread();
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("render thread check failed: "+e);
        }
        return false;
    }

    private static VertexFormat lastFormat;
    private static TerrainContract.Format lastContract;

    /** The contract layout of a vertex format: float3 POSITION required; null otherwise. */
    private static TerrainContract.Format format(VertexFormat f) {
        if (f==null) return null;
        if (f==lastFormat) return lastContract;
        TerrainContract.Format c=null;
        VertexFormatElement pos=VertexFormatElement.POSITION;
        if (f.contains(pos)&&pos.type()==VertexFormatElement.Type.FLOAT&&pos.count()==3) {
            int size=f.getVertexSize(), off=f.getOffset(pos);
            if (size>0&&off>=0&&off+12<=size) c=new TerrainContract.Format(size,off);
        }
        lastFormat=f;
        lastContract=c;
        return c;
    }

    private static int indexSize(VertexFormat.class_5595 type) {
        return type==VertexFormat.class_5595.field_27372?2:type==VertexFormat.class_5595.field_27373?4:-1;
    }

    /** HEAD of ChunkRenderData.upload(layer, builtBuffer, sectionPos). */
    public static void beforeUpload(class_11515 layer, class_9801 built, long sectionPos) {
        Layer l=layer(layer);
        if (l==null||!TerrainBridge.active()||!renderThread()) return;
        try {
            int sx=class_4076.method_18686(sectionPos), sy=class_4076.method_18689(sectionPos), sz=class_4076.method_18690(sectionPos);
            var params=built.method_60822();
            int vertices=params.comp_750(), count=params.comp_751();
            TerrainContract.Format format=format(params.comp_749());
            TerrainContract.SectionMesh mesh=null;
            ByteBuffer sorted=null;
            if (format!=null&&params.comp_752()==VertexFormat.class_5596.field_27382&&TerrainBridge.meshShapeOk(vertices,count)) {
                if (l==Layer.TRANSLUCENT) {
                    ByteBuffer src=built.method_60821();
                    int declared=indexSize(params.comp_753());
                    sorted=src==null?null:TerrainBridge.widen(src,count,TerrainBridge.indexSize(src.remaining(),count,declared));
                }
                if (l!=Layer.TRANSLUCENT||sorted!=null) {
                    mesh=new TerrainContract.SectionMesh(sx,sy,sz,l,format,vertices,count,
                            l==Layer.TRANSLUCENT?TerrainContract.Indices.SORTED:TerrainContract.Indices.SHARED_QUADS,
                            TerrainBridge.nextVersion());
                }
            }
            TerrainBridge.beginUpload(l,TerrainContract.sectionKey(sx,sy,sz),mesh,mesh==null?null:built.method_60818(),sorted);
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("upload capture failed: "+e);
        }
    }

    /** RETURN of ChunkRenderData.upload: vanilla's vertex buffer for the layer is the mesh's token. */
    public static void afterUpload(Object renderData, class_11515 layer) {
        Layer l=layer(layer);
        if (l==null||!TerrainBridge.active()||!renderThread()) return;
        try {
            class_10896 buffers=((class_11517)renderData).method_72034(layer);
            GpuBuffer vb=buffers==null?null:buffers.method_68540();
            TerrainBridge.endUpload(l,vb);
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("upload key failed: "+e);
        }
    }

    /** HEAD of ChunkRenderData.uploadIndexBuffer(layer, buffer, sectionPos): a translucent re-sort. */
    public static void beforeIndexUpload(Object renderData, class_11515 layer, class_9799.class_9800 buffer, long sectionPos) {
        // Wanted by the replay or by a mesh sink (vkterrain draws translucent sections with their latest sort).
        if (layer!=LAYERS[Layer.TRANSLUCENT.ordinal()]||!TerrainBridge.resortsWanted()||!renderThread()) return;
        try {
            class_10896 buffers=((class_11517)renderData).method_72034(layer);
            if (buffers==null) return;
            ByteBuffer src=buffer==null?null:buffer.method_60817();
            long key=TerrainContract.sectionKey(class_4076.method_18686(sectionPos),class_4076.method_18689(sectionPos),
                    class_4076.method_18690(sectionPos));
            TerrainBridge.resorted(buffers.method_68540(),key,src,indexSize(buffers.method_68547()));
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("resort capture failed: "+e);
        }
    }

    /** HEAD of WorldRenderer.renderBlockLayers: this call's lists may be captured once. */
    public static void beginFrame() {
        fades=null; // values of an earlier frame are never published with this one
        TerrainBridge.armFrame(); // also when stopped: the RETURN call then releases what the replay held
    }

    private static final TerrainContract.FadeCollector FADING=new TerrainContract.FadeCollector();
    /** This frame's fade values; null = the game's values were not seen. */
    private static TerrainContract.Fades fades;

    /** Inside renderBlockLayers: the uniform values the game is about to write, one per visible section. Read only. */
    public static void sections(class_11282.class_12294[] values) {
        if (values==null||TerrainBridge.sink()==null||!TerrainBridge.active()||!renderThread()) return;
        try {
            for (class_11282.class_12294 v:values)
                FADING.add(v.comp_5183(),v.comp_5184(),v.comp_5185(),v.comp_5186());
            fades=FADING.take();
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("chunk fade capture failed: "+e);
        }
    }

    /**
     * RETURN of WorldRenderer.renderBlockLayers: vanilla's per-layer draw lists, before the M16 planner edits them.
     * Called from the contract's RETURN hook and from the first line of VesperTerrain.plan; mixin order decides which
     * comes first, and only that one captures (the other finds the frame already taken).
     */
    public static void frame(class_11532 state) {
        if (state==null||!TerrainBridge.enabled()||!TerrainBridge.takeFrame()) return;
        if (!TerrainBridge.active()) {
            // Stopped (possibly off the render thread): free the replay here, the one render-thread entry still called.
            try { if (RenderSystem.isOnRenderThread()) TerrainBridge.releaseIfStopped(); } catch (RuntimeException|LinkageError e) { /* stopped already */ }
            return;
        }
        if (!renderThread()) return;
        try {
            Map<?,?> map=state.comp_4402();
            for (int i=0; i<LAYERS.length; i++) {
                List<Object> tokens=TOKENS.get(i);
                tokens.clear();
                if (!(map.get(LAYERS[i]) instanceof List<?> list)) { DRAWS.remove(CONTRACT[i]); continue; }
                for (int k=0, n=list.size(); k<n; k++) tokens.add(token(list.get(k)));
                DRAWS.put(CONTRACT[i],tokens);
            }
            TerrainBridge.frame(DRAWS,CLOSED,fades);
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("frame capture failed: "+e);
        } finally {
            fades=null;
            for (List<Object> tokens:TOKENS) tokens.clear(); // no vanilla buffer stays referenced
        }
    }

    // Reused every frame (render thread only); TerrainBridge.frame copies what it keeps.
    private static final EnumMap<Layer,List<Object>> DRAWS=new EnumMap<>(Layer.class);
    private static final List<List<Object>> TOKENS=List.of(new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
    private static final java.util.function.Predicate<Object> CLOSED=token->token instanceof GpuBuffer b&&b.isClosed();

    private static Object token(Object drawObject) {
        return drawObject instanceof RenderPass.class_10884<?> obj?obj.comp_3805():null;
    }

    /**
     * Before SectionRenderState's drawMultipleIndexed (any layer, the whole list or a segment the M16 path hands to
     * vanilla): if it walks this frame's translucent list, records the direction it walks it in. Read only.
     */
    public static void draw(Collection<?> objects) {
        if (objects==null||objects.size()<2||!TerrainBridge.watchingTranslucent()) return;
        try {
            if (!TerrainBridge.watchesTranslucent(token(objects.iterator().next()))||!renderThread()) return;
            List<Object> tokens=new ArrayList<>(objects.size());
            for (Object o:objects) tokens.add(token(o));
            TerrainBridge.translucentDrawn(tokens);
        } catch (RuntimeException|LinkageError e) {
            TerrainBridge.fail("translucent order capture failed: "+e);
        }
    }
}
