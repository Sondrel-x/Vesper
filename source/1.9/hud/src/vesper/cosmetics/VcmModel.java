package vesper.cosmetics;

import java.io.*;

/**
 * A baked Vesper Cosmetic Model (VCM1, written by art/cosmetics/vcm.py). Geometry is immutable and
 * shared by every player wearing the piece; only bone rotations change per frame.
 */
public final class VcmModel {
    public static final int MAGIC=0x56434D31;
    public static final int TRANSLUCENT=1, EMISSIVE=2;
    public static final String[] ATTACH={"head","body","rightArm","leftArm","rightLeg","leftLeg"};

    public final String name;
    public final int flags, texW, texH, attach;
    /** Palette entries: kind 0 fixed ARGB in fixed[], kind 1 channel ramp (channel, shade, alpha). */
    public final byte[] kind, channel, shade, alpha;
    public final int[] fixed;
    public final byte[] pixels;
    public final String[] boneNames;
    // Owned by this immutable model. Reloading a model builds a fresh index (at most 255 bones).
    private final java.util.Map<String,Integer> boneIndex=new java.util.HashMap<>();
    public final int[] parent;
    /** Bone pivot relative to its parent pivot (blocks) and rest rotation (radians), xyz each. */
    public final float[] pivot, rest;
    public final boolean[] detail;
    /** Per quad: bone index; normal (3); four vertices of x y z u v (20). */
    public final byte[] quadBone;
    public final float[] quadNormal, quadVerts;
    public final int quads;
    public final boolean hasDetail;

    public VcmModel(String name,InputStream raw)throws IOException{
        this.name=name;
        var in=new DataInputStream(new BufferedInputStream(raw));
        if(in.readInt()!=MAGIC)throw new IOException(name+": not a VCM1 model");
        flags=in.readUnsignedByte();
        texW=in.readUnsignedShort();texH=in.readUnsignedShort();
        if(texW<1||texH<1||texW>512||texH>512)throw new IOException(name+": texture size");
        int colors=in.readUnsignedByte();
        kind=new byte[colors+1];channel=new byte[colors+1];shade=new byte[colors+1];alpha=new byte[colors+1];fixed=new int[colors+1];
        for(int i=1;i<=colors;i++){
            kind[i]=in.readByte();
            if(kind[i]==0)fixed[i]=in.readInt();
            else{channel[i]=in.readByte();shade[i]=in.readByte();alpha[i]=in.readByte();
                if(channel[i]<0||channel[i]>3||shade[i]<0||shade[i]>4)throw new IOException(name+": palette");}
        }
        pixels=new byte[texW*texH];in.readFully(pixels);
        for(byte p:pixels)if((p&255)>colors)throw new IOException(name+": pixel index");
        int bones=in.readUnsignedByte();
        boneNames=new String[bones];parent=new int[bones];pivot=new float[bones*3];rest=new float[bones*3];detail=new boolean[bones];
        boolean anyDetail=false;
        for(int b=0;b<bones;b++){
            byte[] n=new byte[in.readUnsignedShort()];in.readFully(n);boneNames[b]=new String(n,java.nio.charset.StandardCharsets.UTF_8);
            boneIndex.putIfAbsent(boneNames[b],b);
            parent[b]=in.readByte();
            if(parent[b]>=b)throw new IOException(name+": bone order");
            for(int k=0;k<3;k++)pivot[b*3+k]=in.readFloat();
            for(int k=0;k<3;k++)rest[b*3+k]=in.readFloat();
            detail[b]=in.readUnsignedByte()!=0;anyDetail|=detail[b];
        }
        hasDetail=anyDetail;
        attach=in.readUnsignedByte();
        if(attach>=ATTACH.length)throw new IOException(name+": attach");
        quads=in.readUnsignedShort();
        quadBone=new byte[quads];quadNormal=new float[quads*3];quadVerts=new float[quads*20];
        for(int q=0;q<quads;q++){
            quadBone[q]=in.readByte();
            if(quadBone[q]<0||quadBone[q]>=bones)throw new IOException(name+": quad bone");
            for(int k=0;k<3;k++)quadNormal[q*3+k]=in.readFloat();
            for(int k=0;k<20;k++)quadVerts[q*20+k]=in.readFloat();
        }
    }

    public int bone(String name){
        return boneIndex.getOrDefault(name,-1);
    }

    /** ARGB texels for a colour choice (four channel base colours, RGB). */
    public int[] texels(int[] colors,boolean emissiveOnly){
        int[][] ramps=new int[4][];
        for(int c=0;c<4;c++)ramps[c]=Palette.ramp(colors[c]);
        int[] out=new int[pixels.length];
        for(int i=0;i<pixels.length;i++){
            int p=pixels[i]&255;
            if(p==0)continue;
            if(kind[p]==0){if(!emissiveOnly)out[i]=fixed[p];continue;}
            boolean glow=channel[p]==3;
            if(emissiveOnly&&!glow)continue;
            out[i]=(alpha[p]&255)<<24|ramps[channel[p]][shade[p]];
        }
        return out;
    }
}
