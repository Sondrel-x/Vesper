import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import vesper.engine.vulkan.GpuProgress;
import vesper.engine.vulkan.VulkanGpu;

/**
 * Developer tool, in no jar: runs Sodium's own region buffer code (RegionScenario) on Sodium's OpenGL device in a hidden window
 * and on Vesper's Vulkan device, on this machine's real drivers, and compares. No game, world or terrain shader.
 *
 * Sodium's classes are loaded from its jar twice. For Vulkan one thing in them is changed, in memory: the constant in
 * RenderDevice gets Vesper's device. In both, GlBufferArena draws its random numbers from a fixed row, or the two would keep
 * different buffers. The Vulkan side runs without an OpenGL context, where any OpenGL call ends the process or throws.
 *
 * Class path: this folder's classes, those of hud/sodium-vulkan, vesper-hud.jar, the pinned Sodium jar, the Fabric loader, and
 * everything GpuDeviceProbe needs, plus asm and asm-tree. Exit code 0 = passed, 2 = no usable Vulkan here, 1 = failed.
 */
public final class SodiumLayerProbe{
    private SodiumLayerProbe(){}

    private static final String SODIUM="net.caffeinemc.mods.sodium.", LAYER="vesper.engine.sodiumvk.",
            DEVICE="net/caffeinemc/mods/sodium/client/gl/device/RenderDevice", ARENA="net/caffeinemc/mods/sodium/client/gl/arena/GlBufferArena";
    private static final java.util.Set<String> CLOCKED=java.util.Set.of("net/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion",
            "net/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer");

    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("ok   "+what);
    }

    /** Its own copy of Sodium and of the classes that build on it; everything else is shared. */
    static final class Copy extends ClassLoader{
        private final boolean vulkan, clock;
        int changes;
        Copy(boolean vulkan){this(vulkan,false);}
        /** clock: regions and Sodium's renderer take the time from TerrainScenario, so that it is the same on both sides. */
        Copy(boolean vulkan,boolean clock){
            super(SodiumLayerProbe.class.getClassLoader());
            this.vulkan=vulkan;
            this.clock=clock;
        }
        @Override protected Class<?> loadClass(String name,boolean resolve) throws ClassNotFoundException{
            if(!name.startsWith(SODIUM)&&!name.startsWith(LAYER))return super.loadClass(name,resolve);
            synchronized(getClassLoadingLock(name)){
                Class<?> c=findLoadedClass(name);
                if(c!=null)return c;
                String path=name.replace('.','/');
                try(InputStream in=getParent().getResourceAsStream(path+".class")){
                    if(in==null)throw new ClassNotFoundException(name);
                    byte[] b=in.readAllBytes();
                    if(path.equals(ARENA)||vulkan&&path.equals(DEVICE)||clock&&CLOCKED.contains(path))b=changed(b);
                    return defineClass(name,b,0,b.length);
                }catch(java.io.IOException e){
                    throw new ClassNotFoundException(name,e);
                }
            }
        }
        private byte[] changed(byte[] b){
            ClassNode n=new ClassNode();
            new ClassReader(b).accept(n,0);
            for(MethodNode m:n.methods)for(AbstractInsnNode i:m.instructions.toArray()){
                if(!(i instanceof MethodInsnNode c))continue;
                if(n.name.equals(ARENA)&&c.owner.equals("java/lang/Math")&&c.name.equals("random")){
                    c.owner=LAYER.replace('.','/')+"RegionScenario";
                    changes++;
                }else if(CLOCKED.contains(n.name)&&c.owner.equals("java/lang/System")&&c.name.equals("currentTimeMillis")){
                    c.owner=LAYER.replace('.','/')+"TerrainScenario";
                    c.name="now";
                    changes++;
                }else if(clock&&n.name.endsWith("/DefaultChunkRenderer")&&c.getOpcode()==Opcodes.INVOKESPECIAL&&c.name.equals("begin")){
                    // super.begin asks the running game for its textures; TerrainScenario's own begin can only be reached by an ordinary call.
                    c.setOpcode(Opcodes.INVOKEVIRTUAL);
                    c.owner=n.name;
                    changes++;
                }else if(n.name.equals(DEVICE)&&m.name.equals("<clinit>")&&c.name.equals("<init>")){
                    AbstractInsnNode dup=c.getPrevious(), made=dup.getPrevious();
                    if(dup.getOpcode()!=Opcodes.DUP||!(made instanceof TypeInsnNode t)||t.getOpcode()!=Opcodes.NEW)throw new IllegalStateException("RenderDevice makes its device in another way");
                    m.instructions.remove(made);
                    m.instructions.remove(dup);
                    m.instructions.set(c,new MethodInsnNode(Opcodes.INVOKESTATIC,LAYER.replace('.','/')+"SodiumDevice","instance","()L"+DEVICE+";",false));
                    changes++;
                }
            }
            ClassWriter w=new ClassWriter(0);
            n.accept(w);
            return w.toByteArray();
        }
        @SuppressWarnings("unchecked")
        Map<String,String> run(Runnable frame,boolean mapped,boolean fault) throws Exception{
            return (Map<String,String>)call("RegionScenario","run",new Class<?>[]{Runnable.class,boolean.class,boolean.class},frame,mapped,fault);
        }
        Object call(String cls,String method,Class<?>[] types,Object... args) throws Exception{
            try{
                return loadClass(LAYER+cls).getMethod(method,types).invoke(null,args);
            }catch(InvocationTargetException e){
                if(e.getCause() instanceof Error x)throw x;
                throw e.getCause() instanceof Exception x?x:e;
            }
        }
    }

    static String sodiumVersion() throws Exception{
        for(var urls=SodiumLayerProbe.class.getClassLoader().getResources("fabric.mod.json");urls.hasMoreElements();)try(InputStream in=urls.nextElement().openStream()){
            var json=com.google.gson.JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("id").getAsString().equals("sodium"))return json.get("version").getAsString();
        }
        return null;
    }

    private static void compare(String what,Map<String,String> gl,Map<String,String> vulkan){
        int wrong=0;
        for(String k:gl.keySet())if(!gl.get(k).equals(vulkan.get(k))){
            wrong++;
            System.out.println("DIFF "+k+"\n       OpenGL "+gl.get(k)+"\n       Vulkan "+vulkan.get(k));
        }
        for(var e:gl.entrySet())if(e.getKey().endsWith("work"))System.out.println("     "+e.getKey()+": "+e.getValue());
        check(wrong==0&&gl.keySet().equals(vulkan.keySet()),what+": "+gl.size()+" results compared, "+wrong+" differ");
    }

    /** Hidden, with an OpenGL 3.3 context as the game's. */
    static long window(){
        if(!GLFW.glfwInit())throw new IllegalStateException("glfwInit failed");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT,GLFW.GLFW_TRUE);
        long window=GLFW.glfwCreateWindow(64,64,"Vesper Sodium layer probe",0,0);
        if(window==0)throw new IllegalStateException("no OpenGL window");
        return window;
    }

    public static void main(String[] args) throws Exception{
        boolean validation=List.of(args).contains("validation");
        long window=window();
        int exit=0;
        try{
            String version=sodiumVersion();
            System.out.println("Sodium "+version);
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println("OpenGL: "+GL11C.glGetString(GL11C.GL_RENDERER)+", "+GL11C.glGetString(GL11C.GL_VERSION));
            Copy plain=new Copy(false);
            Runnable flush=GL11C::glFlush;
            Map<String,String> glSimple=plain.run(flush,false,false), glMapped=plain.run(flush,true,false);
            check(GL11C.glGetError()==GL11C.GL_NO_ERROR,"Sodium's own device ran without an OpenGL error");
            check(plain.changes==1,"one place of Sodium was changed in memory for OpenGL (Math.random)");
            // From here on there is no OpenGL on this thread.
            GL.setCapabilities(null);
            GLFW.glfwMakeContextCurrent(0);
            VulkanGpu.Opened opened=VulkanGpu.open(validation);
            if(opened.device()==null){
                System.out.println("no Vulkan device: "+opened.refusal());
                exit=2;
            }else try(VulkanGpu gpu=opened.device()){
                System.out.println("Vulkan: "+gpu.getImplementationInformation()+", "+gpu.describe());
                Copy ours=new Copy(true);
                Class<?>[] open={VulkanGpu.class,String.class};
                for(String other:new String[]{"0.8.13+mc1.21.11","0.8.12+mc1.21.10","0.8.12",null}){
                    String why=null;
                    try{ours.call("SodiumDevice","open",open,gpu,other);}catch(IllegalStateException e){why=e.getMessage();}
                    check(why!=null,"refused: "+why);
                }
                ours.call("SodiumDevice","open",open,gpu,version);
                Runnable send=()->GpuProgress.send(gpu);
                Map<String,String> simple=ours.run(send,false,false), mapped=ours.run(send,true,false);
                check(ours.changes==2,"two places of Sodium were changed in memory for Vulkan (Math.random, RenderDevice's constant)");
                compare("simple staging buffer",glSimple,simple);
                compare("mapped staging buffer",glMapped,mapped);
                try(VulkanGpu doomed=VulkanGpu.open(false).device()){
                    ours.call("RegionScenario","waits",new Class<?>[]{VulkanGpu.class,VulkanGpu.class},gpu,doomed);
                }
                check(true,"a fence whose first wait runs out (pretended) waits again until the GPU is done, or reports the lost device");
                int kept=(int)ours.call("RegionScenario","kept",new Class<?>[0]);
                check(gpu.open()==kept,"nothing is left open but the "+kept+" buffers Sodium keeps to use again");
                String found=null;
                try{ours.run(send,false,true);}catch(AssertionError e){found=e.getMessage();}
                check(found!=null&&found.contains("is wrong"),"one changed byte is noticed ("+found+")");
                System.out.println("Vulkan: "+gpu.describe()+", "+gpu.open()+" buffers open after the deliberate fault");
            }
            if(exit==0)System.out.println("Vesper Sodium layer probe passed.");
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
