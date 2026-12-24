import java.nio.file.*;
import java.util.*;

class RenderBackendTest {
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("backend");
        var engine=new Engine(dir);
        var p=new Engine.Profile(dir,"Test","FPS Boost",Engine.MC,"Fabric");
        var custom=new Engine.Profile(dir,"Custom","Custom",Engine.MC,"Fabric");
        Files.writeString(dir.resolve("vesper.properties"),"name=Test\nkind=FPS Boost\n");
        assert RenderBackend.read(p)==RenderBackend.OPENGL;
        assert engine.chosen(p,Set.of()).stream().anyMatch(m->m.slug().equals("sodium"));
        RenderBackend.write(p,RenderBackend.VULKAN);
        assert RenderBackend.read(p)==RenderBackend.VULKAN;
        assert engine.chosen(custom,Set.of("core")).isEmpty();
        RenderBackend.write(custom,RenderBackend.OPENGL);
        var mods=engine.chosen(p,Set.of("oneclient","terrain","iris","perf-alt","perf-visual","voxy-extra"));
        var slugs=mods.stream().map(Engine.Mod::slug).toList();
        assert slugs.containsAll(List.of("vulkanmod","lithium"));
        assert Collections.disjoint(slugs,List.of("sodium","sodium-extra","sspb","iris","voxy","voxy-extra","nvidium","fastershadowmapper"));
        // Shared libraries filed under an OpenGL-side group stay: Cloth Config (voxy-extra group) is needed by MoreCulling/FastQuit.
        var fps=engine.chosen(p,Set.of("fps-defaults","krypton","optional-performance")).stream().map(Engine.Mod::slug).toList();
        assert fps.containsAll(List.of("moreculling","fastquit","9s6osm5g","sodium-relief")):fps;
        var catalog=new ArrayList<>(engine.catalog);
        catalog.add(new Engine.Mod("test","dependent","test","","","",List.of("EIa1eiMm")));
        assert RenderBackend.apply(catalog,catalog,RenderBackend.VULKAN).stream().noneMatch(m->m.slug().equals("dependent"));
        RenderBackend.write(p,RenderBackend.OPENGL);
        assert RenderBackend.read(p)==RenderBackend.OPENGL;
        System.out.println("RenderBackendTest passed");
    }
}
