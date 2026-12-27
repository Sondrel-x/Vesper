package vesper.engine.sodiumvk;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.SharedQuadIndexBuffer;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.minecraft.class_12137;
import vesper.engine.vulkan.QuadIndices;
import vesper.engine.vulkan.SodiumTerrainGpu;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Sodium's ChunkRenderer on Vulkan: walks Sodium's visible lists, reads its table of each section, and has SodiumTerrainGpu draw
 * straight from the region buffers SodiumCommands filled. The draws are Vesper's own list, in Sodium's order.
 *
 * SodiumDevice hands it to Sodium when vkgame draws. It has only run in SodiumTerrainProbe and, through the game's and Sodium's own calls, in the
 * start probe (GameTerrain); never in a real game.
 */
final class SodiumTerrain implements ChunkRenderer{
    /** What Sodium's interface does not hand over. SodiumGame has the answers of the running game. */
    interface Surroundings{
        RenderPipeline state(TerrainRenderPass pass);
        SodiumTerrainGpu.Target target(TerrainRenderPass pass);
        /** The atlas with the sampler Sodium was given, and the light texture. */
        SodiumTerrainGpu.Textures textures(TerrainRenderPass pass,class_12137 sampler);
        /** How long a new section takes to appear; 0 = at once. */
        float fadeMillis();
        boolean supersample();
        /** Sodium's setting to leave out sides that face away. */
        boolean leaveOutHiddenSides();
        /** The clock of RenderRegion.getCreationTime. */
        long now();
    }

    private static final int SIDES=ModelQuadFacing.COUNT, ALL_SIDES=(1<<SIDES)-1;

    private final Surroundings game;
    private final SodiumTerrainGpu gpu;
    private final SharedQuadIndexBuffer quads;
    private int[] draws=new int[3*1024];
    private int count;

    SodiumTerrain(VulkanGpu device,Surroundings game,CommandList commands){
        this.game=game;
        gpu=new SodiumTerrainGpu(device);
        quads=new SharedQuadIndexBuffer(commands,SharedQuadIndexBuffer.IndexType.INTEGER);
    }

