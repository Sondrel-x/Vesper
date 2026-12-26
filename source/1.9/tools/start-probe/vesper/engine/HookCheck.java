package vesper.engine;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.*;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import vesper.engine.vulkan.GameUse;

/**
 * vkgame's hooks, read from the compiled mixins, against the game's own classes: every target, call, signature and field. Then
 * the two things in the game they count on: a post effect may be null, and nothing outside the OpenGL backend uses OpenGL except
 * at the hooked places. Reads class files; loads nothing of the game. Needs asm, asm-tree and the mapped game jar.
 *
 * With the pinned Sodium jar on the class path also the places in Sodium (SodiumHookCheck).
 *
 *   java -cp <engine classes>;<this>;<asm>;<libs>;<mapped.jar>[;<sodium.jar>] vesper.engine.HookCheck
 */
public final class HookCheck{
    private HookCheck(){}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError("vkgame: "+what);}

    public static void main(String[] args) throws IOException{
        landing();
        Set<VkGame.Hook> found=new HashSet<>();
        for(String mixin:new TreeSet<>(VkGame.HOOKS.stream().map(VkGame.Hook::mixin).toList()))mixin(mixin,found);
        check(found.equals(Set.copyOf(VkGame.HOOKS)),"hooks in the mixins "+found);
        System.out.println(VkGame.HOOKS.size()+" hooks fit the game's classes");
        SodiumHookCheck.run();
        rest();
        own();
    }

    /**
     * Vesper's own classes that use OpenGL, each with the reason why it does not run while vkgame draws. A new one has to be looked at:
     * its module belongs into VkGame.NEED_OPENGL, or it does not run with Vulkan.
     */
    private static final Map<String,String> OWN=Map.ofEntries(
        Map.entry("VesperTerrain",VesperTerrainPlan.ID),Map.entry("VesperTerrainMdiGl",VesperTerrainPlan.ID),Map.entry("VesperHiz",VesperHizCull.ID),
        Map.entry("VkTerrainGame",VkTerrain.ID),Map.entry("vulkan/GlCompose",VkTerrain.ID),Map.entry("vulkan/GlRead",VkTerrain.ID),
        Map.entry("vulkan/GlShare",VkTerrain.ID),Map.entry("vulkan/GlViewport",VkTerrain.ID),
        Map.entry("vulkan/GpuScene",VkGpu.ID),
        Map.entry("VkGameHost","asks for the device first"),Map.entry("mixin/vkgame/WindowMixin","names the call it replaces"),Map.entry("mixin/vkgame/DeviceMixin","names the call it replaces"),
        Map.entry("vulkan/GlScan","names only"),Map.entry("vulkan/WindowCheck","names only"));

    private static void own() throws IOException{
        java.nio.file.Path root;
        try{
            root=java.nio.file.Path.of(VkGame.class.getProtectionDomain().getCodeSource().getLocation().toURI()).resolve("vesper/engine");
        }catch(java.net.URISyntaxException e){
            throw new IOException(e);
        }
        check(java.nio.file.Files.isDirectory(root),"the engine's classes are not a folder: "+root);
        Map<String,String> found=new TreeMap<>();
        try(var all=java.nio.file.Files.walk(root)){
            for(var p:all.filter(f->f.toString().endsWith(".class")).toList()){
                String name=root.relativize(p).toString().replace('\\','/').replaceAll("(\\$.*)?\\.class$","");
                // Developer tools with a main of their own.
                if(name.endsWith("Probe")&&name.startsWith("vulkan/"))continue;
                String use=GameUse.use(java.nio.file.Files.readAllBytes(p));
                if(use!=null)found.putIfAbsent(name,use);
            }
        }
        System.out.println("Vesper's own classes with OpenGL: "+found);
        for(var e:found.entrySet())check(OWN.containsKey(e.getKey()),"unknown use of OpenGL in Vesper itself: "+e);
        for(var e:OWN.entrySet())if(Modules.module(e.getValue()).isPresent())check(VkGame.NEED_OPENGL.contains(e.getValue()),e.getKey()+" runs with "+e.getValue()+", which vkgame allows");
    }

    // ---------------------------------------------------------------- does a hook count as landed

    private static ClassNode target(String method,String call){
        ClassNode c=new ClassNode();
        c.name="a/Target";
        MethodNode m=new MethodNode(0,method,"()V",null,null);
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"a/Target",call,"()V",false));
        c.methods.add(m);
        return c;
    }
    private static void landing(){
        var g=new VkGame();
        check(g.missingHooks().split(", ").length==VkGame.HOOKS.size(),"nothing landed yet");
        for(var h:VkGame.HOOKS){
            String name=h.mixin()+"."+h.handler();
            check(VkGame.calls(target(h.method(),"redirect$zab000$vesperhud$"+h.handler()),h)&&!VkGame.calls(target("other",h.handler()),h)
                    &&!VkGame.calls(target(h.method(),"redirect$zab000$other$"+h.handler()+"2"),h),"a handler counts only where it belongs: "+h);
            check(g.missingHooks().contains(name),"missing "+h);
            g.applied("vesper.engine.mixin.vkgpu."+h.mixin(),target(h.method(),h.handler()));
            check(g.missingHooks().contains(name),"another module's mixin "+h);
            g.applied(VkGame.PACKAGE+h.mixin(),target(h.method(),h.handler()));
            check(g.missingHooks()==null||!List.of(g.missingHooks().split(", ")).contains(name),"landed "+h);
        }
        check(g.missingHooks()==null,"all landed");

        // Without the hook that decides, the report gives that as the reason instead of waiting for the window.
        String mixin=VkGame.PACKAGE+VkGame.WINDOW.mixin();
        var taken=new VkGame();
        taken.applied(VkGame.PACKAGE+"DeviceMixin",target("initRenderer","vesperDevice"));
        check(reason(taken).startsWith("awaiting"),"another class says nothing about the window: "+reason(taken));
        taken.applied(mixin,target("<init>","redirect$zab000$other$window"));
        check(reason(taken).startsWith("OpenGL is used: vkgame's window hook is not in the game's window"),"a taken window hook: "+reason(taken));
        var there=new VkGame();
        there.applied(mixin,target("<init>",VkGame.WINDOW.handler()));
        check(reason(there).startsWith("awaiting"),"a window hook that is there is waited for: "+reason(there));
        check(there.past("when the game ended")&&reason(there).endsWith("is there but had not been called when the game ended"),"until the game is past it: "+reason(there));
    }
    private static String reason(VkGame g){return g.snapshot(new com.google.gson.JsonObject(),new Modules.State(true,"config on")).reason();}

    // ---------------------------------------------------------------- the mixins

    private static ClassNode read(String name) throws IOException{
        try(InputStream in=HookCheck.class.getClassLoader().getResourceAsStream(name+".class")){
            check(in!=null,"no class "+name);
            ClassNode c=new ClassNode();
            new ClassReader(in).accept(c,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            return c;
        }
    }
    private static Object value(AnnotationNode a,String key){
        if(a.values!=null)for(int i=0;i+1<a.values.size();i+=2)if(a.values.get(i).equals(key))return a.values.get(i+1);
        return null;
    }
    private static List<AnnotationNode> annotations(List<AnnotationNode> x,List<AnnotationNode> y){
        List<AnnotationNode> out=new ArrayList<>();
        if(x!=null)out.addAll(x);
        if(y!=null)out.addAll(y);
        return out;
    }
    private static boolean isStatic(int access){return (access&Opcodes.ACC_STATIC)!=0;}

    private static void mixin(String mixin,Set<VkGame.Hook> found) throws IOException{
        ClassNode c=read((VkGame.PACKAGE+mixin).replace('.','/'));
        String target=null;
        for(var a:annotations(c.visibleAnnotations,c.invisibleAnnotations))
            if(a.desc.endsWith("/Mixin;")){
                target=((List<?>)value(a,"targets")).getFirst().toString().replace('.','/');
                check((Integer)value(a,"priority")<1000,mixin+" gives way to other mods");
            }
        ClassNode game=read(target);
        for(FieldNode f:c.fields){
            check(annotations(f.visibleAnnotations,f.invisibleAnnotations).stream().anyMatch(a->a.desc.endsWith("/Shadow;")),mixin+" adds a field: "+f.name);
            check(game.fields.stream().anyMatch(g->g.name.equals(f.name)&&g.desc.equals(f.desc)&&isStatic(g.access)==isStatic(f.access)&&(g.access&Opcodes.ACC_FINAL)==0),
                    target+" has no field like "+f.name+" "+f.desc);
        }
        for(MethodNode m:c.methods)for(var a:annotations(m.visibleAnnotations,m.invisibleAnnotations)){
            boolean redirect=a.desc.endsWith("/Redirect;");
            if(redirect||a.desc.endsWith("/Inject;"))found.add(hook(mixin,m,a,redirect,game));
        }
    }
    private static VkGame.Hook hook(String mixin,MethodNode m,AnnotationNode a,boolean redirect,ClassNode game){
        String where=mixin+"."+m.name, selector=((List<?>)value(a,"method")).getFirst().toString();
        MethodNode t=game.methods.stream().filter(g->(g.name+g.desc).equals(selector)).findFirst().orElse(null);
        check(t!=null,where+": "+game.name+" has no "+selector);
        check(isStatic(t.access)==isStatic(m.access),where+": static or not");
        if(redirect){
            Object at=value(a,"at");
            String call=value((AnnotationNode)(at instanceof List<?> l?l.getFirst():at),"target").toString();
            int n=0;
            for(AbstractInsnNode i:t.instructions)if(i instanceof MethodInsnNode c&&("L"+c.owner+";"+c.name+c.desc).equals(call)){
                n++;
                check(c.getOpcode()==Opcodes.INVOKESTATIC&&c.desc.equals(m.desc),where+": "+c.desc+" is replaced by "+m.desc);
            }
            check(n==1,where+": "+n+" calls of "+call+" in "+selector);
        }else{
            List<Type> args=new ArrayList<>(List.of(Type.getArgumentTypes(t.desc)));
            args.add(Type.getObjectType("org/spongepowered/asm/mixin/injection/callback/"+(Type.getReturnType(t.desc)==Type.VOID_TYPE?"CallbackInfo":"CallbackInfoReturnable")));
            check(args.equals(List.of(Type.getArgumentTypes(m.desc))),where+": takes "+m.desc+", the game's method is "+t.desc);
        }
        return new VkGame.Hook(mixin,t.name,m.name);
    }

    // ---------------------------------------------------------------- the rest of the game

    /** The game's uses of an OpenGL context outside its backend, all of them hooked. */
    private static final Set<String> OPENGL=Set.of("RenderSystem.flipFrame GLFW.glfwSwapBuffers","RenderSystem.initRenderer class_10865.",
            "RenderSystem.initRenderer class_10865.<init>","class_1041.method_4497 GLFW.glfwSwapInterval");

    private static void rest() throws IOException{
        URL url=HookCheck.class.getClassLoader().getResource("net/minecraft/class_310.class");
        check(url!=null&&url.openConnection() instanceof JarURLConnection,"the game is not a jar: "+url);
        int classes=0, effects=0;
        List<String> careless=new ArrayList<>();
        Set<String> openGl=new TreeSet<>();
        try(JarFile zip=new JarFile(new File(URI.create(((JarURLConnection)url.openConnection()).getJarFileURL().toString())))){
            for(var e:Collections.list(zip.entries())){
                if(!e.getName().endsWith(".class"))continue;
                classes++;
                ClassNode c=new ClassNode();
                try(InputStream in=zip.getInputStream(e)){new ClassReader(in).accept(c,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);}
                boolean backend=GameUse.backend(c.name);
                String here=c.name.substring(c.name.lastIndexOf('/')+1)+".";
                for(MethodNode m:c.methods)for(AbstractInsnNode i:m.instructions){
                    String use=i instanceof MethodInsnNode n?n.owner+"."+n.name:i instanceof FieldInsnNode n?n.owner+"."+n.name:i instanceof TypeInsnNode n?n.desc+".":null;
                    if(use==null)continue;
                    if(!backend&&GameUse.openGl(use))openGl.add(here+m.name+" "+use.substring(use.lastIndexOf('/')+1));
                    if(use.equals("net/minecraft/class_10151.method_62941")){
                        effects++;
                        if(!nullIsFine(i))careless.add(here+m.name);
                    }
                }
            }
        }
        System.out.println(classes+" classes of the game, "+effects+" places that load a post effect; OpenGL outside its backend: "+openGl);
        check(effects>0&&careless.isEmpty(),"no test for a post effect that cannot be loaded in "+careless);
        check(openGl.equals(OPENGL),"not only the hooked places use OpenGL");
    }
    /** The result goes into a variable, and the first thing done with the variable is a comparison with null. */
    private static boolean nullIsFine(AbstractInsnNode call){
        if(!(next(call) instanceof VarInsnNode store)||store.getOpcode()!=Opcodes.ASTORE)return false;
        AbstractInsnNode i=next(store);
        while(i!=null&&!(i instanceof VarInsnNode v&&v.var==store.var))i=next(i);
        AbstractInsnNode test=next(i);
        return i!=null&&i.getOpcode()==Opcodes.ALOAD&&test!=null&&(test.getOpcode()==Opcodes.IFNULL||test.getOpcode()==Opcodes.IFNONNULL);
    }
    private static AbstractInsnNode next(AbstractInsnNode i){
        do i=i==null?null:i.getNext();while(i!=null&&i.getOpcode()<0);
        return i;
    }
}
