package vesper.cosmetics;

import java.io.*;

/**
 * A baked Vesper Cosmetic Model (VCM2, written by art/cosmetics/smooth.py): a smooth mesh at three
 * levels of detail, where each vertex follows one or two bones. Geometry is immutable and shared by
 * every player wearing the piece; only bone rotations change per frame.
 */
public final class VcmModel {
    public static final int MAGIC=0x56434D32, LEVELS=3;
    /** Draw passes: solid, see-through, glowing. */
    public static final int BASE=0, CLEAR=1, LIT=2;
    public static final String[] ATTACH={"head","body","rightArm","leftArm","rightLeg","leftLeg"};

    /** One detail level. Run r covers vertices firstVert[r]..firstVert[r+1] and quads firstQuad[r]..firstQuad[r+1]. */
    public static final class Level{
        public int verts,quads;
        public float[] pos,normal,weight,uv;     // uv only on painted models
        public byte[] boneA,boneB,material;
        public int[] shade;                      // vertex colour: baked soft shadow
        public byte[] pass,part;
        public int[] firstVert,firstQuad;
        public char[] index;                     // four per quad
    }

    public final String name;
    public final int attach;
    /** True when the mesh carries its own texture coordinates (capes). */
    public final boolean painted;
    /** Per material: colour channel (4 = white), finish, brightness percent, opacity 0-255. */
    public final int[] channel, finish, tone, alpha;
    public final String[] boneNames;
    // Owned by this immutable model. Reloading a model builds a fresh index (at most 32 bones).
    private final java.util.Map<String,Integer> boneIndex=new java.util.HashMap<>();
    public final int[] parent;
    /** Bone pivot relative to its parent pivot (blocks) and rest rotation (radians), xyz each. */
    public final float[] pivot, rest;
    /** Bone pivot in the space the vertices are stored in. */
    public final float[] bind;
    public final Level[] levels;
    private final boolean[] has=new boolean[3];

    public VcmModel(String name,InputStream raw)throws IOException{
        this.name=name;
        var in=new DataInputStream(new BufferedInputStream(raw));
        if(in.readInt()!=MAGIC)throw new IOException(name+": not a VCM2 model");
        painted=in.readUnsignedByte()!=0;
        int mats=in.readUnsignedByte();
        if(mats>16)throw new IOException(name+": materials");
        channel=new int[mats];finish=new int[mats];tone=new int[mats];alpha=new int[mats];
        for(int i=0;i<mats;i++){
            channel[i]=in.readUnsignedByte();finish[i]=in.readUnsignedByte();tone[i]=in.readUnsignedByte();alpha[i]=in.readUnsignedByte();
            if(channel[i]>4||finish[i]>ShadeMap.INK)throw new IOException(name+": material");
        }
        int bones=in.readUnsignedByte();
        if(bones<1||bones>32)throw new IOException(name+": bones");
        boneNames=new String[bones];parent=new int[bones];pivot=new float[bones*3];rest=new float[bones*3];bind=new float[bones*3];
        for(int b=0;b<bones;b++){
            byte[] n=new byte[in.readUnsignedByte()];in.readFully(n);boneNames[b]=new String(n,java.nio.charset.StandardCharsets.UTF_8);
            boneIndex.putIfAbsent(boneNames[b],b);
            parent[b]=in.readByte();
            if(parent[b]>=b)throw new IOException(name+": bone order");
            for(int k=0;k<3;k++){
                bind[b*3+k]=in.readFloat();
                pivot[b*3+k]=bind[b*3+k]-(parent[b]<0?0:bind[parent[b]*3+k]);
            }
            for(int k=0;k<3;k++)rest[b*3+k]=in.readFloat();
        }
        attach=in.readUnsignedByte();
        if(attach>=ATTACH.length)throw new IOException(name+": attach");
        levels=new Level[in.readUnsignedByte()];
        if(levels.length>LEVELS)throw new IOException(name+": levels");
        for(int l=0;l<levels.length;l++)levels[l]=level(in,mats,bones);
    }

    private Level level(DataInputStream in,int mats,int bones)throws IOException{
        var o=new Level();
        o.verts=in.readUnsignedShort();o.quads=in.readUnsignedShort();
        int runs=in.readUnsignedByte(),n=o.verts;
        o.pass=new byte[runs];o.part=new byte[runs];o.firstVert=new int[runs+1];o.firstQuad=new int[runs+1];
        for(int r=0;r<runs;r++){
            o.pass[r]=in.readByte();o.part[r]=in.readByte();
            if(o.pass[r]<0||o.pass[r]>LIT||o.part[r]<0||o.part[r]>8)throw new IOException(name+": run");
            has[o.pass[r]]=true;
            o.firstVert[r+1]=o.firstVert[r]+in.readUnsignedShort();
            o.firstQuad[r+1]=o.firstQuad[r]+in.readUnsignedShort();
        }
        if(o.firstVert[runs]!=n||o.firstQuad[runs]!=o.quads)throw new IOException(name+": run totals");
        o.pos=new float[n*3];o.normal=new float[n*3];o.weight=new float[n];o.uv=painted?new float[n*2]:null;
        o.boneA=new byte[n];o.boneB=new byte[n];o.material=new byte[n];o.shade=new int[n];
        for(int i=0;i<n;i++){
            for(int k=0;k<3;k++)o.pos[i*3+k]=in.readShort()/2048f;
            for(int k=0;k<3;k++)o.normal[i*3+k]=in.readByte()/127f;
            o.boneA[i]=in.readByte();o.boneB[i]=in.readByte();
            o.weight[i]=in.readUnsignedByte()/255f;
            o.material[i]=in.readByte();
            int s=in.readUnsignedByte();
            o.shade[i]=0xff000000|s<<16|s<<8|s;
            if(painted){o.uv[i*2]=in.readUnsignedShort()/65535f;o.uv[i*2+1]=in.readUnsignedShort()/65535f;}
            if(o.boneA[i]<0||o.boneA[i]>=bones||o.boneB[i]<0||o.boneB[i]>=bones||o.material[i]<0||o.material[i]>=mats)
                throw new IOException(name+": vertex");
        }
        o.index=new char[o.quads*4];
        for(int i=0;i<o.index.length;i++){o.index[i]=in.readChar();if(o.index[i]>=n)throw new IOException(name+": quad");}
        for(int r=0;r<runs;r++)for(int i=o.firstQuad[r]*4;i<o.firstQuad[r+1]*4;i++)
            if(o.index[i]<o.firstVert[r]||o.index[i]>=o.firstVert[r+1])throw new IOException(name+": run quad");
        return o;
    }

    public int bone(String name){return boneIndex.getOrDefault(name,-1);}
    public boolean has(int pass){return has[pass];}
    public Level level(int lod){return levels[Math.min(lod,levels.length-1)];}
}
