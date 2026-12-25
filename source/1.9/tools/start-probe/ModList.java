import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import vesper.engine.vulkan.GlScan;
import vesper.engine.vulkan.ShaderScan;

/**
 * Which mods of a folder vkgame would refuse, and why: the two scans it runs before the window opens, on every jar and the jars
 * inside it, as Fabric loads them. Reads file names and the names in class files. Essential is not opened: vkgame refuses it unseen.
 *
 *   java -cp <engine classes>;<libs> ModList <folder>
 */
public final class ModList{
    private ModList(){}

    public static void main(String[] args) throws Exception{
        Map<String,List<Path>> jars=new TreeMap<>();
        try(DirectoryStream<Path> all=Files.newDirectoryStream(Path.of(args[0]),"*.jar")){
            for(Path p:all)if(!p.getFileName().toString().toLowerCase().startsWith("essential"))add(jars,"",p,0);
        }
        long start=System.nanoTime();
        List<String> gl=GlScan.find(jars);
        long between=System.nanoTime();
        List<String> shaders=ShaderScan.find(jars);
        System.out.println(jars.size()+" jars, those inside others included");
        System.out.println("== call OpenGL: "+gl.size()+" ("+(between-start)/1_000_000+" ms for all)");
        gl.forEach(s->System.out.println("  "+s));
        System.out.println("== bring shaders: "+shaders.size()+" ("+(System.nanoTime()-between)/1_000_000+" ms for all)");
        shaders.forEach(s->System.out.println("  "+s));
    }

    private static void add(Map<String,List<Path>> jars,String outer,Path jar,int depth) throws Exception{
        String name=outer+jar.getFileName();
        jars.put(name,List.of(jar));
        if(depth==3)return;
        FileSystem zip=FileSystems.newFileSystem(jar);   // stays open: the scans read the jars inside
        try(Stream<Path> inside=Files.walk(zip.getPath("/"))){
            for(Path p:inside.filter(f->f.toString().endsWith(".jar")).toList())add(jars,name+" > ",p,depth+1);
        }
    }
}
