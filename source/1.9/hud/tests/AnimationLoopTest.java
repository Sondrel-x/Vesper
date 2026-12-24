import java.io.*;
import vesper.cosmetics.*;

/** A looping clip keeps its speed across the seam; a clip that doesn't loop still ends at rest. No artwork needed. */
public class AnimationLoopTest {
    static VcmModel model()throws IOException{
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeInt(VcmModel.MAGIC);out.writeByte(0);
        out.writeShort(1);out.writeShort(1);out.writeShort(0);
        out.writeByte(1);
        out.writeUTF("wing");out.writeByte(-1);for(int k=0;k<6;k++)out.writeFloat(0);out.writeByte(0);
        out.writeByte(0);out.writeShort(0);
        return new VcmModel("loop",new ByteArrayInputStream(bytes.toByteArray()));
    }
    static float at(Animation a,VcmModel m,float t){
        float[] out=new float[3];a.sample(m,new Motion(0),t,1,0,out);return (float)Math.toDegrees(out[0]);
    }
    static Animation clip(String keys){
        return new Animation(new StringReader("{\"clips\":{\"idle\":{\"length\":4,\"bones\":{\"wing\":["+keys+"]}}}}"));
    }
    public static void main(String[] args)throws IOException{
        var m=model();
        // One sine period: fastest at the seam (t=0 and t=4 are the same key).
        var loop=clip("[0,0,0,0],[1,10,0,0],[2,0,0,0],[3,-10,0,0],[4,0,0,0]");
        float h=.01f,before=(at(loop,m,4-h)-at(loop,m,4-2*h))/h,after=(at(loop,m,h)-at(loop,m,0))/h;
        assert Math.abs(before-after)<.5f:before+" vs "+after;
        assert after>8:"the motion must not slow down at the seam: "+after;
        assert Math.abs(at(loop,m,1)-10)<1e-3&&Math.abs(at(loop,m,3)+10)<1e-3&&Math.abs(at(loop,m,0))<1e-3:"keys are still hit";
        // Different endpoints: not a loop, sampled as before (clamped neighbours).
        var open=clip("[0,0,0,0],[1,10,0,0],[2,0,0,0],[4,20,0,0]");
        assert Math.abs((at(open,m,h)-at(open,m,0))/h-5)<.5f:"open clips keep the clamped tangent";
        System.out.println("AnimationLoopTest passed");
    }
}
