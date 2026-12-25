import java.io.InputStream;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

/**
 * The instructions of one method around the calls of another, as opcode numbers with names and variables: enough to see whether
 * a result is tested for null. Needs asm and asm-tree.
 *
 *   java -cp <this>;<asm>;<asm-tree> Around <jar> <class> <method> <called method> [instructions after it]
 */
public final class Around{
    private Around(){}
    public static void main(String[] a) throws Exception{
        int after=a.length>4?Integer.parseInt(a[4]):14;
        ClassNode c=new ClassNode();
        try(JarFile jar=new JarFile(a[0]);InputStream in=jar.getInputStream(jar.getEntry(a[1]+".class"))){new ClassReader(in).accept(c,0);}
        for(MethodNode m:c.methods){
            if(!m.name.equals(a[2]))continue;
            System.out.println("== "+m.name+m.desc);
            int left=0;
            for(AbstractInsnNode i:m.instructions){
                if(i instanceof MethodInsnNode n&&n.name.equals(a[3])){left=after+1;System.out.println("--");}
                if(left<=0||i.getOpcode()<0&&!(i instanceof LabelNode))continue;
                left--;
                System.out.println("  "+switch(i){
                    case LabelNode l->"label "+m.instructions.indexOf(l);
                    case MethodInsnNode n->i.getOpcode()+" "+n.owner+"."+n.name+n.desc;
                    case FieldInsnNode n->i.getOpcode()+" "+n.owner+"."+n.name;
                    case VarInsnNode n->i.getOpcode()+" var "+n.var;
                    case JumpInsnNode n->i.getOpcode()+" to "+m.instructions.indexOf(n.label);
                    case TypeInsnNode n->i.getOpcode()+" "+n.desc;
                    default->String.valueOf(i.getOpcode());
                });
            }
        }
    }
}
