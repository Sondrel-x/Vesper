import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

public final class Patch {
    static final String PREFIX="vesper/cosmetics/";
    static final String[] MIXINS={"WearMixin","TickMixin","TabMixin"};
    static final String FIX="vesper-wardrobe-hotfix-v1";
    static final String STABLE="4ba922dcdbdb02d9b7b75b4606b17c5aa39e115948f916784b24ec541521042fc9d9ff9b6c21030e848ede2061328974c7d0919a262b7042824bd5f45873fd3b";

    static Map<String,byte[]> unzip(byte[] bytes)throws IOException {
        var map=new LinkedHashMap<String,byte[]>();
        try(var in=new ZipInputStream(new ByteArrayInputStream(bytes))){
            for(ZipEntry e;(e=in.getNextEntry())!=null;) if(!e.isDirectory()) map.put(e.getName(),in.readAllBytes());
        }
        return map;
    }
    static byte[] zip(Map<String,byte[]> files)throws IOException{
        var out=new ByteArrayOutputStream();
        try(var z=new ZipOutputStream(out)){
            for(var entry:files.entrySet()){
                var e=new ZipEntry(entry.getKey());z.putNextEntry(e);z.write(entry.getValue());z.closeEntry();
            }
        }
        return out.toByteArray();
    }
    static byte[] launcher(byte[] exe)throws IOException{
        ByteBuffer b=ByteBuffer.wrap(exe).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=exe.length-22;i>=0;i--){
            if(b.getInt(i)!=0x06054b50)continue;
            long start=(long)i-b.getInt(i+12)-b.getInt(i+16);
            if(start<0||start>=i||b.getInt((int)start)!=0x04034b50)continue;
            byte[] candidate=Arrays.copyOfRange(exe,(int)start,i+22);
            var files=unzip(candidate);
            if(files.containsKey("LauncherWardrobe.class")&&files.containsKey("sonder-hud.jar"))return candidate;
        }
        throw new IOException("Choose the folder containing the integrated Vesper Wardrobe Preview.");
    }
    static byte[] required(Map<String,byte[]> map,String name)throws IOException{
        var value=map.get(name);if(value==null)throw new IOException("Missing "+name);return value;
    }
    static byte[] relocate(byte[] source){
        ClassReader reader=new ClassReader(source);ClassWriter out=new ClassWriter(0);
        var mapper=new Remapper(){
            @Override public String map(String name){
                for(String mixin:MIXINS)if(name.equals(PREFIX+mixin))return PREFIX+"mixin/"+mixin;
                return name;
            }
        };
        reader.accept(new ClassRemapper(out,mapper),0);return out.toByteArray();
    }
    // Once injected, the hook runs as a method of a Minecraft class.
    static int exported(int flags){return (flags&~(Opcodes.ACC_PRIVATE|Opcodes.ACC_PROTECTED))|Opcodes.ACC_PUBLIC;}
    static final Map<String,String> NAMES=Map.of("Aurora Halo","Aurora Tiara","Ember Halo","Cinder Horns","Twin Stars","Dusk Ears");
    static byte[] expose(byte[] bytes){
        var in=new ClassReader(bytes);var out=new ClassWriter(0);
        in.accept(new ClassVisitor(Opcodes.ASM9,out){
            @Override public void visit(int v,int a,String n,String s,String p,String[] i){super.visit(v,exported(a),n,s,p,i);}
            @Override public MethodVisitor visitMethod(int a,String n,String d,String s,String[] ex){
                boolean hook=Set.of("tick","styleFor","slot","badge").contains(n);
                var dest=super.visitMethod(hook?exported(a):a,n,d,s,ex);
                return new MethodVisitor(Opcodes.ASM9,dest){
                    @Override public void visitLdcInsn(Object value){
                        if(value instanceof String text){
                            if(n.equals("halos") && text.equals("Headwear")) value="legacy-particles";
                            else value=NAMES.getOrDefault(text,text);
                        }
                        super.visitLdcInsn(value);
                    }
                };
            }
            @Override public FieldVisitor visitField(int a,String n,String d,String s,Object v){
                return super.visitField(n.equals("textures")?exported(a):a,n,d,s,v);
            }
        },0);return out.toByteArray();
    }
    static byte[] acceptPrevious(byte[] engine,String previous){
        var in=new ClassReader(engine);var out=new ClassWriter(ClassWriter.COMPUTE_MAXS);var count=new int[1];
        in.accept(new ClassVisitor(Opcodes.ASM9,out){
            @Override public MethodVisitor visitMethod(int a,String n,String d,String s,String[] ex){
                var dest=super.visitMethod(a,n,d,s,ex);if(!n.equals("installHud"))return dest;
                return new MethodVisitor(Opcodes.ASM9,dest){
                    boolean sawStable;
                    @Override public void visitLdcInsn(Object v){sawStable=STABLE.equals(v);super.visitLdcInsn(v);}
                    @Override public void visitMethodInsn(int op,String owner,String method,String desc,boolean itf){
                        if(sawStable&&owner.equals("java/lang/String")&&method.equals("equals")&&desc.equals("(Ljava/lang/Object;)Z")){
                            // stack: known-stable, installed. Preserve both operands and OR the results.
                            super.visitInsn(Opcodes.DUP);super.visitLdcInsn(previous);super.visitInsn(Opcodes.SWAP);
                            super.visitMethodInsn(op,owner,method,desc,itf);
                            super.visitInsn(Opcodes.DUP_X2);super.visitInsn(Opcodes.POP);
                            super.visitMethodInsn(op,owner,method,desc,itf);super.visitInsn(Opcodes.IOR);count[0]++;
                        }else super.visitMethodInsn(op,owner,method,desc,itf);
                        sawStable=false;
                    }
                };
            }
        },0);
        if(count[0]!=1)throw new IllegalArgumentException("Unsupported launcher upgrade logic.");
        return out.toByteArray();
    }
    static String hash(byte[] data,String alg)throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance(alg).digest(data));
    }
    static byte[] update(byte[] old,Path art)throws Exception{
        var app=unzip(old);if(app.containsKey(FIX))return old;
        var original=required(app,"sonder-hud.jar");var hud=unzip(original);
        String cfg=new String(required(hud,"vesper-wardrobe.mixins.json"),java.nio.charset.StandardCharsets.UTF_8);
        if(!cfg.matches("(?s).*\"package\"\\s*:\\s*\"vesper\\.cosmetics\".*"))throw new IOException("Unrecognized wardrobe component.");
        for(String m:MIXINS){String key=PREFIX+m+".class";hud.put(PREFIX+"mixin/"+m+".class",relocate(required(hud,key)));hud.remove(key);}
        for(String helper:new String[]{"Wardrobe","Closet"}){
            String key=PREFIX+helper+".class";hud.put(key,expose(required(hud,key)));
        }
        hud.put("vesper-wardrobe.mixins.json",cfg.replace("\"WearMixin\"", "\"WearMixin\",\"HeadwearMixin\"").replace("\"vesper.cosmetics\"","\"vesper.cosmetics.mixin\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for(var entry:unzip(Files.readAllBytes(art)).entrySet()){
            String path=entry.getKey();
            if(!(path.startsWith("assets/vesper/") || path.equals(PREFIX+"mixin/HeadwearMixin.class") || path.equals("vesper/render/Models.class")))continue;
            hud.put(path,entry.getValue());
            if(path.contains("/sprites/wardrobe/"))app.put("wardrobe-icons/"+path.substring(path.lastIndexOf('/')+1),entry.getValue());
        }
        if(app.containsKey("wardrobe.tsv")){
            String catalog=new String(app.get("wardrobe.tsv"),java.nio.charset.StandardCharsets.UTF_8);
            for(var name:NAMES.entrySet()) catalog=catalog.replace("\t"+name.getKey()+"\t","\t"+name.getValue()+"\t");
            app.put("wardrobe.tsv",catalog.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        app.put("Engine.class",acceptPrevious(required(app,"Engine.class"),hash(original,"SHA-512")));
        app.put("sonder-hud.jar",zip(hud));app.put(FIX,new byte[]{1});return zip(app);
    }
    public static void main(String[] args)throws Exception{
        byte[] fixed=update(launcher(Files.readAllBytes(Path.of(args[0]))),Path.of(args[2]));
        // Append the complete verified launcher archive to a fresh native Vesper entry point.
        try(var out=Files.newOutputStream(Path.of(args[3]))){
            Files.copy(Path.of(args[1]),out);out.write(fixed);
            out.write(MessageDigest.getInstance("SHA-256").digest(fixed));
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(fixed.length).array());
        }
    }
}