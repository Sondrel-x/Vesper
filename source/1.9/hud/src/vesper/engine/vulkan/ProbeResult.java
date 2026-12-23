package vesper.engine.vulkan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Objects;

/**
 * Outcome of one Vulkan probe. status:
 *   ok        - instance created, devices enumerated (possibly zero);
 *   no-loader - no Vulkan loader library could be opened (OpenGL only on this machine);
 *   no-driver - the loader is present but vkCreateInstance failed (no ICD / incompatible driver);
 *   failed    - the probe itself faulted (LWJGL call path missing, unexpected error).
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
