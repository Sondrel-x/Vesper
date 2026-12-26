package vesper.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.*;

/**
 * vkgame next to Sodium: the places where Sodium needs an OpenGL context, changed so that they do without one while Vulkan draws
 * the game (VULKAN-BACKEND.md, "The hooks for Sodium").
 *
 * A mixin cannot change what another mod's mixin does. But when the last mixin of a class has been applied, all of them are
 * ordinary methods of that class, and our config plugin is handed the class (postApply). So the change is made there, for the
 * game's classes by way of vkgame's own mixins, and for three classes of Sodium by way of mixins that are empty otherwise.
 *
 * Every change asks at run time whether Vulkan draws. With OpenGL Sodium's code runs as it was. A place that does not look
 * exactly as expected is left alone and not reported, and then VkGame refuses Vulkan. Works on class files alone: loads nothing
 * of Sodium or the game, and holds none of Sodium's code.
 */
final class VkSodiumHooks{
    private VkSodiumHooks(){}

    private static final String SODIUM="net/caffeinemc/mods/sodium/", CLIENT=SODIUM+"client/", RENDER_DEVICE=CLIENT+"gl/device/RenderDevice",
            CHUNK=CLIENT+"render/chunk/", GAME="vesper/engine/VkGame", HOST="vesper/engine/VkGameHost", OURS="vesper/engine/VkSodium",
            MERGED="Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    /** From the class file format. The build has only the tree part of the ASM library, whose names for these are in the other one. */
    private static final class Opcodes{
        static final int ALOAD=25, POP=87, DUP=89, IFEQ=153, GOTO=167, ARETURN=176, RETURN=177, GETSTATIC=178, PUTSTATIC=179, PUTFIELD=181,
                INVOKESTATIC=184, NEW=187, CHECKCAST=192, IFNULL=198, F_SAME=3;
    }

    /**
     * by: the mixin of ours that brings the class here. type: that class. handler: Sodium's method in it, for those that come from
     * a mixin of Sodium's. call: what makes the method need OpenGL.
     */
    enum Place{
        /** Sodium wraps the creation of the window and wins against vkgame's own hook there. */
        WINDOW("WindowMixin","net/minecraft/class_1041","wrapGlfwCreateWindow","org/lwjgl/glfw/GLFW.glfwCreateWindow"),
        /** Asks the new context for its driver, then for workarounds that need it. */
        CONTEXT("DeviceMixin","com/mojang/blaze3d/systems/RenderSystem","postContextReady",CLIENT+"compatibility/environment/GlContextInfo.create"),
        /** Looks after every frame whether the context is still the same one. */
        SWAP("DeviceMixin","com/mojang/blaze3d/systems/RenderSystem","preSwapBuffers","org/lwjgl/opengl/WGL.wglGetCurrentContext"),
        /** The frame limiter's fence. What it waits for is only ever what was made here. */
        FENCE("ClientMixin","net/minecraft/class_310","postRender","org/lwjgl/opengl/GL32C.glFenceSync"),
        /** The constant with Sodium's device. */
        DEVICE("SodiumDeviceMixin",RENDER_DEVICE,null,CLIENT+"gl/device/GLRenderDevice.<init>"),
        CHUNKS("SodiumChunksMixin",CHUNK+"RenderSectionManager",null,CHUNK+"DefaultChunkRenderer.<init>"),
        /** Whether the setting "no error context" can be used. */
        SETTINGS("SodiumSettingsMixin",CLIENT+"gui/SodiumConfigBuilder",null,"org/lwjgl/opengl/GL.getCapabilities");

        final String by, type, handler, call;
        Place(String by,String type,String handler,String call){this.by=by;this.type=type;this.handler=handler;this.call=call;}
        /** Our mixins that do nothing but bring a class of Sodium here. */
        static final List<String> ANCHORS=Arrays.stream(values()).filter(p->p.type.startsWith(SODIUM)).map(p->p.by).toList();
    }

    /** Changes the class our mixin `by` was applied to; returns the places that were as expected and are changed now. */
    static Set<Place> edit(String by,ClassNode c){
        Set<Place> done=EnumSet.noneOf(Place.class);
        for(Place p:Place.values())if(p.by.equals(by)&&p.type.equals(c.name)&&change(p,c))done.add(p);
        return done;
    }
    private static boolean change(Place p,ClassNode c){
        // The one method with that call. For a handler: Sodium's, whatever number the mixin library has put into its name.
        MethodNode m=null;
        for(MethodNode x:c.methods){
            if(calls(x,p.call).isEmpty()||p.handler!=null&&!(x.name.endsWith("$"+p.handler)&&fromSodium(x)))continue;
            if(m!=null)return false;
            m=x;
        }
        if(m==null)return false;
        List<MethodInsnNode> calls=calls(m,p.call);
        if(calls.size()!=1)return false;
        MethodInsnNode call=calls.getFirst();
        return switch(p){
            case WINDOW->window(call);
            case CONTEXT,SWAP,FENCE->m.desc.endsWith(")V")&&leave(m,new InsnNode(Opcodes.RETURN));
            case SETTINGS->m.desc.endsWith(")Ljava/lang/Boolean;")&&leave(m,new FieldInsnNode(Opcodes.GETSTATIC,"java/lang/Boolean","FALSE","Ljava/lang/Boolean;"),new InsnNode(Opcodes.ARETURN));
            case DEVICE->m.name.equals("<clinit>")&&device(m,call);
            case CHUNKS->m.name.equals("<init>")&&chunks(m,call);
        };
    }

