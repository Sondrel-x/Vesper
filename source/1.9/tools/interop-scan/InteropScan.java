import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

/**
 * Interface-level evidence for the Sodium + VulkanMod question, read from the shipped jars (nothing is loaded or run):
 *   pair A.jar B.jar        fabric.mod.json breaks/conflicts, and every Minecraft method both jars' mixins touch
 *                           (O = @Overwrite, R = @Redirect, I = other injector), with the O/O collisions first.
 *   members X.jar regex     fields and method descriptors of matching classes.
 *   calls X.jar class method   the invocations made by one method (names and descriptors only).
 *   trace X.jar regex regex    the same for every method whose class and name match, with the mixin annotations on it.
 *   uses regex X.jar...    per jar, the classes whose code calls a method of, reads a field of, casts to or creates a class
 *                           that matches, with how often and which. Jars inside a jar are not opened, only named.
 * Needs asm and asm-tree on the classpath. Metadata is printed as text. On Windows, java replaces an argument like .* by file
 * names, also in quotes: write [^ ]+ instead.
 */
public final class InteropScan{
    private InteropScan(){}
    public static void main(String[] a) throws Exception{
        switch(a.length==0?"":a[0]){
            case "pair"->pair(a[1],a[2]);
            case "members"->members(a[1],a[2]);
            case "calls"->calls(a[1],a[2],a[3]);
            case "trace"->trace(a[1],a[2],a[3]);
            case "uses"->uses(a[1],Arrays.asList(a).subList(2,a.length));
            default->throw new IllegalArgumentException("pair A B | members JAR REGEX | calls JAR CLASS METHOD | trace JAR REGEX REGEX | uses REGEX JAR...");
        }
    }

    static List<ClassNode> classes(String jar,int flags,String regex) throws Exception{
        List<ClassNode> out=new ArrayList<>();
        try(JarFile f=new JarFile(jar)){
            for(JarEntry e:Collections.list(f.entries())){
                if(!e.getName().endsWith(".class")||regex!=null&&!e.getName().replace(".class","").matches(regex))continue;
                try(InputStream in=f.getInputStream(e)){
                    ClassNode n=new ClassNode();
                    new ClassReader(in).accept(n,flags);
                    out.add(n);
                }
            }
        }
        return out;
    }

    static void metadata(String jar) throws Exception{
        try(JarFile f=new JarFile(jar);InputStream in=f.getInputStream(f.getEntry("fabric.mod.json"))){
            String text=new String(in.readAllBytes(),StandardCharsets.UTF_8);
            System.out.println("== "+jar);
            for(String key:List.of("id","version","license","breaks","conflicts","provides","entrypoints")){
                var m=java.util.regex.Pattern.compile("\""+key+"\"\\s*:\\s*(\\{[^}]*\\}|\\[[^\\]]*\\]|\"[^\"]*\")").matcher(text);
                if(m.find())System.out.println(key+": "+m.group(1).replaceAll("\\s+"," "));
            }
        }
    }

    static Object value(AnnotationNode n,String key){
        if(n.values!=null)for(int i=0;i+1<n.values.size();i+=2)if(n.values.get(i).equals(key))return n.values.get(i+1);
        return null;
    }
    private static List<AnnotationNode> all(List<AnnotationNode> x,List<AnnotationNode> y){
        List<AnnotationNode> out=new ArrayList<>();
        if(x!=null)out.addAll(x);
        if(y!=null)out.addAll(y);
        return out;
    }

    /** target method (owner.name+desc or owner.selector) -> kinds. */
    static TreeMap<String,TreeSet<String>> touched(String jar) throws Exception{
        TreeMap<String,TreeSet<String>> out=new TreeMap<>();
        for(ClassNode c:classes(jar,ClassReader.SKIP_CODE,null)){
            List<String> targets=new ArrayList<>();
            for(AnnotationNode an:all(c.visibleAnnotations,c.invisibleAnnotations)){
                if(!an.desc.endsWith("/Mixin;"))continue;
                if(value(an,"value") instanceof List<?> l)for(Object t:l)targets.add(((org.objectweb.asm.Type)t).getInternalName());
                if(value(an,"targets") instanceof List<?> l)for(Object t:l)targets.add(t.toString().replace('.','/'));
            }
            if(targets.isEmpty())continue;
            for(MethodNode m:c.methods)for(AnnotationNode an:all(m.visibleAnnotations,m.invisibleAnnotations)){
                String kind=an.desc.substring(an.desc.lastIndexOf('/')+1,an.desc.length()-1);
                if(kind.equals("Overwrite")){
                    for(String t:targets)out.computeIfAbsent(t+"."+m.name,k->new TreeSet<>()).add("O:"+c.name.substring(c.name.lastIndexOf('/')+1));
                }else if(value(an,"method") instanceof List<?> l){
                    for(Object s:l){
                        String sel=s.toString();
                        int paren=sel.indexOf('('), owner=sel.indexOf(';');
                        if(paren>=0)sel=sel.substring(0,paren);
                        if(owner>=0&&owner<sel.length())sel=sel.substring(owner+1);
                        for(String t:targets)out.computeIfAbsent(t+"."+sel,k->new TreeSet<>())
                                .add((kind.equals("Redirect")?"R:":"I:")+c.name.substring(c.name.lastIndexOf('/')+1));
                    }
                }
            }
        }
        return out;
    }

