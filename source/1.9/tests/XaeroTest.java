import java.util.zip.*;
import java.nio.file.*;
import java.io.*;
class XaeroTest {
 static byte[] jar(String id,String version,byte[] nested)throws Exception{
    var b=new ByteArrayOutputStream();
    try(var z=new ZipOutputStream(b)){
       z.putNextEntry(new ZipEntry("fabric.mod.json"));
       z.write(("{\"schemaVersion\":1,\"id\":\""+id+"\",\"version\":\""+version+"\""+(nested==null?"":",\"jars\":[{\"file\":\"lib.jar\"}]")+"}").getBytes());
       if(nested!=null){z.putNextEntry(new ZipEntry("lib.jar"));z.write(nested);}
    }
    return b.toByteArray();
 }
 public static void main(String[]args)throws Exception{
    var dir=Files.createTempDirectory("xaero");
    var e=new Engine(dir);
    var p=new Engine.Profile(dir,"Test","FPS Boost",Engine.MC,"Fabric");
    Files.writeString(dir.resolve("vesper.properties"),"name=Test\nkind=FPS Boost\nrenderBackend=vulkan\n");
    var mods=Files.createDirectories(p.game().resolve("mods"));
    var v=mods.resolve("v.jar");var m=mods.resolve("map.jar");
    Files.write(v,jar("vulkanmod","0.6.8+1.21.11",null));
    RenderBackend.neverBoth(p);
    Files.write(m,jar("xaerominimap","26.6.2",jar("xaerolib","1.8.6",null)));
    RenderBackend.neverBoth(p);
    var map=jar("xaerominimap","26.6.2",jar("xaerolib","1.8.5",null));
    Files.write(m,map);
    assert RenderBackend.clash(p).maps();
    try{RenderBackend.neverBoth(p);throw new AssertionError();}catch(IOException ex){assert ex.getMessage().contains("XaeroLib");}
    try{RenderBackend.settle(e,p,x->null);throw new AssertionError();}catch(IOException ex){assert ex.getMessage().contains("cancelled");}
    assert Files.exists(v)&&RenderBackend.read(p)==RenderBackend.VULKAN;
    Files.writeString(Content.stateFile(p),"mods/map.jar=disabled\n");
    RenderBackend.neverBoth(p);
    try{RenderBackend.neverBoth(p,true);throw new AssertionError();}catch(IOException ex){assert ex.getMessage().contains("XaeroLib");}
    Files.delete(Content.stateFile(p));
    assert RenderBackend.settle(e,p,x->RenderBackend.OPENGL);
    assert RenderBackend.read(p)==RenderBackend.OPENGL && !Files.exists(v);
    assert java.util.Arrays.equals(map,Files.readAllBytes(m));
    RenderBackend.neverBoth(p);
    System.out.println("XaeroTest passed");
 }
}
