package startprobe;

import java.io.IOException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/** Loads the game's and Vesper's classes with the mixins applied, as Fabric does, and everything else as usual. */
final class GameLoader extends ClassLoader{
    static{registerAsParallelCapable();}
    IMixinTransformer mixins;
    GameLoader(){super("game",GameLoader.class.getClassLoader());}

    private static boolean ours(String name){
        for(String p:new String[]{"net.minecraft.","com.mojang.blaze3d.","com.mojang.math.","com.mojang.realmsclient.","vesper.","net.caffeinemc.","net.fabricmc.fabric."})if(name.startsWith(p))return true;
        return false;
    }
    @Override protected Class<?> loadClass(String name,boolean resolve) throws ClassNotFoundException{
        if(!ours(name))return super.loadClass(name,resolve);
        synchronized(getClassLoadingLock(name)){
            Class<?> c=findLoadedClass(name);
            if(c==null)try{
                byte[] b=Service.bytes(name);
                if(b==null)throw new ClassNotFoundException(name);
                if(name.equals("net.minecraft.class_1041"))b=hidden(b);
                if(name.equals("net.minecraft.server.MinecraftServer"))b=lifeless(b);
                if(name.endsWith(".MeshTaskSizeEstimator"))b=worldless(b);
                if(name.endsWith(".RenderSectionManager"))b=cut(b);
                if(CLOCKED.contains(name))b=clocked(b);
                if(mixins!=null)b=mixins.transformClassBytes(name,name,b);
                c=defineClass(name,b,0,b.length);
            }catch(IOException e){
                throw new ClassNotFoundException(name,e);
            }
            if(resolve)resolveClass(c);
            return c;
        }
    }

    /** For the start "lost", which needs a world's server that cannot save: without its static fields, which need the game's registries. */
    private static byte[] lifeless(byte[] b){
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,0);
        for(MethodNode m:c.methods)if(m.name.equals("<clinit>")){
            m.instructions.clear();
            m.tryCatchBlocks.clear();
            if(m.localVariables!=null)m.localVariables.clear();
            m.instructions.add(new InsnNode(Opcodes.RETURN));
        }
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        c.accept(w);
        return w.toByteArray();
    }

    /**
     * Not Vesper's either: SodiumRun has no world, and an estimate in Sodium asks it for one number before the chunk renderer is
     * made. That number is 63 here.
     */
    private static byte[] worldless(byte[] b){
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,0);
        int n=0;
        for(MethodNode m:c.methods)if(m.name.equals("<init>"))for(AbstractInsnNode i:m.instructions.toArray())
            if(i instanceof MethodInsnNode call&&call.name.equals("method_8615")&&call.desc.equals("()I")){
                m.instructions.insertBefore(i,new InsnNode(Opcodes.POP));
                m.instructions.set(i,new IntInsnNode(Opcodes.BIPUSH,63));
                n++;
            }
        if(n!=1)throw new IllegalStateException(n+" places that ask the world");
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        c.accept(w);
        return w.toByteArray();
    }

    /**
     * Nor this one: the constructor of Sodium's RenderSectionManager ends when it has its chunk renderer. What comes next needs all of
     * the game's registries. Before the mixins, so Vesper's change is made to what is left.
     */
    private static byte[] cut(byte[] b){
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,0);
        int n=0;
        for(MethodNode m:c.methods)if(m.name.equals("<init>"))for(AbstractInsnNode i:m.instructions.toArray())
            if(i instanceof FieldInsnNode f&&f.getOpcode()==Opcodes.PUTFIELD&&f.name.equals("chunkRenderer")){
                while(i.getNext()!=null)m.instructions.remove(i.getNext());
                m.instructions.add(new InsnNode(Opcodes.RETURN));
                m.localVariables=null;
                m.tryCatchBlocks.clear();
                n++;
                break;
            }
        if(n!=1)throw new IllegalStateException(n+" places that make the chunk renderer");
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        c.accept(w);
        return w.toByteArray();
    }

    private static final java.util.Set<String> CLOCKED=java.util.Set.of("net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion",
            "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer","vesper.engine.sodiumvk.SodiumGame");
    /** For GameTerrain, whose pictures of a fading section have to be of the same moment on OpenGL and on Vulkan: the time of all three is the probe's. */
    private static byte[] clocked(byte[] b){
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,0);
        int n=0;
        for(MethodNode m:c.methods)for(AbstractInsnNode i:m.instructions)
            if(i instanceof MethodInsnNode call&&call.owner.equals("java/lang/System")&&call.name.equals("currentTimeMillis")){
                call.owner="vesper/engine/sodiumvk/TerrainScenario";
                call.name="now";
                n++;
            }
        if(n!=1)throw new IllegalStateException(n+" places in "+c.name+" that ask for the time");
        ClassWriter w=new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }

    /** Not Vesper's change: the game's window is never shown. After glfwDefaultWindowHints: GLFW_VISIBLE = 0. */
    private static byte[] hidden(byte[] b){
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,0);
        int n=0;
        for(MethodNode m:c.methods)for(AbstractInsnNode i:m.instructions.toArray())
            if(i instanceof MethodInsnNode call&&call.name.equals("glfwDefaultWindowHints")){
                InsnList add=new InsnList();
                add.add(new LdcInsnNode(0x20004));
                add.add(new InsnNode(Opcodes.ICONST_0));
                add.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"org/lwjgl/glfw/GLFW","glfwWindowHint","(II)V",false));
                m.instructions.insert(i,add);
                n++;
            }
        if(n!=1)throw new IllegalStateException(n+" places to hide the window");
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        c.accept(w);
        return w.toByteArray();
    }
}
