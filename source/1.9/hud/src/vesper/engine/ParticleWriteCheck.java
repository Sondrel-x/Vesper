package vesper.engine;

import java.util.ArrayList;
import java.util.Random;
import org.joml.Quaternionf;
import java.lang.reflect.Proxy;
import net.minecraft.class_11944;
import net.minecraft.class_4588;
import com.google.gson.JsonObject;

public final class ParticleWriteCheck {
    private record Vertex(float x,float y,float z,float u,float v,int color,int light) {}

    public static void main(String[] args) {
        Random random=new Random(11944);
        var vertices=new ArrayList<Vertex>();
        ParticleWrite.Sink<ArrayList<Vertex>> sink=(out,x,y,z,u,v,color,light) ->
                out.add(new Vertex(x,y,z,u,v,color,light));
        // Execute the untransformed game method, recording its chained consumer calls.
        class Vanilla extends class_11944 {
            final ArrayList<Vertex> recorded = new ArrayList<>();
            float px,py,pz,u,v;
            int rgba;
            final class_4588 consumer = (class_4588) Proxy.newProxyInstance(
                    class_4588.class.getClassLoader(), new Class<?>[]{class_4588.class}, (proxy,m,a) -> {
                switch (m.getName()) {
                    case "method_22912" -> { px=(float)a[0]; py=(float)a[1]; pz=(float)a[2]; }
                    case "method_22913" -> { u=(float)a[0]; v=(float)a[1]; }
                    case "method_39415" -> rgba=(int)a[0];
                    case "method_60803" -> recorded.add(new Vertex(px,py,pz,u,v,rgba,(int)a[0]));
                    default -> throw new AssertionError(m);
                }
                return proxy;
            });

            void draw(float x,float y,float z,Quaternionf q,float size,int color,int light) {
                recorded.clear();
                method_74321(consumer,x,y,z,q.x,q.y,q.z,q.w,size,.1f,.7f,.2f,.9f,color,light);
            }
        }
        // EngineCheck runs without mapped.jar. Replay a fingerprint captured from
        // vanilla there, and compare every vertex directly when the game is present.
        Vanilla vanilla=ParticleWriteCheck.class.getResource("/net/minecraft/class_11944.class")==null
                ? null : new Vanilla();
        long fingerprint=1;
        for(int i=0;i<10000;i++) {
            Quaternionf q=switch(i%10) {
                case 0 -> new Quaternionf();
                case 1 -> new Quaternionf(0,0,1,-0f);
                case 2 -> new Quaternionf(.5f,.5f,.5f,.5f);
                case 3 -> new Quaternionf(.1f,-.3f,.4f,.9f);
                default -> new Quaternionf(random.nextFloat()-.5f,random.nextFloat()-.5f,
                        random.nextFloat()-.5f,.75f+random.nextFloat()*.25f);
            };
            float x=i%3==0 ? -0f : random.nextFloat()*100-50;
            float y=i%3==0 ? -0f : i*.001f, z=-0f;
            float size=switch(i%7) {
                case 0 -> -0f;
                case 1 -> Float.MIN_VALUE;
                default -> random.nextFloat()*4-1;
            };
            int color=random.nextInt(), light=random.nextInt();
            vertices.clear();
            if(!ParticleWrite.write(true,vertices,sink,x,y,z,q.x,q.y,q.z,q.w,size,
                    .1f,.7f,.2f,.9f,color,light) || vertices.size()!=4) throw new AssertionError(i);
            if(vanilla!=null) {
                vanilla.draw(x,y,z,q,size,color,light);
                if(!vanilla.recorded.equals(vertices))
                    throw new AssertionError(i+" "+vanilla.recorded+" vs "+vertices);
            }
            for(Vertex v:vertices) {
                fingerprint=31*fingerprint+Float.floatToIntBits(v.x);
                fingerprint=31*fingerprint+Float.floatToIntBits(v.y);
                fingerprint=31*fingerprint+Float.floatToIntBits(v.z);
                fingerprint=31*fingerprint+Float.floatToIntBits(v.u);
                fingerprint=31*fingerprint+Float.floatToIntBits(v.v);
                fingerprint=31*fingerprint+v.color;
                fingerprint=31*fingerprint+v.light;
            }
        }
        vertices.clear();
        if(fingerprint!=486049008704530975L) throw new AssertionError(fingerprint);
        for(float w:new float[]{0,Float.NaN,Float.POSITIVE_INFINITY,1})
            if(ParticleWrite.write(w!=1,vertices,sink,0,0,0,0,0,0,w,1,0,1,0,1,0,0))
                throw new AssertionError("expected bypass");
        JsonObject totals=new JsonObject();
        ParticleWrite.report(totals);
        if(!vertices.isEmpty() || totals.get("verticesWritten").getAsLong()!=40000 ||
                totals.get("unsupportedWriterQuads").getAsLong()!=1 ||
                totals.get("invalidRotationQuads").getAsLong()!=3) throw new AssertionError(totals);
        System.out.println(totals);
    }
}
