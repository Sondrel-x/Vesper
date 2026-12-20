package vesper.engine;

import java.util.ArrayList;
import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.google.gson.JsonObject;

public final class ParticleWriteCheck {
    private record Vertex(float x,float y,float z,float u,float v,int color,int light) {}

    public static void main(String[] args) {
        Random random=new Random(11944);
        var vertices=new ArrayList<Vertex>();
        ParticleWrite.Sink<ArrayList<Vertex>> sink=(out,x,y,z,u,v,color,light) ->
                out.add(new Vertex(x,y,z,u,v,color,light));
        int[] sx={1,1,-1,-1}, sy={-1,1,1,-1};
        for(int i=0;i<10000;i++) {
            Quaternionf q=switch(i%10) {
                case 0 -> new Quaternionf();
                case 1 -> new Quaternionf(0,0,1,-0f);
                case 2 -> new Quaternionf(.5f,.5f,.5f,.5f);
                case 3 -> new Quaternionf(.1f,-.3f,.4f,.9f);
                default -> new Quaternionf().rotationYXZ(random.nextFloat()*7,random.nextFloat()*4,random.nextFloat()*7);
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
            for(int j=0;j<4;j++) {
                var p=new Vector3f(sx[j],sy[j],0).rotate(q).mul(size).add(x,y,z);
                var expected=new Vertex(p.x,p.y,p.z,j<2?.7f:.1f,j==0||j==3?.9f:.2f,color,light);
                if(!expected.equals(vertices.get(j))) throw new AssertionError(i+" "+expected+" vs "+vertices.get(j));
            }
        }
        vertices.clear();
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
