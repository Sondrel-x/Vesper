package vesper.engine;

import com.google.gson.JsonObject;
import static org.joml.Math.fma;

/** 1.21.11 class_11944.method_74321. No state shared between quads except render-thread totals. */
public final class ParticleWrite {
    private ParticleWrite() {}
    private static long vertices, unsupported, invalidRotation;

    // Query once after transformation. Refuse even unrelated injections on this
    // class since applied mixins need not retain their original target selectors.
    private static final class Compatibility {
        static final boolean exclusive = exclusiveTarget();
        private static boolean exclusiveTarget() {
            try {
                var applied = org.spongepowered.asm.mixin.Mixins.getMixinsForClass("net.minecraft.class_11944");
                return applied.size() == 1 && applied.iterator().next().getClassName()
                        .equals("vesper.engine.mixin.particlewrite.BillboardMixin");
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    public static boolean exclusiveTarget() {
        return Compatibility.exclusive;
    }

    public interface Sink<T> {
        void vertex(T out, float x, float y, float z, float u, float v, int color, int light);
    }

    public static <T> boolean write(boolean vanilla, T out, Sink<T> sink,
            float x, float y, float z, float a, float b, float c, float d,
            float size, float u0, float u1, float v0, float v1, int color, int light) {
        if (!vanilla) {
            unsupported++;
            return false;
        }
        float aa=a*a, bb=b*b, cc=c*c, dd=d*d;
        float norm=aa+bb+cc+dd;
        if (!(norm >= 0.5f && norm <= 2f)) {
            invalidRotation++;
            return false;
        }
        // JOML 1.10.8 Quaternionf.transform uses inverse squared length even for camera rotations.
        // Keep its grouping and signed zero from the third column (local z is always +0).
        float k=1f/norm;
        float ab=a*b, ac=a*c, bc=b*c, ad=a*d, bd=b*d, cd=c*d;
        float xx=(aa-bb-cc+dd)*k, xy=2*(ab-cd)*k, xz=2*(ac+bd)*k*0f;
        float yx=2*(ab+cd)*k, yy=(bb-aa-cc+dd)*k, yz=2*(bc-ad)*k*0f;
        float zx=2*(ac-bd)*k, zy=2*(bc+ad)*k, zz=(cc-aa-bb+dd)*k*0f;
        for (int i=0; i<4; i++) {
            float s=i<2 ? 1f : -1f;
            float t=i==0 || i==3 ? -1f : 1f;
            sink.vertex(out, fma(xx,s,fma(xy,t,xz))*size+x,
                    fma(yx,s,fma(yy,t,yz))*size+y, fma(zx,s,fma(zy,t,zz))*size+z,
                    s>0 ? u1 : u0, t>0 ? v0 : v1, color, light);
        }
        vertices+=4;
        return true;
    }

    static void report(JsonObject entry) {
        entry.addProperty("verticesWritten",vertices);
        entry.addProperty("unsupportedWriterQuads",unsupported);
        entry.addProperty("invalidRotationQuads",invalidRotation);
    }
}
