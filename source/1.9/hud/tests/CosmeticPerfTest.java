import java.io.*;
import vesper.cosmetics.VcmModel;

public class CosmeticPerfTest {
    static VcmModel model(String... names)throws IOException{
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        out.writeInt(VcmModel.MAGIC);out.writeByte(0);out.writeByte(0);
        out.writeByte(names.length);
        for(String name:names){
            out.writeByte(name.length());out.writeBytes(name);out.writeByte(-1);
            for(int k=0;k<6;k++)out.writeFloat(0);
        }
        out.writeByte(0);out.writeByte(0);
        return new VcmModel("same-id",new ByteArrayInputStream(bytes.toByteArray()));
    }
    public static void main(String[] args)throws IOException{
        var first=model("root","wing","wing");
        assert first.bone("wing")==1;
        assert first.bone("missing")==-1;
        var reload=model("wing");
        assert reload.bone("wing")==0;
        assert reload.bone("root")==-1;
        assert first.bone("wing")==1;
    }
}