    @Override public void render(ChunkRenderMatrices matrices,CommandList commands,ChunkRenderListIterable lists,TerrainRenderPass pass,CameraTransform camera,
                                 FogParameters fog,boolean sorted,class_12137 sampler){
        // Water from far to near, everything else from near to far.
        boolean backwards=pass.isTranslucent(), ownOrder=backwards&&sorted;
        List<SodiumTerrainGpu.Region> regions=new ArrayList<>();
        int most=0;
        for(Iterator<ChunkRenderList> all=lists.iterator(backwards);all.hasNext();){
            ChunkRenderList list=all.next();
            RenderRegion region=list.getRegion();
            SectionRenderDataStorage storage=region.getStorage(pass);
            RenderRegion.DeviceResources buffers=region.getResources();
            if(storage==null||buffers==null)continue;
            most=Math.max(most,collect(list,region,storage,camera,backwards,ownOrder));
            if(count==0)continue;
            // Uploads new times, so it has to be done before the render pass; the same goes for the shared indices below.
            GlBuffer fades=buffers.prepareChunkData(commands);
            GpuBuffer times=memory(fades);
            // An empty section can already be built when blocks are placed. Sodium then
            // skips writeMeshTimes, so its zeroed CPU table never reaches mutable storage.
            if(fades instanceof SodiumObjects.Mutable mutable&&!mutable.receivedUpload){
                try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
                    int bytes=SodiumTerrainGpu.SECTIONS*Integer.BYTES;
                    commands.uploadDataToOffset(mutable,0,stack.ncalloc(4,1,bytes),bytes);
                }
            }
            regions.add(new SodiumTerrainGpu.Region(memory(buffers.getGeometryBuffer()),ownOrder?indices(buffers.getIndexBuffer()):null,times,
                    offset(region.getOriginX(),camera.intX,camera.fracX),offset(region.getOriginY(),camera.intY,camera.fracY),offset(region.getOriginZ(),camera.intZ,camera.fracZ),
                    age(game.now()-region.getCreationTime()),Arrays.copyOf(draws,3*count),count));
        }
        if(regions.isEmpty())return;
        if(!ownOrder){
            quads.ensureCapacity(commands,most);
            QuadIndices shared=indices(quads.getBufferObject());
            regions.replaceAll(r->new SodiumTerrainGpu.Region(r.vertices(),shared,r.fades(),r.x(),r.y(),r.z(),r.now(),r.draws(),r.count()));
        }
        gpu.draw(game.state(pass),pass.supportsFragmentDiscard(),game.target(pass),game.textures(pass,sampler),
                new SodiumTerrainGpu.Look(matrices.projection(),matrices.modelView(),fog.red(),fog.green(),fog.blue(),fog.alpha(),
                        fog.environmentalStart(),fog.environmentalEnd(),fog.renderStart(),fog.renderEnd(),game.fadeMillis(),game.supersample()),regions);
    }

    private static GpuBuffer memory(GlBuffer b){
        b.handle();   // throws if it was deleted
        return SodiumObjects.stored(b).memory();
    }
    private static QuadIndices indices(GlBuffer b){
        b.handle();
        return SodiumObjects.stored(b).quads();
    }
    /**
     * A region's age for the shader, which has 32 bits for it: 24.8 days. Sodium notes a section's time in as many, so every section it could
     * note is older than any fading once they are used up: -1. Below 0 the clock was set back; then the region is new.
     */
    static int age(long millis){return millis>Integer.MAX_VALUE?-1:(int)Math.max(0,millis);}
    /** Whole blocks first: far out a float holds no fractions of them any more. */
    private static float offset(int corner,int block,float fraction){return (corner-block)-fraction;}

    /** Fills `draws` and `count` for one region; returns the most indices one draw reads. */
    int collect(ChunkRenderList list,RenderRegion region,SectionRenderDataStorage storage,CameraTransform camera,boolean backwards,boolean ownOrder){
        count=0;
        int most=0;
        ByteIterator sections=list.sectionsWithGeometryIterator(backwards);
        RenderRegion.DeviceResources buffers=region.getResources();
        if(sections==null||buffers==null)return 0;
        GpuBuffer vertices=memory(buffers.getGeometryBuffer());
        room=vertices==null?0:vertices.size()/SodiumTerrainGpu.STRIDE;
        sorted=ownOrder?indices(buffers.getIndexBuffer()):null;
        while(sections.hasNext()){
            int section=sections.nextByteAsInt();
            long data=storage.getDataPointer(section);
            int sides=SectionRenderDataUnsafe.getSliceMask(data);
            if(game.leaveOutHiddenSides())sides&=facing(region.getChunkX()+LocalSectionIndex.unpackX(section),region.getChunkY()+LocalSectionIndex.unpackY(section),
                    region.getChunkZ()+LocalSectionIndex.unpackZ(section),camera);
            if(sides==0)continue;
            int before=count;
            String broken=broken(data,ownOrder);
            if(broken==null)broken=section(data,sides,ownOrder);
            if(broken!=null){
                count=before;   // also what was made of it before the mistake was seen
                leaveOut(region,section,broken);
            }
        }
        for(int i=0;i<count;i++)most=Math.max(most,draws[3*i+1]);
        return most;
    }

    /** How many vertices the region's buffer has room for, and what is known of its sorted indices (null: they are not used). */
    private long room;
    private QuadIndices sorted;
    /** From broken() for section(): the vertices of the seven runs, and which side each is. */
    private final int[] vertices=new int[SIDES], sideOf=new int[SIDES];

    /**
     * Null, or why Sodium's table of a section cannot be right. Looked at as a whole before the first draw is made of it, with the numbers
     * as Sodium stores them, 32 bits without a sign: every vertex and index of it has to be there. Which draws are made of it depends on the
     * sides that are seen; what each of them reaches from its own first vertex is looked at in section().
     */
    private String broken(long data,boolean ownOrder){
        long first=SectionRenderDataUnsafe.getBaseElement(data), from=SectionRenderDataUnsafe.getBaseVertex(data), order=SectionRenderDataUnsafe.getFacingList(data), sum=0;
        boolean own=ownOrder&&SectionRenderDataUnsafe.isLocalIndex(data);
        long left=Math.min(room,Integer.MAX_VALUE/6*4)-from;   // so that six indices for four vertices are still an int
        for(int i=0;i<SIDES;i++){
            long n=SectionRenderDataUnsafe.getVertexCount(data,i);
            int side=own?i:(int)(order>>>8*i&255);
            if(n<0||n%4!=0)return n+" vertices are not whole quads";
            if(n>0&&side>=SIDES)return "there is no side "+side;
            sum+=n;
            if(from<0||sum>left)return "vertices "+from+" to "+(from+sum)+" are outside its buffer of "+room;
            vertices[i]=(int)n;
            sideOf[i]=side;
        }
        if(!ownOrder)return null;
        long indices=sum/4*6;
        if(first<0||first+indices>Integer.MAX_VALUE)return "indices from "+first;
        if(sum>0&&sorted==null)return "there are no sorted indices";
        // Shared indices are one run for all sides, its own are one for each. No run may reach past the section's own vertices.
        if(!own)return unreachable((int)first,(int)indices,sum);
        for(int i=0;i<SIDES;i++){
            String no=unreachable((int)first,vertices[i]/4*6,sum);
            if(no!=null)return no;
            first+=vertices[i]/4*6;
            sum-=vertices[i];
        }
        return null;
    }
    private String unreachable(int first,int count,long vertices){
        if(count==0)return null;
        long reach=sorted.reach(first,count);
        return reach<0?count+" indices from "+first+" are not known as whole quads":reach>vertices?count+" indices from "+first+" reach "+reach+" of "+vertices+" vertices":null;
    }

    private int leftOut;
    /** The rest of the terrain is drawn. Said once: it would be the same in every frame. */
    private void leaveOut(RenderRegion region,int section,String why){
        if(leftOut++==0)System.err.println("Vesper engine: vkgame leaves out a section of Sodium's terrain ("+(region.getChunkX()+LocalSectionIndex.unpackX(section))+", "
                +(region.getChunkY()+LocalSectionIndex.unpackY(section))+", "+(region.getChunkZ()+LocalSectionIndex.unpackZ(section))+"): "+why);
    }
    /** For checks: how often a section was left out because its table was broken. */
    int leftOut(){return leftOut;}

    /**
     * A section's vertices lie side after side; `order` says which side is the n-th. Neighbours that are both visible become one draw.
     * With indices of its own, each side has its own run of them, which counts from the side's first vertex. broken() has looked at the table
     * and at those runs before. Shared indices are read from the same place by every draw, also by one that begins at a later vertex because a
     * side before it is hidden, so each such draw is looked at here. Null, or why one of them reaches past the section's end.
     */
    private String section(long data,int sides,boolean ownOrder){
        int first=(int)SectionRenderDataUnsafe.getBaseElement(data), vertex=(int)SectionRenderDataUnsafe.getBaseVertex(data);
        boolean own=ownOrder&&SectionRenderDataUnsafe.isLocalIndex(data);
        if(!ownOrder)first=0;
        int from=vertex, run=0, end=vertex;
        for(int n:vertices)end+=n;
        for(int i=0;i<SIDES;i++){
            int n=vertices[i], indices=n/4*6;
            boolean shown=(sides>>>sideOf[i]&1)!=0;
            if(n==0)continue;   // nothing between its neighbours
            if(own){
                if(shown)add(first,indices,vertex);
                first+=indices;
            }else if(shown)run+=indices;
            else{
                String no=ownOrder?unreachable(first,run,end-from):null;
                if(no!=null)return no;
                if(run>0)add(first,run,from);
                run=0;
                from=vertex+n;
            }
            vertex+=n;
        }
        String no=ownOrder&&!own?unreachable(first,run,end-from):null;
        if(no==null&&run>0)add(first,run,from);
        return no;
    }
    private void add(int first,int indices,int vertex){
        if(3*count==draws.length)draws=Arrays.copyOf(draws,2*draws.length);
        draws[3*count]=first;
        draws[3*count+1]=indices;
        draws[3*count+2]=vertex;
        count++;
    }

    /** The sides of a section that can face the camera. Geometry may stand out of its section a little; hence a block more. Same draws as Sodium's in SodiumTerrainProbe. */
    private static int facing(int x,int y,int z,CameraTransform camera){
        int sides=1<<ModelQuadFacing.UNASSIGNED.ordinal();
        int[] corner={x<<4,y<<4,z<<4}, eye={camera.intX,camera.intY,camera.intZ};
        for(int k=0;k<3;k++){
            if(eye[k]>corner[k]-1)sides|=1<<POSITIVE[k];
            if(eye[k]<corner[k]+17)sides|=1<<NEGATIVE[k];
        }
        return sides&ALL_SIDES;
    }
    private static final int[] POSITIVE={ModelQuadFacing.POS_X.ordinal(),ModelQuadFacing.POS_Y.ordinal(),ModelQuadFacing.POS_Z.ordinal()},
            NEGATIVE={ModelQuadFacing.NEG_X.ordinal(),ModelQuadFacing.NEG_Y.ordinal(),ModelQuadFacing.NEG_Z.ordinal()};

    /** For checks: the draws of the last region collected. */
    int[] lastDraws(){return Arrays.copyOf(draws,3*count);}

    @Override public void delete(CommandList commands){
        quads.delete(commands);
        gpu.close();
    }
}
