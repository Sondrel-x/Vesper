package vesper.engine.vulkan;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import org.lwjgl.system.MemoryUtil;

/** Developer tool, in no jar: what SodiumTerrainProbe and SodiumLayerProbe have to ask of classes only this package sees. */
public final class TerrainLimits{
    private TerrainLimits(){}

    /** The device's next wait for a batch is not made and says that the time ran out; with `lost` the one after it says that the device is lost. */
    public static void nextWaitRunsOut(VulkanGpu gpu,boolean lost){
        gpu.gpu.pretendWaits.add(VkStructs.TIMEOUT);
        if(lost)gpu.gpu.pretendWaits.add(VkStructs.ERROR_DEVICE_LOST);
    }
    /** How many of those have not been asked for yet; they are forgotten. */
    public static int waitsLeft(VulkanGpu gpu){
        int n=gpu.gpu.pretendWaits.size();
        gpu.gpu.pretendWaits.clear();
        return n;
    }
    public static boolean alive(VulkanGpu gpu){return gpu.gpu.alive();}

    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    /** What stays with a device: shader pairs with a layout, pieces of native memory, open objects. */
    public static int[] kept(VulkanGpu gpu){return new int[]{gpu.pipelines.layouts(),gpu.gpu.c.held(),gpu.open()};}

    private static final int SIZE=600;
    /** Two buffers as numbers, next to what QuadIndices knows of them; `piece` = which writing a number is from, 0 = overwritten or none. */
    private static final class Side{
        final int[] now=new int[SIZE], piece=new int[SIZE];
        final QuadIndices known=new QuadIndices(null);
    }

    /**
     * QuadIndices against looking at the numbers themselves, over random writes and copies of good and bad indices. What it knows has to be
     * right, and it has to know every run that was written as whole quads and not touched since. Returns how many answers were compared.
     */
    public static int quads(){
        Random r=new Random(5);
        Side[] sides={new Side(),new Side()};
        ByteBuffer room=ByteBuffer.allocateDirect(4*SIZE).order(ByteOrder.nativeOrder());
        int next=1, known=0, unknown=0;
        for(int step=0;step<40_000;step++){
            Side to=sides[r.nextInt(2)], from=sides[r.nextInt(2)];
            if(r.nextInt(3)>0){
                int n=r.nextInt(5)==0?1+r.nextInt(40):6*(1+r.nextInt(12)), at=r.nextInt(SIZE-n+1), first=r.nextInt(4)==0?0:r.nextInt(50);
                int[] data=new int[n];
                boolean pattern=r.nextBoolean(), good=n%6==0;
                for(int i=0;i<n;i+=6){
                    int quad=pattern?first+i/6:r.nextInt(100);
                    for(int k=0;k<6&&i+k<n;k++)data[i+k]=4*quad+new int[]{0,1,2,2,3,0}[k];
                }
                if(good&&r.nextInt(4)==0){
                    data[r.nextInt(n)]=r.nextBoolean()?-1:1_000_000;   // one index out of its quad
                    good=false;
                }
                room.asIntBuffer().put(data);
                to.known.written(4L*at,MemoryUtil.memAddress(room),4L*n);
                System.arraycopy(data,0,to.now,at,n);
                cut(to,at,n);
                Arrays.fill(to.piece,at,at+n,good?next++:0);
            }else{
                int n=1+r.nextInt(200), a=r.nextInt(SIZE-n+1), b=r.nextInt(SIZE-n+1);
                if(from==to&&Math.abs(a-b)<n)continue;
                int[] data=Arrays.copyOfRange(from.now,a,a+n), piece=Arrays.copyOfRange(from.piece,a,a+n);
                // Only pieces that are copied as a whole stay known.
                for(int i=0;i<n;i++)if(piece[i]!=0&&(a>0&&from.piece[a-1]==piece[i]||a+n<SIZE&&from.piece[a+n]==piece[i]))piece[i]=0;
                to.known.copied(from.known,4L*a,4L*b,4L*n);
                cut(to,b,n);
                System.arraycopy(data,0,to.now,b,n);
                for(int i=0;i<n;){
                    int end=i;
                    while(end<n&&piece[end]==piece[i])end++;
                    Arrays.fill(to.piece,b+i,b+end,piece[i]==0?0:next++);
                    i=end;
                }
            }
            for(int ask=0;ask<4;ask++){
                int first=r.nextInt(SIZE), count=Math.min(SIZE-first,r.nextInt(8)==0?r.nextInt(30):6*r.nextInt(10));
                if(r.nextBoolean())while(first>0&&to.piece[first-1]==to.piece[first])first--;   // from the start of a piece
                if(first+count>SIZE)continue;
                long answer=to.known.reach(first,count);
                check(answer==to.known.reach(first,count),"the same question has two answers");
                if(count==0)continue;
                int start=first;
                while(start>0&&to.piece[start-1]==to.piece[first])start--;
                boolean whole=to.piece[first]!=0&&count%6==0&&(first-start)%6==0;
                long highest=0;
                for(int i=first;i<first+count;i++){
                    whole&=to.piece[i]==to.piece[first];
                    highest=Math.max(highest,to.now[i]&0xFFFFFFFFL);
                }
                long wanted=whole?highest/4*4+4:-1;
                check(answer==wanted,"step "+step+": "+count+" indices from "+first+" reach "+answer+", not "+wanted);
                if(whole)known++;else unknown++;
            }
        }
        check(known>5000&&unknown>5000,"the check asked too little: "+known+" known, "+unknown+" unknown");
        // Memory that stays mapped is never known, whatever is written later.
        sides[0].known.untracked();
        room.asIntBuffer().put(new int[]{0,1,2,2,3,0});
        sides[0].known.written(0,MemoryUtil.memAddress(room),24);
        check(sides[0].known.reach(0,6)==-1,"memory that stays mapped is known");
        check(sides[1].known.reach(-6,6)==-1&&sides[1].known.reach(0,-6)==-1,"negative numbers are known");
        return known+unknown;
    }
    /** Everything written is hit: the pieces it touches are gone as a whole. */
    private static void cut(Side s,int at,int n){
        for(int i=at;i<at+n;i++){
            int p=s.piece[i];
            if(p==0)continue;
            for(int k=i-1;k>=0&&s.piece[k]==p;k--)s.piece[k]=0;
            for(int k=i;k<SIZE&&s.piece[k]==p;k++)s.piece[k]=0;
        }
    }
}
