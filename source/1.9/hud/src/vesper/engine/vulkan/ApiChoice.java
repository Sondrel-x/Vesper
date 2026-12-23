package vesper.engine.vulkan;

import com.google.gson.JsonObject;
import java.util.List;

/**
 * The per-GPU API choice row (AutoRules style): Vulkan on a discrete GPU that has Vulkan 1.2, multi-draw indirect and
 * descriptor indexing; OpenGL everywhere else (integrated, virtual, CPU, unknown, missing features, no Vulkan at all).
 *
 * It lives next to the probe, not in AutoRules.TABLE, because AutoRules.Facts are decided before any probe runs and the
 * TABLE holds exactly one row per module (AutoRulesCheck). The row is unverified, so the effective API is always
 * OpenGL: nothing reads the decision yet (V0 records it only). Verifying it needs laptop/desktop A/B results with a
 * Vulkan backend that does not exist yet.
 */
public final class ApiChoice{
    private ApiChoice(){}
    public static final String VULKAN="vulkan", OPENGL="opengl";
    public record Row(boolean verified,String requirement){}
    public static final Row ROW=new Row(false,"Vulkan on discrete GPU with Vulkan 1.2 + MDI + descriptor indexing, OpenGL on integrated");

    public record Candidate(String api,String reason){}
    public record Decision(String api,String candidate,String primary,String reason){
        public void json(JsonObject o){
            o.addProperty("api",api);
            o.addProperty("candidate",candidate);
            o.addProperty("primary",primary);
            o.addProperty("reason",reason);
        }
    }

    /** What the row would pick for one device; fails closed (OpenGL) on anything unknown. */
    public static Candidate candidate(GpuInfo g){
        if(g.type()!=GpuInfo.TYPE_DISCRETE)return new Candidate(OPENGL,g.typeName()+" GPU");
        if(!g.apiAtLeast(1,2))return new Candidate(OPENGL,"Vulkan "+GpuInfo.version(g.apiVersion())+" < 1.2");
        if(!Boolean.TRUE.equals(g.mdi()))return new Candidate(OPENGL,"multi-draw indirect "+GpuInfo.label(g.mdi()));
        if(!Boolean.TRUE.equals(g.descriptorIndexing()))
            return new Candidate(OPENGL,"descriptor indexing "+GpuInfo.label(g.descriptorIndexing()));
        return new Candidate(VULKAN,"discrete, Vulkan "+GpuInfo.version(g.apiVersion())+", MDI, descriptor indexing");
    }

    /**
     * Primary device: the first discrete one, else the first one. OpenGL picks its adapter on its own (Optimus,
     * PowerXpress), so this is only the Vulkan-side view of a hybrid machine.
     */
    public static Decision decide(Row row,List<GpuInfo> devices){
        String head="auto api ("+row.requirement()+"): ";
        if(devices.isEmpty())return new Decision(OPENGL,OPENGL,"",head+"no Vulkan device");
        GpuInfo primary=devices.stream().filter(g->g.type()==GpuInfo.TYPE_DISCRETE).findFirst().orElse(devices.get(0));
        Candidate c=candidate(primary);
        boolean apply=row.verified()&&c.api().equals(VULKAN);
        return new Decision(apply?VULKAN:OPENGL,c.api(),primary.name(),
                head+(row.verified()?"verified":"unverified")+", primary="+primary.name()+" ("+c.reason()+")");
    }
}