    private static List<MethodInsnNode> calls(MethodNode m,String what){
        List<MethodInsnNode> out=new ArrayList<>();
        for(AbstractInsnNode i:m.instructions)if(i instanceof MethodInsnNode c&&(c.owner+"."+c.name).equals(what))out.add(c);
        return out;
    }
    /** The mixin library notes on every method it has merged which mixin it is from. */
    private static boolean fromSodium(MethodNode m){
        if(m.visibleAnnotations!=null)for(AnnotationNode a:m.visibleAnnotations)
            if(a.desc.equals(MERGED)&&a.values!=null)for(int i=0;i+1<a.values.size();i+=2)
                if(a.values.get(i).equals("mixin"))return a.values.get(i+1).toString().startsWith("net.caffeinemc.mods.sodium.");
        return false;
    }

    // ---------------------------------------------------------------- the changes

    /** What vkgame's own hook does, at the call it could not get. The window for OpenGL is made in there too. */
    private static boolean window(MethodInsnNode call){
        if(call.getOpcode()!=Opcodes.INVOKESTATIC||!call.desc.equals("(IILjava/lang/CharSequence;JJ)J"))return false;
        call.owner=HOST;
        call.name="window";
        return true;
    }
    /** if(Vulkan draws)return ...; in front of everything else. */
    private static boolean leave(MethodNode m,AbstractInsnNode... with){
        LabelNode go=new LabelNode();
        InsnList add=new InsnList();
        add.add(new MethodInsnNode(Opcodes.INVOKESTATIC,GAME,"drawing","()Z",false));
        add.add(new JumpInsnNode(Opcodes.IFEQ,go));
        for(AbstractInsnNode i:with)add.add(i);
        add.add(go);
        // The mixin library works the frames out anew; another writer may keep them.
        add.add(new FrameNode(Opcodes.F_SAME,0,null,0,null));
        m.instructions.insert(add);
        return true;
    }

    private static AbstractInsnNode next(AbstractInsnNode i){
        do i=i==null?null:i.getNext();while(i!=null&&i.getOpcode()<0);
        return i;
    }
    private static AbstractInsnNode previous(AbstractInsnNode i){
        do i=i==null?null:i.getPrevious();while(i!=null&&i.getOpcode()<0);
        return i;
    }
    private static boolean op(AbstractInsnNode i,int opcode){return i!=null&&i.getOpcode()==opcode;}
    private static boolean puts(AbstractInsnNode i,int opcode,String owner,String name,String type){
        return op(i,opcode)&&i instanceof FieldInsnNode f&&f.owner.equals(owner)&&f.name.equals(name)&&f.desc.equals("L"+type+";");
    }

    /** Nothing in there but the constant: INSTANCE = Vulkan's device if Vulkan draws, else what it was. */
    private static boolean device(MethodNode m,MethodInsnNode made){
        AbstractInsnNode dup=previous(made), start=previous(dup), put=next(made), end=next(put);
        if(!op(dup,Opcodes.DUP)||!op(start,Opcodes.NEW)||previous(start)!=null||!puts(put,Opcodes.PUTSTATIC,RENDER_DEVICE,"INSTANCE",RENDER_DEVICE)
                ||!op(end,Opcodes.RETURN)||next(end)!=null)return false;
        LabelNode theirs=new LabelNode(), done=new LabelNode();
        m.instructions.insertBefore(start,ours("device",RENDER_DEVICE,theirs,done));
        m.instructions.insertBefore(put,done);
        return true;
    }
    /** this.chunkRenderer = Vesper's if Vulkan draws, else what it was. Theirs is not even made then: it is all OpenGL. */
    private static boolean chunks(MethodNode m,MethodInsnNode made){
        AbstractInsnNode format=previous(made), device=previous(format), dup=previous(device), start=previous(dup), self=previous(start), put=next(made);
        if(!op(format,Opcodes.GETSTATIC)||!puts(device,Opcodes.GETSTATIC,RENDER_DEVICE,"INSTANCE",RENDER_DEVICE)||!op(dup,Opcodes.DUP)||!op(start,Opcodes.NEW)
                ||!(self instanceof VarInsnNode v&&v.getOpcode()==Opcodes.ALOAD&&v.var==0)||!puts(put,Opcodes.PUTFIELD,CHUNK+"RenderSectionManager","chunkRenderer",CHUNK+"ChunkRenderer"))return false;
        LabelNode theirs=new LabelNode(), done=new LabelNode();
        m.instructions.insertBefore(start,ours("chunkRenderer",CHUNK+"ChunkRenderer",theirs,done));
        m.instructions.insertBefore(put,done);
        return true;
    }
    /** x = VkSodium.name(); if(x!=null){push (type)x; goto done;} theirs: */
    private static InsnList ours(String name,String type,LabelNode theirs,LabelNode done){
        InsnList add=new InsnList();
        add.add(new MethodInsnNode(Opcodes.INVOKESTATIC,OURS,name,"()Ljava/lang/Object;",false));
        add.add(new InsnNode(Opcodes.DUP));
        add.add(new JumpInsnNode(Opcodes.IFNULL,theirs));
        add.add(new TypeInsnNode(Opcodes.CHECKCAST,type));
        add.add(new JumpInsnNode(Opcodes.GOTO,done));
        add.add(theirs);
        add.add(new InsnNode(Opcodes.POP));
        return add;
    }
}
