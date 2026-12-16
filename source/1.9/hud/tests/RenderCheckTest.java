import vesper.render.RenderCheck;
import vesper.render.RenderCheck.Input;

// Vesper Render milestone 1: the GPU check picks a path only when everything it needs is there.
class RenderCheckTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static Input gpu(String renderer,boolean mesh,boolean params){
        return new Input(renderer,"4.6.0",true,true,params,true,mesh,"0.8.12+mc1.21.11",false,false);
    }
    public static void main(String[] a){
        var rtx=RenderCheck.decide(gpu("NVIDIA GeForce RTX 3070/PCIe/SSE2",true,true));
        check(rtx.active()&&rtx.path().equals("mesh"),"RTX: mesh path "+rtx);
        var amd=RenderCheck.decide(gpu("AMD Radeon RX 7800 XT",false,true));
        check(amd.active()&&amd.path().equals("indirect"),"AMD: indirect path "+amd);
        check(!RenderCheck.decide(gpu("Intel(R) HD Graphics 4000",false,false)).active(),"old Intel: no indirect parameters");
        check(RenderCheck.decide(gpu("Intel(R) HD Graphics 4000",false,false)).reason().contains("indirect parameters"),"says what is missing");
        check(!RenderCheck.decide(gpu("llvmpipe (LLVM 17.0.6, 256 bits)",false,true)).active(),"software renderer");
        check(!RenderCheck.decide(new Input("NVIDIA RTX","4.6",true,true,true,true,true,"0.8.12",true,false)).active(),"Nvidium loaded");
        check(RenderCheck.decide(new Input("AMD Radeon RX 7800 XT","4.6",true,true,true,true,false,"0.8.12",true,false)).active(),"Nvidium off by itself without mesh shaders");
        check(!RenderCheck.decide(new Input("NVIDIA RTX","4.6",true,true,true,true,true,"0.8.12",false,true)).active(),"shader pack on");
        check(!RenderCheck.decide(new Input("NVIDIA RTX","4.6",true,true,true,true,true,"0.9.0",false,false)).active(),"other Sodium");
        check(!RenderCheck.decide(new Input("NVIDIA RTX","4.6",true,true,true,true,true,null,false,false)).active(),"no Sodium");
        check(RenderCheck.decide(new Input("NVIDIA RTX","4.6",true,true,true,true,false,"0.8.15-beta.2+mc1.21.11",false,false)).active(),"later 0.8 beta (Velocity profile)");
        check(RenderCheck.sodiumOk("0.8.12+mc1.21.11")&&RenderCheck.sodiumOk("0.8.20")&&!RenderCheck.sodiumOk("0.8.11")&&!RenderCheck.sodiumOk("0.7.3")&&!RenderCheck.sodiumOk("0.9.1")&&!RenderCheck.sodiumOk("junk")&&!RenderCheck.sodiumOk(null),"Sodium version range");
        String json=RenderCheck.json(gpu("Quote \"GPU\"",true,true),rtx,"NVIDIA");
        check(json.startsWith("{\"milestone\":1,\"status\":\"active\"")&&json.contains("\\\"GPU\\\""),json);
        System.out.println("Vesper Render GPU check verified.");
    }
}