    static void pair(String a,String b) throws Exception{
        metadata(a);
        metadata(b);
        var x=touched(a);
        var y=touched(b);
        List<String> hard=new ArrayList<>(), soft=new ArrayList<>();
        for(String k:x.keySet()){
            if(!y.containsKey(k))continue;
            boolean ox=x.get(k).stream().anyMatch(s->s.startsWith("O:")), oy=y.get(k).stream().anyMatch(s->s.startsWith("O:"));
            (ox&&oy?hard:soft).add(k+"   A="+x.get(k)+"   B="+y.get(k));
        }
        System.out.println("== both @Overwrite: "+hard.size());
        hard.forEach(System.out::println);
        System.out.println("== both touch, not both @Overwrite: "+soft.size());
        soft.forEach(System.out::println);
    }

    static void members(String jar,String regex) throws Exception{
        for(ClassNode c:classes(jar,ClassReader.SKIP_CODE,regex)){
            System.out.println("== "+c.name+" extends "+c.superName+" implements "+c.interfaces);
            for(FieldNode f:c.fields)System.out.println("  F "+Integer.toHexString(f.access)+" "+f.name+" "+f.desc+(f.value!=null?" = "+f.value:""));
            for(MethodNode m:c.methods)System.out.println("  M "+Integer.toHexString(m.access)+" "+m.name+m.desc);
        }
    }

    static void uses(String regex,List<String> jars) throws Exception{
        var wanted=java.util.regex.Pattern.compile(regex);
        for(String jar:jars){
            TreeMap<String,TreeMap<String,Integer>> found=new TreeMap<>();
            for(ClassNode c:classes(jar,ClassReader.SKIP_DEBUG,null))for(MethodNode m:c.methods)for(AbstractInsnNode i:m.instructions){
                String owner=null, what=null;
                if(i instanceof MethodInsnNode n){owner=n.owner;what=n.name;}
                else if(i instanceof FieldInsnNode n){owner=n.owner;what=n.name;}
                else if(i instanceof TypeInsnNode n){owner=n.desc;what="type";}
                if(owner==null||owner.equals(c.name)||!wanted.matcher(owner).matches())continue;
                found.computeIfAbsent(c.name,k->new TreeMap<>()).merge(owner.substring(owner.lastIndexOf('/')+1)+"."+what,1,Integer::sum);
            }
            List<String> inner=new ArrayList<>();
            try(JarFile f=new JarFile(jar)){f.stream().map(JarEntry::getName).filter(n->n.endsWith(".jar")).forEach(inner::add);}
            int total=found.values().stream().mapToInt(t->t.values().stream().mapToInt(Integer::intValue).sum()).sum();
            System.out.println("== "+jar.substring(jar.replace('\\','/').lastIndexOf('/')+1)+": "+found.size()+" classes, "+total+" uses"
                    +(inner.isEmpty()?"":", not opened: "+inner.size()+" jars inside"));
            found.forEach((k,v)->{
                String all=v.toString();
                System.out.println("  "+k+" "+(all.length()>160?all.substring(0,160)+"...":all));
            });
        }
    }

    private static String text(Object v){
        if(v instanceof AnnotationNode n)return "@"+n.desc.substring(n.desc.lastIndexOf('/')+1,n.desc.length()-1)+text(n.values);
        if(v instanceof List<?> l)return l.stream().map(InteropScan::text).toList().toString();
        return String.valueOf(v);
    }
    static void trace(String jar,String cls,String method) throws Exception{
        for(ClassNode c:classes(jar,ClassReader.SKIP_DEBUG,cls)){
            System.out.println("== "+c.name+all(c.visibleAnnotations,c.invisibleAnnotations).stream().map(n->" "+text(n)).reduce("",String::concat));
            for(MethodNode m:c.methods){
                if(!m.name.matches(method))continue;
                System.out.println(" "+m.name+m.desc);
                for(AnnotationNode n:all(m.visibleAnnotations,m.invisibleAnnotations))System.out.println("   "+text(n));
                for(AbstractInsnNode i:m.instructions)if(i instanceof MethodInsnNode n)System.out.println("   "+n.owner.substring(n.owner.lastIndexOf('/')+1)+"."+n.name+n.desc);
            }
        }
    }

    static void calls(String jar,String cls,String method) throws Exception{
        for(ClassNode c:classes(jar,0,java.util.regex.Pattern.quote(cls)))for(MethodNode m:c.methods){
            if(!m.name.equals(method))continue;
            System.out.println("== "+c.name+"."+m.name+m.desc);
            for(AbstractInsnNode i:m.instructions)if(i instanceof MethodInsnNode n)System.out.println("  "+n.owner+"."+n.name+n.desc);
        }
    }
}
