package vesper.engine.vulkan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;

/**
 * One Vulkan physical device as the loader reported it before the window exists. Plain Java (no LWJGL), so the unit
 * check can build devices by hand. features holds only the bits that were queried: a missing key means "not queried"
 * (Vulkan 1.0/1.1 device or instance), never "unsupported".
 */
public record GpuInfo(String name,int vendorId,int deviceId,int type,int apiVersion,int driverVersion,
                      List<Heap> heaps,Map<String,Boolean> features){
    public static final int TYPE_OTHER=0, TYPE_INTEGRATED=1, TYPE_DISCRETE=2, TYPE_VIRTUAL=3, TYPE_CPU=4;
    /** Feature keys (Vulkan names). MDI = multiDrawIndirect + drawIndirectFirstInstance (+ drawIndirectCount, 1.2). */
    public static final String MULTI_DRAW_INDIRECT="multiDrawIndirect", DRAW_INDIRECT_FIRST_INSTANCE="drawIndirectFirstInstance",
            DRAW_INDIRECT_COUNT="drawIndirectCount", DESCRIPTOR_INDEXING="descriptorIndexing",
            SAMPLED_IMAGE_NON_UNIFORM="shaderSampledImageArrayNonUniformIndexing",
            PARTIALLY_BOUND="descriptorBindingPartiallyBound", VARIABLE_COUNT="descriptorBindingVariableDescriptorCount",
            RUNTIME_ARRAY="runtimeDescriptorArray", TIMELINE_SEMAPHORE="timelineSemaphore",
            BUFFER_DEVICE_ADDRESS="bufferDeviceAddress";

    public record Heap(long bytes,boolean deviceLocal){}

    public GpuInfo{
        name=Objects.requireNonNullElse(name,"");
        heaps=List.copyOf(heaps);
        features=Collections.unmodifiableMap(new LinkedHashMap<>(features));
    }

    public static String version(int v){return ((v>>>22)&0x7F)+"."+((v>>>12)&0x3FF)+"."+(v&0xFFF);}
    public static int makeVersion(int major,int minor,int patch){return (major<<22)|(minor<<12)|patch;}
    public boolean apiAtLeast(int major,int minor){
        int maj=(apiVersion>>>22)&0x7F, min=(apiVersion>>>12)&0x3FF;
        return maj>major||(maj==major&&min>=minor);
    }

    public String typeName(){return typeName(type);}
    public static String typeName(int type){
        return switch(type){
            case TYPE_INTEGRATED->"integrated";
            case TYPE_DISCRETE->"discrete";
            case TYPE_VIRTUAL->"virtual";
            case TYPE_CPU->"cpu";
            default->"other";
        };
    }

    public String vendorName(){
        return switch(vendorId){
            case 0x10DE->"NVIDIA";
            case 0x1002,0x1022->"AMD";
            case 0x8086->"Intel";
            case 0x106B->"Apple";
            case 0x13B5->"ARM";
            case 0x5143->"Qualcomm";
            case 0x1010->"Imagination";
            case 0x10005->"Mesa";
            default->"0x"+Integer.toHexString(vendorId);
        };
    }

    public long deviceLocalBytes(){
        long sum=0;
        for(Heap h:heaps)if(h.deviceLocal())sum+=h.bytes();
        return sum;
    }

    /** TRUE/FALSE when every named bit was queried, otherwise null (unknown). */
    Boolean all(String... keys){
        for(String k:keys)if(!features.containsKey(k))return null;
        for(String k:keys)if(!features.get(k))return false;
        return true;
    }
    /** Multi-draw indirect as the Vesper terrain path would use it (one indirect buffer, per-draw first instance). */
    public Boolean mdi(){return all(MULTI_DRAW_INDIRECT,DRAW_INDIRECT_FIRST_INSTANCE);}
    /** Bindless-style texture arrays: runtime-sized, partially bound, non-uniform sampled image indexing. */
    public Boolean descriptorIndexing(){return all(DESCRIPTOR_INDEXING,RUNTIME_ARRAY,PARTIALLY_BOUND,SAMPLED_IMAGE_NON_UNIFORM);}

    public JsonObject json(){
        JsonObject o=new JsonObject();
        o.addProperty("name",name);
        o.addProperty("vendor",vendorName());
        o.addProperty("vendorId","0x"+Integer.toHexString(vendorId));
        o.addProperty("deviceId","0x"+Integer.toHexString(deviceId));
        o.addProperty("type",typeName());
        o.addProperty("api",version(apiVersion));
        o.addProperty("driverVersion",Integer.toUnsignedString(driverVersion));
        o.addProperty("deviceLocalMiB",deviceLocalBytes()>>20);
        JsonArray h=new JsonArray();
        for(Heap heap:heaps){
            JsonObject e=new JsonObject();
            e.addProperty("mib",heap.bytes()>>20);
            e.addProperty("deviceLocal",heap.deviceLocal());
            h.add(e);
        }
        o.add("heaps",h);
        JsonObject f=new JsonObject();
        features.forEach(f::addProperty);
        o.add("features",f);
        o.addProperty("mdi",label(mdi()));
        o.addProperty("descriptorIndexing",label(descriptorIndexing()));
        ApiChoice.Candidate c=ApiChoice.candidate(this);
        o.addProperty("apiCandidate",c.api());
        o.addProperty("apiCandidateReason",c.reason());
        return o;
    }
    static String label(Boolean b){return b==null?"unknown":b?"yes":"no";}
}
