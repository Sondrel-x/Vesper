package vesper.engine.vulkan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Outcome of one Vulkan probe. status:
 *   ok        - instance created, devices enumerated (possibly zero);
 *   no-loader - no Vulkan loader library could be opened (OpenGL only on this machine);
 *   no-driver - the loader is present but vkCreateInstance failed (no ICD / incompatible driver);
 *   failed    - the probe itself faulted (LWJGL call path missing, device enumeration returned an error, unexpected
 *               error); never reported as an empty "ok" inventory.
 * The first three are valid answers; only "failed" means the probe did not work.
 */
public record ProbeResult(String status,String loader,int instanceVersion,List<GpuInfo> devices,String detail,long nanos,
                          List<String> tried){
    public static final String OK="ok", NO_LOADER="no-loader", NO_DRIVER="no-driver", FAILED="failed";

    public ProbeResult{
        Objects.requireNonNull(status);
        devices=List.copyOf(devices);
        tried=List.copyOf(tried);
        detail=Objects.requireNonNullElse(detail,"");
        loader=Objects.requireNonNullElse(loader,"");
    }
    public static ProbeResult failed(String why,long nanos,List<String> tried){
        return new ProbeResult(FAILED,"",0,List.of(),why,nanos,tried);
    }
    public boolean worked(){return !status.equals(FAILED);}

    /**
     * Outcome of a finished vkEnumeratePhysicalDevices sequence. countRes is the count query; fillRes the handle query
     * (ignored when the count was zero, since no second call is made). Any error result is FAILED, never an empty "ok"
     * inventory: a successful zero-device answer and a failed enumeration must stay distinguishable. Lives here, not in
     * VkNative, so the unit check can exercise it without loading LWJGL.
     */
    public static ProbeResult enumerated(int countRes,int count,int fillRes,List<GpuInfo> devices,String loader,
                                         int instanceVersion,long nanos,List<String> tried){
        if(countRes!=VkNative.VK_SUCCESS)
            return new ProbeResult(FAILED,loader,instanceVersion,List.of(),"vkEnumeratePhysicalDevices (count) returned "+countRes,nanos,tried);
        if(count>0&&fillRes!=VkNative.VK_SUCCESS&&fillRes!=VkNative.VK_INCOMPLETE)
            return new ProbeResult(FAILED,loader,instanceVersion,List.of(),"vkEnumeratePhysicalDevices returned "+fillRes,nanos,tried);
        return new ProbeResult(OK,loader,instanceVersion,devices,"",nanos,tried);
    }

    /**
     * Vulkan loader names for an os.name value, the override (org.lwjgl.vulkan.libname) first. macOS is tested first:
     * "darwin" contains "win", so it must never reach the Windows branch.
     */
    public static List<String> libraries(String osName,String custom){
        List<String> out=new ArrayList<>();
        if(custom!=null&&!custom.isBlank())out.add(custom);
        String os=osName==null?"":osName.toLowerCase(Locale.ROOT);
        if(os.contains("mac")||os.contains("darwin"))out.addAll(List.of("libvulkan.1.dylib","libvulkan.dylib","libMoltenVK.dylib"));
        else if(os.startsWith("windows"))out.add("vulkan-1.dll");
        else out.addAll(List.of("libvulkan.so.1","libvulkan.so"));
        return out;
    }

    public void json(JsonObject o){
        o.addProperty("status",status);
        o.addProperty("loader",loader);
        if(instanceVersion!=0)o.addProperty("instanceApi",GpuInfo.version(instanceVersion));
        if(!detail.isEmpty())o.addProperty("detail",detail);
        o.addProperty("probeMs",nanos/1e6);
        o.addProperty("devices",devices.size());
        JsonArray t=new JsonArray();
        tried.forEach(t::add);
        o.add("librariesTried",t);
        JsonArray d=new JsonArray();
        for(GpuInfo g:devices)d.add(g.json());
        o.add("deviceList",d);
    }
}
