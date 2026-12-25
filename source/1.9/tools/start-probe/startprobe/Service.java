package startprobe;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collection;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.container.ContainerHandleVirtual;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.logging.Level;
import org.spongepowered.asm.logging.LoggerAdapterConsole;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.ReEntranceLock;

/** What the mixin library asks of its host, as small as it can be: classes come from the class path, the game's through GameLoader. */
public final class Service implements IMixinService,IClassProvider,IClassBytecodeProvider{
    private static IMixinTransformerFactory factory;
    static ClassLoader game;
    static IMixinTransformer transformer(){return factory.createTransformer();}

    private final ReEntranceLock lock=new ReEntranceLock(1);
    @Override public String getName(){return "Vesper start probe";}
    @Override public boolean isValid(){return true;}
    @Override public void prepare(){}
    @Override public MixinEnvironment.Phase getInitialPhase(){return MixinEnvironment.Phase.PREINIT;}
    @Override public void offer(IMixinInternal internal){if(internal instanceof IMixinTransformerFactory f)factory=f;}
    @Override public void init(){}
    @Override public void beginPhase(){}
    @Override public void checkEnv(Object source){}
    @Override public ReEntranceLock getReEntranceLock(){return lock;}
    @Override public IClassProvider getClassProvider(){return this;}
    @Override public IClassBytecodeProvider getBytecodeProvider(){return this;}
    @Override public ITransformerProvider getTransformerProvider(){return null;}
    @Override public IClassTracker getClassTracker(){return null;}
    @Override public IMixinAuditTrail getAuditTrail(){return null;}
    @Override public Collection<String> getPlatformAgents(){return List.of("org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault");}
    @Override public IContainerHandle getPrimaryContainer(){return new ContainerHandleVirtual(getName());}
    @Override public Collection<IContainerHandle> getMixinContainers(){return List.of();}
    @Override public InputStream getResourceAsStream(String name){return Service.class.getClassLoader().getResourceAsStream(name);}
    @Override public String getSideName(){return "CLIENT";}
    @Override public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel(){return MixinEnvironment.CompatibilityLevel.JAVA_8;}
    @Override public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel(){return MixinEnvironment.CompatibilityLevel.JAVA_21;}
    /** Warnings and errors only. */
    @Override public ILogger getLogger(String name){
        return new LoggerAdapterConsole(name){
            @Override public void log(Level level,String text,Object... args){if(level.ordinal()<=Level.WARN.ordinal())super.log(level,text,args);}
            @Override public void log(Level level,String text,Throwable t){if(level.ordinal()<=Level.WARN.ordinal())super.log(level,text,t);}
        };
    }

    @Deprecated @Override public URL[] getClassPath(){return new URL[0];}
    @Override public Class<?> findClass(String name) throws ClassNotFoundException{return findClass(name,true);}
    @Override public Class<?> findClass(String name,boolean init) throws ClassNotFoundException{return Class.forName(name,init,game);}
    @Override public Class<?> findAgentClass(String name,boolean init) throws ClassNotFoundException{return Class.forName(name,init,Service.class.getClassLoader());}

    static byte[] bytes(String name) throws IOException{
        try(InputStream in=Service.class.getClassLoader().getResourceAsStream(name.replace('.','/')+".class")){return in==null?null:in.readAllBytes();}
    }
    @Override public ClassNode getClassNode(String name) throws ClassNotFoundException,IOException{return getClassNode(name,true);}
    @Override public ClassNode getClassNode(String name,boolean transformed) throws ClassNotFoundException,IOException{return getClassNode(name,transformed,0);}
    @Override public ClassNode getClassNode(String name,boolean transformed,int flags) throws ClassNotFoundException,IOException{
        byte[] b=bytes(name);
        if(b==null)throw new ClassNotFoundException(name);
        ClassNode c=new ClassNode();
        new ClassReader(b).accept(c,flags);
        return c;
    }
}
