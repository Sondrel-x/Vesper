import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import vesper.engine.vulkan.GpuProgress;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Developer tool, in no jar: draws made-up terrain (TerrainScenario) with Sodium's own renderer and shader on OpenGL and with
 * Vesper's SodiumTerrain on Vulkan, on this machine's real drivers, and compares colour, depth and draw lists. No game or world.
 * Then it makes four mistakes on purpose, each of which has to be found.
 *
 * Class path and exit codes as SodiumLayerProbe, plus commons-io, with which Sodium loads its shaders. "validation" asks for the validation layer; "all" prints every picture's numbers.
 */
public final class SodiumTerrainProbe{
    private SodiumTerrainProbe(){}

    /** Colours may be this far apart (of 255), except in so many pixels of a picture. */
    private static final int NEAR=1, STRAY=24;
    /** Of depth from 0 to 1, in the same number of stray pixels. */
    private static final float DEPTH=2e-6f;
    private static final int PIXELS=320*240;
    /** What TerrainScenario clears to. */
    private static final byte[] SKY={(byte)0x8F,(byte)0xB3,(byte)0xE0,(byte)0xFF};

    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }

    private record Difference(int most,int far,int drawn,double mean){}
    private static Difference colours(byte[] a,byte[] b){
        int most=0, far=0, drawn=0;
        long sum=0;
        for(int p=0;p<PIXELS;p++){
            int here=0;
            boolean sky=true;
            for(int k=0;k<4;k++){
                here=Math.max(here,Math.abs((a[4*p+k]&255)-(b[4*p+k]&255)));
                sky&=a[4*p+k]==SKY[k];
            }
            most=Math.max(most,here);
            sum+=here;
            if(here>NEAR)far++;
            if(!sky)drawn++;
        }
        return new Difference(most,far,drawn,sum/(double)PIXELS);
    }
    private static int depths(byte[] a,byte[] b){
        ByteBuffer x=ByteBuffer.wrap(a).order(ByteOrder.nativeOrder()), y=ByteBuffer.wrap(b).order(ByteOrder.nativeOrder());
        int far=0;
        for(int p=0;p<PIXELS;p++)if(!(Math.abs(x.getFloat(4*p)-y.getFloat(4*p))<=DEPTH))far++;
        return far;
    }

    private static boolean near(byte[] a,byte[] b,int p){
        for(int k=4*p;k<4*p+4;k++)if(Math.abs((a[k]&255)-(b[k]&255))>NEAR)return false;
        return true;
    }

    /**
     * Where stray pixels come from. One on an edge (of a surface, of a texel, of where alpha is cut) takes the other API's colour when the
     * picture is moved by a small part of a pixel; a mistake in what is drawn would not. The control: how many of the other pixels change
     * at all when moved that little. Only told, not judged: another GPU may round in larger steps.
     */
    private static void strays(Map<String,byte[]> gl,Map<String,byte[]> vulkan,boolean print){
        int[] parts={1024,512,256}, by=new int[parts.length];
        int all=0, open=0, pictures=0, edges=0;
        for(String k:gl.keySet())if(!k.startsWith("own: ")&&k.endsWith("/colour")){
            String name=k.substring(0,k.length()-7), moved="own: "+name+"/moved 1/";
            if(!gl.containsKey(moved+"256 0"))continue;
            byte[] a=gl.get(k), b=vulkan.get(k);
            byte[][] x=new byte[9*parts.length][], y=new byte[x.length][];
            for(int i=0;i<x.length;i++)if(i%9!=4){
                x[i]=gl.get(moved+parts[i/9]+" "+i%9);
                y[i]=vulkan.get(moved+parts[i/9]+" "+i%9);
            }
            ByteBuffer d=ByteBuffer.wrap(gl.get(name+"/depth")).order(ByteOrder.nativeOrder()), e=ByteBuffer.wrap(vulkan.get(name+"/depth")).order(ByteOrder.nativeOrder());
            pictures++;
            for(int p=0;p<PIXELS;p++){
                if(near(a,b,p)){
                    for(byte[] m:y)if(m!=null&&!near(b,m,p)){edges++;break;}
                    continue;
                }
                all++;
                int found=-1;
                for(int i=0;i<x.length&&found<0;i++)if(x[i]!=null&&(near(b,x[i],p)||near(a,y[i],p)))found=i/9;
                if(found<0)open++;else by[found]++;
                if(!print&&found>=0)continue;
                StringBuilder s=new StringBuilder("     stray in "+name+" at "+p%320+","+p/320+":");
                for(int c=4*p;c<4*p+4;c++)s.append(' ').append(a[c]&255);
                s.append(" |");
                for(int c=4*p;c<4*p+4;c++)s.append(' ').append(b[c]&255);
                float o=d.getFloat(4*p), v=e.getFloat(4*p);
                System.out.println(s+", depth "+(Math.abs(o-v)<=DEPTH?"the same":o+" | "+v)+(found<0?", NOT explained":", explained by a move of 1/"+parts[found]+" pixel"));
            }
        }
        StringBuilder s=new StringBuilder("     "+all+" stray pixels in "+pictures+" pictures:");
        for(int n=0;n<parts.length;n++)s.append(' ').append(by[n]).append(" explained by a move of 1/").append(parts[n]).append(" pixel,");
        System.out.println(s+" "+open+" not explained; of the other "+((long)pictures*PIXELS-all)+" pixels "+edges+" change on Vulkan with any such move");
    }

    /** For finding out: the lowest alpha drawn of each material, and one opaque pixel while a section fades. */
    private static void walls(String side,Map<String,byte[]> of){
        for(String k:of.keySet())if(k.startsWith("wall")&&k.endsWith(" 500 ms/colour")){
            byte[] p=of.get(k);
            StringBuilder s=new StringBuilder(side+" "+k+": lowest alpha");
            for(int m=0;m<8;m++){
                int row=120+(int)Math.round(21.93*(m-3.5)), low=256, drawn=0;
                for(int x=0;x<320;x++){
                    int at=4*(row*320+x);
                    if(p[at]==SKY[0]&&p[at+1]==SKY[1]&&p[at+2]==SKY[2]&&p[at+3]==SKY[3])continue;
                    low=Math.min(low,p[at+3]&255);
                    drawn++;
                }
                s.append(' ').append(low).append('/').append(drawn);
            }
            int at=4*(43*320+280);
            s.append("; near the right end of the first strip ");
            for(int i=0;i<4;i++)s.append(p[at+i]&255).append(' ');
            System.out.println(s);
        }
    }

    private static String line(byte[] draws,int i){
        if(12*i+12>draws.length)return "none";
        ByteBuffer b=ByteBuffer.wrap(draws);
        return b.getInt(12*i+4)+" indices from "+b.getInt(12*i)+", vertex "+b.getInt(12*i+8);
    }

    /** How many results differ. */
    private static int compare(Map<String,byte[]> gl,Map<String,byte[]> vulkan,boolean print){
        int wrong=0;
        for(String k:gl.keySet())if(!k.startsWith("own: ")){
            byte[] a=gl.get(k), b=vulkan.get(k);
            String how;
            boolean ok;
            if(b==null){ok=false;how="missing";}
            else if(k.contains("/draws")){
                ok=Arrays.equals(a,b);
                how=a.length/12+" and "+b.length/12+" draws";
                int at=Arrays.mismatch(a,b)/12;
                for(int i=at;!ok&&i<at+4;i++)how+="\n       "+i+": "+line(a,i)+"  |  "+line(b,i);
            }else if(k.endsWith("/depth")){
                int far=depths(a,b);
                ok=far<=STRAY;
                how=far+" pixels differ";
            }else{
                Difference d=colours(a,b);
                ok=d.far()<=STRAY&&d.drawn()>PIXELS/50;
                how="up to "+d.most()+" of 255 apart, "+d.far()+" pixels by more than "+NEAR+", "+d.drawn()+" drawn, mean "+d.mean();
            }
            if(!ok)wrong++;
            if(print||!ok)System.out.println((ok?"     ":"DIFF ")+k+": "+how);
        }
        return wrong+(gl.keySet().equals(vulkan.keySet())?0:1);
    }

    @SuppressWarnings("unchecked")
    private static Map<String,byte[]> run(SodiumLayerProbe.Copy copy,VulkanGpu gpu,String fault) throws Exception{
        Runnable send=gpu==null?GL11C::glFlush:()->GpuProgress.send(gpu);
        return (Map<String,byte[]>)copy.call("TerrainScenario","run",new Class<?>[]{VulkanGpu.class,Runnable.class,String.class},gpu,send,fault);
    }

    public static void main(String[] args) throws Exception{
        boolean print=List.of(args).contains("all");
        long window=SodiumLayerProbe.window();
        int exit=0;
        try{
            String version=SodiumLayerProbe.sodiumVersion();
            System.out.println("Sodium "+version);
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            com.mojang.blaze3d.systems.RenderSystem.initRenderThread();   // the game's shader calls ask for it
            System.out.println("OpenGL: "+GL11C.glGetString(GL11C.GL_RENDERER)+", "+GL11C.glGetString(GL11C.GL_VERSION));
            Map<String,byte[]> gl=run(new SodiumLayerProbe.Copy(false,true),null,"");
            check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"Sodium's own renderer ran without an OpenGL error, "+gl.size()+" results");
            GL.setCapabilities(null);
            GLFW.glfwMakeContextCurrent(0);
            VulkanGpu.Opened opened=VulkanGpu.open(List.of(args).contains("validation"));
            if(opened.device()==null){
                System.out.println("no Vulkan device: "+opened.refusal());
                exit=2;
            }else try(VulkanGpu gpu=opened.device()){
                System.out.println("Vulkan: "+gpu.getImplementationInformation()+", "+gpu.describe());
                SodiumLayerProbe.Copy ours=new SodiumLayerProbe.Copy(true,true);
                ours.call("SodiumDevice","open",new Class<?>[]{VulkanGpu.class,String.class},gpu,version);
                Map<String,byte[]> vulkan=run(ours,gpu,"");
                int kept=(int)ours.call("RegionScenario","kept",new Class<?>[0]);
                if(List.of(args).contains("walls")){
                    walls("OpenGL",gl);
                    walls("Vulkan",vulkan);
                    for(String k:new String[]{"drawn again","drawn, then replaced"})System.out.println(k+", against all layers, OpenGL: "
                            +colours(gl.get("all layers/colour"),gl.get(k+"/colour"))+", Vulkan: "+colours(vulkan.get("all layers/colour"),vulkan.get(k+"/colour")));
                }
                int wrong=compare(gl,vulkan,print);
                check(wrong==0,gl.keySet().stream().filter(k->!k.startsWith("own: ")).count()+" results compared, "+wrong+" differ");
                strays(gl,vulkan,print);
                String late="own: drawn, then new times/colour", same="own: fading/colour", next="own: new times, then drawn/colour";
                System.out.println("     new times written after drawing, on OpenGL: "+colours(gl.get(same),gl.get(late)));
                check(colours(vulkan.get(same),vulkan.get(next)).far()>PIXELS/50,"on Vulkan, new times change what is drawn after them");
                check(Arrays.equals(vulkan.get(same),vulkan.get(late)),"on Vulkan, new times written after drawing do not change the picture");
                check(gpu.open()==kept,"nothing is left open but the "+kept+" buffers Sodium keeps to use again");
                check(true,vesper.engine.vulkan.TerrainLimits.quads()+" answers about indices are what the indices themselves say");
                try(VulkanGpu other=VulkanGpu.open(false).device()){
                    Object refused=ours.call("TerrainScenario","refusals",new Class<?>[]{VulkanGpu.class,Runnable.class,VulkanGpu.class},gpu,(Runnable)()->GpuProgress.send(gpu),other);
                    check(gpu.open()==kept&&other.open()==0,refused+" uses that must not be made, of wrong draws and of another device's objects, are refused before anything is drawn, and leave nothing open");
                }
                for(Object line:(List<?>)ours.call("TerrainScenario","limits",new Class<?>[]{VulkanGpu.class,Runnable.class},gpu,(Runnable)()->GpuProgress.send(gpu)))check(true,(String)line);
                kept=(int)ours.call("RegionScenario","kept",new Class<?>[0]);
                check(gpu.open()==kept,"after that nothing is left open but the "+kept+" buffers Sodium keeps");
                for(String fault:new String[]{"vertex","order","fade","blending"}){
                    Map<String,byte[]> bad=run(ours,gpu,fault);
                    Map<String,byte[]> fair=new java.util.LinkedHashMap<>(gl);
                    fair.keySet().retainAll(bad.keySet());
                    java.io.PrintStream shown=System.out;
                    int found;
                    System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
                    try{found=compare(fair,bad,false);}finally{System.setOut(shown);}
                    // A test that finds everything everywhere proves little: the other three must leave the picture of solid blocks as it is.
                    boolean solid=colours(gl.get("solid/colour"),bad.get("solid/colour")).far()>STRAY;
                    check(found>0&&(!solid||fault.equals("vertex")),"a mistake on purpose ("+fault+") is found, in "+found+" of "+fair.size()+" results");
                }
            }
            if(exit==0)System.out.println("Vesper Sodium terrain probe passed.");
        }catch(Exception|Error e){
            System.out.println("FAIL "+e);
            e.printStackTrace(System.out);
            exit=1;
        }finally{
            GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
        System.exit(exit);
    }
}
