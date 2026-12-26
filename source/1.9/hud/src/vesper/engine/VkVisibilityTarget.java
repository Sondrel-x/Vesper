package vesper.engine;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Pre-apply check of VulkanMod's SectionGraph, run from EngineMixinPlugin.shouldApplyMixin before the probe's
 * injector is selected. Reads the raw class file (no class is loaded or initialised, no ASM needed) and lists its
 * methods and fields, so the report carries what javap would show for the installed VulkanMod build. The injector is
 * selected only when SectionGraph has exactly one instance method named update returning void: the mixin's
 * descriptor-free {@code @Inject(method="update")} with a bare CallbackInfo is then valid, and anything else is a
 * clean skip reported as "hook unavailable" instead of an InvalidInjectionException at startup.
 */
final class VkVisibilityTarget {
    private VkVisibilityTarget() {}
    static final int ACC_STATIC=0x0008;

    /** One field or method of a class file: access flags, name, JVM descriptor. */
    record Member(int access,String name,String desc) {
        boolean isStatic() { return (access&ACC_STATIC)!=0; }
        String label() { return name+desc+(isStatic()?" static":""); }
    }
    record Shape(String name,List<Member> fields,List<Member> methods) {}

    /** EngineMixinPlugin entry point: false skips the mixin. Never throws. */
    static boolean ready(String target,String mixin) {
        if(!VkVisibilityProbe.GRAPH_MIXIN.equals(mixin))return true;
        try {
            // Mixin can query both pseudo targets. Never let a missing legacy class
            // overwrite the primary scan or instrument both graphs.
            if(VkVisibilityProbe.LEGACY_TARGET.equals(target)
                    && (VkVisibilityProbe.LIVE.targetReady||read(VkVisibilityProbe.TARGET)!=null))return false;
            byte[] bytes=read(target);
            if(bytes==null)return VkVisibilityProbe.LIVE.scanFailed(target+" not installed (class file not found)");
            return VkVisibilityProbe.LIVE.scanned(parse(bytes));
        } catch(IOException|RuntimeException|LinkageError e) {
            return VkVisibilityProbe.LIVE.scanFailed("cannot read "+target+": "+e);
        }
    }

    /** The untransformed class file, or null when it is not installed. */
    static byte[] read(String target) throws IOException {
        String path=target.replace('.','/')+".class";
        List<ClassLoader> loaders=new ArrayList<>();
        loaders.add(Thread.currentThread().getContextClassLoader());
        loaders.add(VkVisibilityTarget.class.getClassLoader());
        loaders.add(ClassLoader.getSystemClassLoader());
        for(ClassLoader loader:loaders) {
            if(loader==null)continue;
            try(InputStream in=loader.getResourceAsStream(path)) {
                if(in!=null)return in.readAllBytes();
            }
        }
        return null;
    }

    /** Problem with the shape for the probe's injector, or null when it can be applied. */
    static String problem(Shape shape) {
        List<Member> updates=shape.methods().stream().filter(m->m.name().equals("update")).toList();
        if(updates.isEmpty())return "no update method";
        if(updates.size()>1)return updates.size()+" update overloads";
        Member update=updates.get(0);
        if(update.isStatic())return "update is static";
        if(!update.desc().endsWith(")V"))return "update returns "+update.desc().substring(update.desc().indexOf(')')+1);
        return null;
    }

    /** Every text constant (JVMS 4.4), which includes the owners, names and descriptors of all calls in the class. */
    static java.util.Set<String> constants(byte[] bytes) throws IOException {
        java.util.Set<String> out=new java.util.HashSet<>();
        for(String s:pool(new DataInputStream(new ByteArrayInputStream(bytes))).utf())if(s!=null)out.add(s);
        return out;
    }

    private record Pool(String[] utf,int[] classNames) {}
    /** Header and constant pool. Leaves the stream at the class access flags. */
    private static Pool pool(DataInputStream in) throws IOException {
        if(in.readInt()!=0xCAFEBABE)throw new IOException("not a class file");
        in.readUnsignedShort();
        in.readUnsignedShort();
        int count=in.readUnsignedShort();
        String[] utf=new String[count];
        int[] classNames=new int[count];
        for(int i=1;i<count;i++) {
            int tag=in.readUnsignedByte();
            switch(tag) {
                case 1 -> utf[i]=in.readUTF();
                case 3,4 -> in.readInt();
                case 5,6 -> { in.readLong(); i++; }
                case 7 -> classNames[i]=in.readUnsignedShort();
                case 8,16,19,20 -> in.readUnsignedShort();
                case 9,10,11,12,17,18 -> in.readInt();
                case 15 -> { in.readUnsignedByte(); in.readUnsignedShort(); }
                default -> throw new IOException("constant pool tag "+tag+" at "+i);
            }
        }
        return new Pool(utf,classNames);
    }

    /** Minimal class-file reader (JVMS 4.1): constant pool, then field and method names and descriptors. */
    static Shape parse(byte[] bytes) throws IOException {
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));
        Pool pool=pool(in);
        String[] utf=pool.utf();
        int[] classNames=pool.classNames();
        int count=utf.length;
        in.readUnsignedShort();
        int self=in.readUnsignedShort();
        in.readUnsignedShort();
        int interfaces=in.readUnsignedShort();
        for(int i=0;i<interfaces;i++)in.readUnsignedShort();
        List<Member> fields=members(in,utf), methods=members(in,utf);
        String name=self>0&&self<count&&classNames[self]>0?utf[classNames[self]]:"?";
        return new Shape(name==null?"?":name.replace('/','.'),List.copyOf(fields),List.copyOf(methods));
    }

    private static List<Member> members(DataInputStream in,String[] utf) throws IOException {
        int n=in.readUnsignedShort();
        List<Member> out=new ArrayList<>(n);
        for(int i=0;i<n;i++) {
            int access=in.readUnsignedShort(), name=in.readUnsignedShort(), desc=in.readUnsignedShort();
            int attributes=in.readUnsignedShort();
            for(int a=0;a<attributes;a++) {
                in.readUnsignedShort();
                long length=Integer.toUnsignedLong(in.readInt());
                if(in.skipBytes((int)length)!=length)throw new IOException("truncated attribute");
            }
            if(name>=utf.length||desc>=utf.length||utf[name]==null||utf[desc]==null)throw new IOException("bad member index");
            out.add(new Member(access,utf[name],utf[desc]));
        }
        return out;
    }
}
