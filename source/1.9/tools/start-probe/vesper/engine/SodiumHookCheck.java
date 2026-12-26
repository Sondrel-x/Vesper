package vesper.engine;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import vesper.engine.VkSodiumHooks.Place;

/**
 * vkgame's changes next to Sodium against the class files of the pinned Sodium jar: every place is found, and a place that looks only a
 * little different is left alone. The mixin library's part is imitated here; StartProbe has the real one. Part of HookCheck.
 */
final class SodiumHookCheck{
    private SodiumHookCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgame with Sodium: "+what);}
    private static final String MIXIN="net/caffeinemc/mods/sodium/mixin/", MERGED="Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final Map<Place,String> FROM=Map.of(Place.WINDOW,"workarounds/context_creation/WindowMixin",Place.CONTEXT,"workarounds/context_creation/RenderSystemMixin",
            Place.SWAP,"workarounds/context_creation/RenderSystemMixin",Place.FENCE,"core/MinecraftMixin");

    private static ClassNode read(String name) throws IOException{
        try(InputStream in=SodiumHookCheck.class.getClassLoader().getResourceAsStream(name+".class")){
            if(in==null)return null;
            ClassNode c=new ClassNode();
            new ClassReader(in).accept(c,0);
            return c;
        }
    }
    /** The class as our plugin gets it. mixin: whose the handler is, null = not noted. */
    private static ClassNode merged(Place p,String mixin) throws IOException{
        if(p.handler==null)return read(p.type);
        ClassNode c=new ClassNode();
        c.name=p.type;
        MethodNode m=read(MIXIN+FROM.get(p)).methods.stream().filter(x->x.name.equals(p.handler)).findFirst().orElseThrow();
        m.name="handler$zab000$sodium$"+p.handler;
        m.visibleAnnotations=null;
        if(mixin!=null){
            AnnotationNode a=new AnnotationNode(MERGED);
            a.values=List.of("mixin",mixin,"priority",1000);
            m.visibleAnnotations=List.of(a);
        }
        c.methods.add(m);
        return c;
    }
    private static final String SODIUMS="net.caffeinemc.mods.sodium.mixin.Any";

    private static MethodNode with(Place p,ClassNode c){
        for(MethodNode m:c.methods)for(AbstractInsnNode i:m.instructions)if(i instanceof MethodInsnNode n&&(n.owner+"."+n.name).equals(p.call))return m;
        throw new AssertionError("no "+p.call+" in "+c.name);
    }
    private static int size(ClassNode c){return c.methods.stream().mapToInt(m->m.instructions.size()).sum();}
    private static void leftAlone(Place p,String mixin,String what,Consumer<ClassNode> change) throws IOException{
        ClassNode c=merged(p,mixin);
        change.accept(c);
        int before=size(c);
        check(VkSodiumHooks.edit(p.by,c).isEmpty()&&size(c)==before,p+" is changed although "+what);
    }

    static void run() throws IOException{
        if(read(Place.DEVICE.type)==null){
            System.out.println("SKIP the places in Sodium: its jar is not on the class path");
            return;
        }
        VkGame game=new VkGame(true);
        Set<Place> all=EnumSet.noneOf(Place.class);
        int refused=0;
        for(Place p:Place.values()){
            ClassNode c=merged(p,SODIUMS);
            Set<Place> done=VkSodiumHooks.edit(p.by,c);
            check(done.equals(Set.of(p)),p+" is not as expected: "+done);
            all.addAll(done);
            check(VkSodiumHooks.edit("ShaderMixin",merged(p,SODIUMS)).isEmpty(),p+" is changed for another mixin of ours");
            check(game.missingHooks().contains("Sodium's "+p.name().toLowerCase()),p+" counts before it is there");
            game.applied(VkGame.PACKAGE+p.by,merged(p,SODIUMS));
            check(!game.missingHooks().contains("Sodium's "+p.name().toLowerCase()),p+" does not count");

            leftAlone(p,SODIUMS,"its class is another one",x->x.name="a/Other");
            leftAlone(p,SODIUMS,"it calls something else",x->{for(AbstractInsnNode i:with(p,x).instructions)if(i instanceof MethodInsnNode n&&(n.owner+"."+n.name).equals(p.call))n.owner="a/Other";});
            leftAlone(p,SODIUMS,"it makes the call twice",x->{
                MethodNode m=with(p,x);
                AbstractInsnNode call=null;
                for(AbstractInsnNode i:m.instructions)if(i instanceof MethodInsnNode n&&(n.owner+"."+n.name).equals(p.call))call=i;
                m.instructions.insert(call,call.clone(Map.of()));
            });
            refused+=3;
            if(p.handler!=null){
                leftAlone(p,null,"nobody knows whose it is",x->{});
                leftAlone(p,"some.other.mod.Mixin","it is another mod's",x->{});
                refused+=2;
            }
        }
        // The two that are matched instruction by instruction.
        leftAlone(Place.DEVICE,SODIUMS,"more happens there",x->with(Place.DEVICE,x).instructions.insert(new InsnNode(Opcodes.NOP)));
        leftAlone(Place.CHUNKS,SODIUMS,"it is made from something else",x->{
            for(AbstractInsnNode i:with(Place.CHUNKS,x).instructions)if(i instanceof FieldInsnNode f&&f.name.equals("COMPACT")){with(Place.CHUNKS,x).instructions.set(i,new InsnNode(Opcodes.ACONST_NULL));return;}
        });
        check(all.equals(EnumSet.allOf(Place.class)),"places "+all);
        check(!game.missingHooks().contains("vesperWindow")&&!game.missingHooks().contains("Sodium"),"the window's hook is in Sodium's place: "+game.missingHooks());
        System.out.println(all.size()+" places in Sodium "+VkSodium.VERSION+" fit, "+(refused+2)+" that differ are left alone");
    }
}
