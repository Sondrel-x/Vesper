package vesper.hud;

import static vesper.hud.BenchmarkSetup.Action.*;

public class BenchmarkSetupTest {
    public static void main(String[] args){
        assert BenchmarkSetup.backend(true,false).equals("engine_vulkan");
        assert BenchmarkSetup.backend(false,true).equals("vulkan");
        assert BenchmarkSetup.backend(false,false).equals("opengl");
        var setup=new BenchmarkSetup(0);
        assert setup.check(1,false,true,false,false,false)==WAIT;
        assert setup.check(2,true,true,false,false,true)==LIFT;
        assert setup.check(3,true,true,false,false,false)==WAIT;
        assert setup.check(4,true,true,true,false,true)==WAIT;
        assert setup.check(5,true,false,true,false,false)==READY;
        assert setup.check(6,true,true,true,true,true)==REJECT;
        assert setup.check(15_000_000_000L,true,true,true,false,false)==REJECT;
        assert setup.check(20_000_000_000L,true,false,true,true,true)==READY;
    }
}
