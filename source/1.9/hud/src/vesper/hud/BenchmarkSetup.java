package vesper.hud;

/** One setup budget per test player, independent of warm-up restarts. */
final class BenchmarkSetup {
    static String backend(boolean engineVulkan,boolean vulkanMod){
        return engineVulkan?"engine_vulkan":vulkanMod?"vulkan":"opengl";
    }

    enum Action { READY, WAIT, LIFT, REJECT }
    private final long began;
    private boolean retried;

    BenchmarkSetup(long now){began=now;}

    Action check(long now, boolean creativeReady, boolean wet, boolean lifted,
                 boolean measuring, boolean settling){
        if(creativeReady&&!wet)return Action.READY;
        if(measuring||now-began>=15_000_000_000L)return Action.REJECT;
        if(!creativeReady)return settling?Action.REJECT:Action.WAIT;
        // A dry first tick can precede a fall into water. Allow one late lift.
        if(!lifted&&!retried){
            retried=true;
            return Action.LIFT;
        }
        return Action.WAIT;
    }
}
