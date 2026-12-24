package vesper.engine.bridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sodium 0.8.12's compact terrain vertex (20 bytes) to the plain float layout Vesper's Vulkan path draws (28 bytes:
 * float3 position, RGBA8 colour, float2 uv, short2 lightmap). Pure Java, no Sodium type.
 *
 * The input layout was established from the outside: tools/interop-scan/SodiumMeshConformance feeds known vertices to
 * the encoder of the real Sodium jar and compares what this class reads back. Nothing here is Sodium code.
 *   0  uint32  position, high 10 bits per axis (x bits 0-9, y 10-19, z 20-29)
 *   4  uint32  position, low 10 bits per axis; value = q * 32 / 2^20 - 8, section-local blocks
 *   8  RGBA8   colour (ambient occlusion already applied)
 *   12 2 x u16 texture coordinate: 15 bits of 1/32768, the top bit is a rounding hint and is ignored
 *   16 u8 block light + 8, u8 sky light + 8, u8 material, u8 section index in its region
 */
public final class SodiumMesh{
    private SodiumMesh(){}
    public static final int SODIUM_STRIDE=20, STRIDE=28, POSITION=0, COLOR=12, UV0=16, UV2=24;
    static final float POSITION_SCALE=32f/(1<<20), POSITION_ORIGIN=8f, TEXTURE_SCALE=1f/32768f;
    /** Sodium stores the light coordinate half a lightmap texel (8 of 256) up; vanilla's vertex does not. */
    static final int LIGHT_BIAS=8;

    /** Vertex count of a Sodium vertex buffer, or -1 when the byte count is not whole quads. */
    public static int vertices(int bytes){
        return bytes>0&&bytes%(SODIUM_STRIDE*4)==0?bytes/SODIUM_STRIDE:-1;
    }

    /** Decodes `vertices` vertices from src (at its position) into dst from byte 0. Native order; positions unchanged. */
    public static void decode(ByteBuffer src,int vertices,ByteBuffer dst){
        ByteBuffer s=src.duplicate().order(ByteOrder.nativeOrder()), d=dst.duplicate().order(ByteOrder.nativeOrder());
        int from=s.position();
        if(vertices<0||(long)vertices*SODIUM_STRIDE>s.remaining()||(long)vertices*STRIDE>d.capacity())
            throw new IllegalArgumentException(vertices+" vertices from "+s.remaining()+" to "+d.capacity()+" bytes");
        for(int v=0,a=from,b=0;v<vertices;v++,a+=SODIUM_STRIDE,b+=STRIDE){
            int hi=s.getInt(a), lo=s.getInt(a+4);
            d.putFloat(b,axis(hi,lo,0));
            d.putFloat(b+4,axis(hi,lo,10));
            d.putFloat(b+8,axis(hi,lo,20));
            d.putInt(b+COLOR,s.getInt(a+8));
            d.putFloat(b+UV0,(s.getShort(a+12)&0x7FFF)*TEXTURE_SCALE);
            d.putFloat(b+UV0+4,(s.getShort(a+14)&0x7FFF)*TEXTURE_SCALE);
            d.putShort(b+UV2,light(s.get(a+16)));
            d.putShort(b+UV2+2,light(s.get(a+17)));
        }
    }
    private static short light(byte b){return (short)Math.max(0,(b&0xFF)-LIGHT_BIAS);}
    private static float axis(int hi,int lo,int shift){
        int q=(hi>>>shift&0x3FF)<<10|(lo>>>shift&0x3FF);
        return q*POSITION_SCALE-POSITION_ORIGIN;
    }

    /**
     * The shared quad pattern (0,1,2,2,3,0 per quad) as native ints, for a translucent mesh Sodium draws with its
     * shared index buffer because its quads need no sorting.
     */
    public static ByteBuffer quadIndices(int quads){
        ByteBuffer b=ByteBuffer.allocateDirect(Math.multiplyExact(quads,24)).order(ByteOrder.nativeOrder());
        for(int q=0;q<quads;q++){
            int v=q*4;
            b.putInt(v).putInt(v+1).putInt(v+2).putInt(v+2).putInt(v+3).putInt(v);
        }
        b.flip();
        return b;
    }

    /** Section key of a section index inside a Sodium region (8x4x8; index bits xxxzzzyy) at region section origin. */
    public static long key(int regionX,int regionY,int regionZ,int index){
        return TerrainContract.sectionKey(regionX+(index>>>5&7),regionY+(index&3),regionZ+(index>>>2&7));
    }
}
