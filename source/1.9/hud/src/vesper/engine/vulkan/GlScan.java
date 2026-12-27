package vesper.engine.vulkan;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds mods that call OpenGL themselves, before the window opens. Without an OpenGL context such a call ends the process, so
 * one of them means OpenGL. Looks only at the names a class file refers to (its constant pool): nothing is loaded or run.
 *
 * Counts: a call or field of LWJGL's OpenGL classes or of the game's OpenGL state, a GLFW call that needs a context, and any
 * mention of the game's OpenGL backend, mixins into it included. Constants such as GL_TRIANGLES leave no trace in a class file and
 * do not count. A call that is never reached counts all the same. What cannot be read counts as found.
 *
 * Not seen: calls through reflection or native libraries.
 */
public final class GlScan{
    private GlScan(){}

    /** The game's OpenGL backend in 1.21.11: device, encoder, pass, textures, buffers, samplers, programs, uniforms and their helpers. */
    static final Set<String> BACKEND=Set.of("class_284","class_1008","class_5944","class_10141","class_10859","class_10860","class_10861","class_10865","class_10866",
            "class_10867","class_10868","class_10869","class_10874","class_11266","class_11270","class_11391","class_12134","class_12224");
    static final Set<String> CONTEXT=Set.of("glfwMakeContextCurrent","glfwGetCurrentContext","glfwSwapBuffers","glfwSwapInterval",
            "glfwExtensionSupported","glfwGetProcAddress");
    static final String GAME="net/minecraft/", LWJGL="org/lwjgl/opengl/", STATE="com/mojang/blaze3d/opengl/", GLFW="org/lwjgl/glfw/GLFW";

    /** sources: a name for the player, and the folders or jars of a mod. One entry for each that calls OpenGL: "name (class: what)". */
    public static List<String> find(Map<String,List<Path>> sources){
        List<String> out=new ArrayList<>();
        sources.forEach((name,roots)->{
            for(Path root:roots)try{
                String found=first(root);
                if(found==null)continue;
                out.add(name+" ("+found+")");
                return;
            }catch(IOException|RuntimeException e){
                out.add(name+" (cannot be read: "+e+")");
                return;
            }
        });
        return out;
    }
    private static String first(Path root) throws IOException{
        if(Files.isDirectory(root))return in(root);
        // A local jar only needs read access. Mounting it can fail on close on Windows.
        if(root.getFileSystem()==FileSystems.getDefault()){
            try(var zip=new java.util.zip.ZipFile(root.toFile())){
                for(var entry:zip.stream().filter(e->!e.isDirectory()&&e.getName().endsWith(".class"))
                        .sorted(java.util.Comparator.comparing(java.util.zip.ZipEntry::getName)).toList()){
                    try(var in=zip.getInputStream(entry)){
                        String use=use(in.readAllBytes());
                        if(use!=null)return entry.getName().replace('\\','/').replace(".class","")+": "+use;
                    }
                }
                return null;
            }
        }
        try(FileSystem zip=FileSystems.newFileSystem(root)){
            for(Path r:zip.getRootDirectories()){
                String found=in(r);
                if(found!=null)return found;
            }
            return null;
        }
    }
    private static String in(Path root) throws IOException{
        try(Stream<Path> all=Files.walk(root)){
            for(Path p:(Iterable<Path>)all.filter(f->f.toString().endsWith(".class")&&Files.isRegularFile(f)).sorted()::iterator){
                String use=use(Files.readAllBytes(p));
                if(use!=null)return root.relativize(p).toString().replace('\\','/').replace(".class","")+": "+use;
            }
            return null;
        }catch(UncheckedIOException e){
            throw e.getCause();
        }
    }

    /** The first thing in a class file that needs OpenGL; null = nothing. */
    static String use(byte[] file) throws IOException{
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(file));
        if(in.readInt()!=0xCAFEBABE)throw new IOException("not a class file");
        in.readInt();
        int n=in.readUnsignedShort();
        String[] text=new String[n];
        int[] tag=new int[n], a=new int[n], b=new int[n];
        for(int i=1;i<n;i++){
            switch(tag[i]=in.readUnsignedByte()){
                case 1->text[i]=in.readUTF();
                case 3,4->in.readInt();
                case 5,6->{in.readLong();i++;}                                          // takes two places
                case 7,8,16,19,20->a[i]=in.readUnsignedShort();
                case 9,10,11,12,17,18->{a[i]=in.readUnsignedShort();b[i]=in.readUnsignedShort();}
                case 15->{in.readUnsignedByte();in.readUnsignedShort();}
                default->throw new IOException("unknown constant "+tag[i]);
            }
        }
        for(int i=1;i<n;i++){
            if(tag[i]==9||tag[i]==10||tag[i]==11){
                String owner=text[a[a[i]]], name=text[a[b[i]]];
                if(owner.startsWith(LWJGL)||owner.startsWith(STATE)||owner.equals(GLFW)&&CONTEXT.contains(name))
                    return owner.substring(owner.lastIndexOf('/')+1)+"."+name;
            }else if(tag[i]==7&&backend(text[a[i]].replaceAll("^\\[*L?|;$","")))return "the game's OpenGL backend, "+text[a[i]];
            else if(tag[i]==1&&text[i].length()<80){
                // A mixin names its target as Lname; or, in `targets`, with dots.
                String t=text[i];
                if(t.startsWith("L")&&t.endsWith(";")&&(backend(t.substring(1,t.length()-1))||t.startsWith("L"+STATE))
                        ||backend(t.replace('.','/'))||t.startsWith("com.mojang.blaze3d.opengl."))return "the game's OpenGL backend, "+t;
            }
        }
        return null;
    }
    static boolean backend(String name){
        if(!name.startsWith(GAME))return false;
        int inner=name.indexOf('$');
        return BACKEND.contains(name.substring(GAME.length(),inner<0?name.length():inner));
    }
}
