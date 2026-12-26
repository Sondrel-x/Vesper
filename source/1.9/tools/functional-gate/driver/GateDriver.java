package vesper.gatedriver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.class_1934;
import net.minecraft.class_2338;
import net.minecraft.class_310;
import net.minecraft.class_318;
import net.minecraft.class_5218;

/**
 * Test only, never shipped: collect.py compiles this into the isolated gate folder. It builds small scenes in the
 * copied world, saves one screenshot per scene and closes the game. Functional evidence only, no timings.
 *
 * -Dvesper.gate.shots=a,b   scenes to capture (empty on the restart)
 * -Dvesper.gate.change=true change and save the selected settings after the captures
 * -Dvesper.gate.fail=text   simulate a vesperterrain failure once the module is drawing, with pictures of one view
 *                           before it, of the frame it happens in and five seconds later (before, failed, after),
 *                           and first one of the bare background in the same direction (background)
 */
public final class GateDriver {
    private GateDriver() {}
    private static final String PLAYER="VesperLocalTest", SAVE="vesper-local-test";
    private static final List<String> SHOTS=split(System.getProperty("vesper.gate.shots",""));
    private static final boolean CHANGE=Boolean.getBoolean("vesper.gate.change");
    private static final String FAIL=System.getProperty("vesper.gate.fail","");
    private static final int FLOOR=200, SPACING=24;
    /** Blocks end at 320. From here all of them are far past the render distance, straight down too: only background. */
    private static final int ABOVE_ALL=4000;
    private static final long SECOND=1_000_000_000L;

    private enum Phase { JOIN, SETUP, SCENE, SETTLE, SHOOT, SAVING, VIDEO, SETTINGS, BACKGROUND, DESCEND, VIEW, BEFORE, INJECT,
        FALLBACK, AFTER, RECOVER, PROBE, DONE }
    private static Phase phase=Phase.JOIN;
    private static long since;
    private static int scene, x, z;
    private static GateAim aim;
    private static final JsonObject result=new JsonObject();
    private static final JsonArray saved=new JsonArray();

    // Server commands: written by the client thread, drained by the integrated server's thread.
    private static final ArrayDeque<String> commands=new ArrayDeque<>();
    private static boolean serverBusy;
    private static volatile String commandError;
    private static volatile boolean shotSaved, injected;
    private static boolean armed, steady; // render thread

    private static List<String> split(String s) { return s.isBlank()?List.of():List.of(s.split(",")); }

    public static void tick(class_310 mc) {
        if (phase==Phase.DONE) return;
        try { step(mc); }
        catch (Exception | LinkageError e) { stop(mc,e.toString()); }
    }

    /** End of a drawn frame: holds the scene's view against mouse input and takes the picture. */
    public static void frame(class_310 mc) {
        switch (phase) {
            case SETTLE, SHOOT, BACKGROUND, VIEW, BEFORE, INJECT, FALLBACK, AFTER -> {}
            default -> { return; }
        }
        try {
            var p=mc.field_1724;
            if (p==null) return;
            // The failure happened while this very frame was drawn. arm() made sure the view was right.
            if (phase==Phase.INJECT&&injected) {
                capture(mc,"failed");
                next(Phase.FALLBACK);
            }
            steady=aim.steady(System.nanoTime(),p.method_23317(),p.method_23318(),p.method_23321(),p.method_36454(),p.method_36455());
            if (aim.turned(p.method_36454(),p.method_36455())) {
                p.method_36456(aim.yaw);
                p.method_36457(aim.pitch);
            }
            synchronized (commands) { if (!commands.isEmpty()) return; }
            if (!steady) return;
            if (phase==Phase.BACKGROUND) {
                if (System.nanoTime()-since<2*SECOND) return; // the first frames up here may still show the old place
                capture(mc,"background");
                next(Phase.DESCEND);
            }
            else if (phase==Phase.BEFORE) { capture(mc,"before"); next(Phase.INJECT); }
            else if (phase==Phase.AFTER) { capture(mc,"after"); next(Phase.RECOVER); }
            else if (phase==Phase.SHOOT) {
                String name=SHOTS.get(scene);
                if (name.equals("particles")&&(System.nanoTime()-since)<SECOND) return;
                capture(mc,name);
                next(Phase.SAVING);
            }
        } catch (RuntimeException | LinkageError e) { stop(mc,e.toString()); }
    }
    private static void capture(class_310 mc, String name) {
        shotSaved=false;
        class_318.method_22690(mc.field_1697,"gate-"+name+".png",mc.method_1522(),1,message->shotSaved=true);
        saved.add(name);
    }

    private static void step(class_310 mc) throws Exception {
        long now=System.nanoTime();
        if (since==0) {
            since=now;
            result.addProperty("joined",false);
            result.addProperty("worldReady",false);
            result.addProperty("loadedSettings",settings(mc)); // as read from disk, before anything here changes them
        }
        double waited=(now-since)/(double)SECOND;
        if (phase==Phase.JOIN) {
            if (mc.field_1687==null||mc.field_1724==null||mc.field_1755!=null) {
                if (waited>90) stop(mc,"world not joined");
                return;
            }
            if (!isolated(mc)) { stop(mc,"not the isolated test world"); return; }
            result.addProperty("joined",true);
            System.out.println("Vesper gate: joined the isolated test world");
            // The saved position is part of the world copy, so every step gets the same camera.
            x=(int)Math.floor(mc.field_1724.method_23317());
            z=(int)Math.floor(mc.field_1724.method_23321());
            result.addProperty("origin",x+","+z);
            run(mc,"gamemode creative "+PLAYER,"gamerule minecraft:spawn_mobs false","gamerule minecraft:advance_time false",
                    "gamerule minecraft:advance_weather false","gamerule minecraft:random_tick_speed 0",
                    "time set noon","weather clear","fill "+box(-2,FLOOR,-2,2,FLOOR,2)+" smooth_stone",
                    "tp "+PLAYER+" "+at(0,FLOOR+1,0)+" 0 0");
            next(Phase.SETUP);
            return;
        }
        if (mc.field_1687==null||mc.field_1724==null||!mc.field_1724.method_5805()) { stop(mc,"left the world"); return; }
        if (busy()) {
            if (waited>25) stop(mc,"command did not run: "+commandError);
            return;
        }
        switch (phase) {
            case SETUP -> {
                if (waited<8) return; // first chunks
                if (mc.field_1761.method_2920()!=class_1934.field_9220) { stop(mc,"player is not in creative mode"); return; }
                next(SHOTS.isEmpty()?Phase.VIDEO:Phase.SCENE);
            }
            case SCENE -> {
                String name=SHOTS.get(scene);
                mc.field_1690.field_1842=!name.equals("hud"); // the HUD scene is the only one with the interface
                run(mc,build(name));
                boolean far=name.equals("far-terrain");
                aim=new GateAim(x+0.5,FLOOR+1,z+stage(name)*SPACING+0.5,far?90:0,far?25:0); // where build() teleports to
                next(Phase.SETTLE);
            }
            case SETTLE -> {
                // Far terrain is the last scene and gets longer, so distant chunks are there in every step.
                double least=SHOTS.get(scene).equals("far-terrain")?12:3;
                if (waited<least||!mc.field_1769.method_3281()&&waited<least+3) return;
                // Particles live about three seconds, so they start only once their stage is on screen.
                if (SHOTS.get(scene).equals("particles")) run(mc,
                        "particle minecraft:end_rod "+at(0,FLOOR+3,4*SPACING+6)+" 2 1 1 0 200 force "+PLAYER,
                        "particle minecraft:campfire_cosy_smoke "+at(-3,FLOOR+2,4*SPACING+6)+" 0.5 0.5 0.5 0 40 force "+PLAYER);
                next(Phase.SHOOT);
            }
            case SHOOT -> { // frame() takes the picture
                if (waited>15) stop(mc,SHOTS.get(scene)+": the view never held still, leave mouse and keyboard alone");
            }
            case SAVING -> {
                if (!shotSaved) { if (waited>15) stop(mc,"screenshot not saved"); return; }
                if (++scene<SHOTS.size()) next(Phase.SCENE);
                else next(Phase.VIDEO);
            }
            case VIDEO -> {
                if (Boolean.getBoolean("vesper.gate.video")) {
                    Class<?> video=Class.forName("vesper.engine.settings.VideoScreen");
                    video.getMethod("open",net.minecraft.class_437.class).invoke(null,(Object)null);
                    if (!video.isInstance(mc.field_1755)) throw new IllegalStateException("video settings failed to open");
                    mc.method_1507(null);
                }
                next(Phase.SETTINGS);
            }
            case SETTINGS -> {
                mc.field_1690.field_1842=false;
                if (CHANGE) {
                    mc.field_1690.method_42448().method_41748(!mc.field_1690.method_42448().method_41753());
                    mc.field_1690.method_42443().method_41748(!mc.field_1690.method_42443().method_41753());
                    mc.field_1690.method_1640();
                    result.addProperty("savedSettings",settings(mc));
                }
                if (FAIL.isEmpty()) { next(Phase.RECOVER); return; }
                // First the background alone, in the direction of the view below: Gate.ps1 must not guess its colour from
                // a view whose top edge may be terrain. A spectator floats, so nothing has to be built up there.
                mc.field_1690.field_1842=true;
                // Keep the moon behind the west-facing camera for all four pictures.
                run(mc,"time set 10000","gamemode spectator "+PLAYER,"tp "+PLAYER+" "+at(-SPACING,ABOVE_ALL,0)+" 90 55");
                aim=new GateAim(x-SPACING+0.5,ABOVE_ALL,z+0.5,90,55);
                next(Phase.BACKGROUND);
            }
            case BACKGROUND -> { // frame() takes the picture
                if (waited>15) stop(mc,"the background view never held still, leave mouse and keyboard alone");
            }
            case DESCEND -> {
                if (!shotSaved) { if (waited>15) stop(mc,"screenshot not saved"); return; }
                // Down onto the natural terrain, away from the platform: the far-terrain scene shows mostly platform,
                // where a lost region would hardly be seen. A barrier is invisible. Survival in between ends the flight.
                run(mc,"setblock "+block(-SPACING,FLOOR,0)+" barrier","gamemode survival "+PLAYER,"gamemode creative "+PLAYER,
                        "tp "+PLAYER+" "+at(-SPACING,FLOOR+1,0)+" 90 55");
                aim=new GateAim(x-SPACING+0.5,FLOOR+1,z+0.5,90,55);
                next(Phase.VIEW);
            }
            case VIEW -> { // like far-terrain: distant chunks must be there before the first picture
                if (waited>=12&&(mc.field_1769.method_3281()||waited>=15)) next(Phase.BEFORE);
            }
            case BEFORE, AFTER -> { // frame() takes the picture
                if (waited>15) stop(mc,"the view around the failure never held still, leave mouse and keyboard alone");
            }
            case INJECT -> { // frame() takes the picture of the failing frame
                if (!armed) {
                    if (!shotSaved) { if (waited>15) stop(mc,"screenshot not saved"); return; }
                    arm();
                    armed=true;
                    next(Phase.INJECT);
                } else if (waited>25) stop(mc,"vesperterrain drew no region in a steady view, nothing to interrupt");
            }
            case FALLBACK -> { // keep playing on the fallback
                if (waited<5) return;
                if (shotSaved) next(Phase.AFTER);
                else if (waited>15) stop(mc,"screenshot not saved");
            }
            case RECOVER -> {
                if (!FAIL.isEmpty()&&!shotSaved) { if (waited>15) stop(mc,"screenshot not saved"); return; }
                run(mc,"setblock "+block(0,FLOOR+3,3)+" gold_block");
                next(Phase.PROBE);
            }
            case PROBE -> {
                // Playable: the server ran a command and the change reached the client's world.
                var there=mc.field_1687.method_8320(new class_2338(x,FLOOR+3,z+3));
                if (there.toString().contains("gold_block")) {
                    result.addProperty("worldReady",true);
                    stop(mc,null);
                } else if (waited>10) stop(mc,"world change did not reach the client");
            }
            default -> {}
        }
    }

    private static void next(Phase p) { phase=p; since=System.nanoTime(); }

    // ---- scenes: one stage each, seen from its near end looking along +Z ----
    private static int stage(String name) {
        return switch (name) { case "opaque","hud" -> 1; case "water-glass" -> 2; case "leaves" -> 3; case "particles" -> 4;
            case "entities" -> 5; case "far-terrain" -> 0; default -> throw new IllegalArgumentException("unknown scene "+name); };
    }
    private static String[] build(String name) {
        int s=stage(name), o=s*SPACING;
        var out=new ArrayList<String>();
        if (s==0) return new String[]{"tp "+PLAYER+" "+at(0,FLOOR+1,0)+" 90 25"};
        out.add("tp "+PLAYER+" "+at(0,FLOOR+1,o)+" 0 0");
        if (!name.equals("hud")) { // the HUD scene reuses the opaque stage
            out.add("fill "+box(-8,FLOOR,o-1,8,FLOOR,o+10)+" smooth_stone");
            out.add("fill "+box(-8,FLOOR+1,o+10,8,FLOOR+8,o+10)+" white_concrete");
        }
        switch (name) {
            case "opaque" -> {
                String[] blocks={"stone","oak_planks","bricks","iron_block","grass_block","blue_concrete"};
                for (int i=0; i<blocks.length; i++)
                    out.add("fill "+box(i*2-6,FLOOR+1,o+7,i*2-5,FLOOR+1+i%3,o+8)+" "+blocks[i]);
            }
            case "water-glass" -> {
                out.add("fill "+box(-5,FLOOR+1,o+6,0,FLOOR+3,o+9)+" glass");
                out.add("fill "+box(-4,FLOOR+2,o+7,-1,FLOOR+3,o+8)+" water");
                out.add("fill "+box(2,FLOOR+1,o+7,3,FLOOR+3,o+7)+" red_stained_glass");
                out.add("fill "+box(3,FLOOR+1,o+8,5,FLOOR+3,o+8)+" blue_stained_glass");
            }
            case "leaves" -> {
                out.add("fill "+box(-6,FLOOR+1,o+6,-3,FLOOR+4,o+8)+" oak_leaves[persistent=true]");
                out.add("fill "+box(-1,FLOOR+1,o+6,2,FLOOR+4,o+8)+" spruce_leaves[persistent=true]");
                out.add("fill "+box(4,FLOOR+1,o+6,6,FLOOR+4,o+8)+" azalea_leaves[persistent=true]");
            }
            case "entities" -> {
                String still=" {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[180f,0f]}";
                out.add("summon minecraft:armor_stand "+at(-4,FLOOR+1,o+6)+" {Rotation:[180f,0f]}");
                out.add("summon minecraft:cow "+at(-1,FLOOR+1,o+6)+still);
                out.add("summon minecraft:husk "+at(2,FLOOR+1,o+6)+still);
                out.add("summon minecraft:creeper "+at(4,FLOOR+1,o+6)+still);
            }
            default -> {}
        }
        return out.toArray(String[]::new);
    }
    private static String block(int dx, int y, int dz) { return (x+dx)+" "+y+" "+(z+dz); }
    private static String box(int ax, int ay, int az, int bx, int by, int bz) { return block(ax,ay,az)+" "+block(bx,by,bz); }
    private static String at(int dx, int y, int dz) { return GateCoords.at(x+dx,y,z+dz); }

    // ---- commands ----
    private static void run(class_310 mc, String... list) {
        synchronized (commands) { commands.addAll(List.of(list)); }
        drain(mc);
    }
    /** True while commands are waiting. A command into a chunk that is not loaded yet is tried again. */
    private static boolean busy() {
        synchronized (commands) { if (commands.isEmpty()) return false; }
        drain(class_310.method_1551());
        return true;
    }
    private static void drain(class_310 mc) {
        var server=mc.method_1576();
        synchronized (commands) { if (serverBusy) return; serverBusy=true; }
        server.execute(() -> {
            try {
                var source=server.method_3739().method_9217();
                while (true) {
                    String c;
                    synchronized (commands) { c=commands.peek(); }
                    if (c==null) return;
                    server.method_3734().method_9235().execute(c,source);
                    synchronized (commands) { commands.remove(); }
                }
            } catch (CommandSyntaxException | RuntimeException e) {
                commandError=e.getMessage();
            } finally {
                synchronized (commands) { serverBusy=false; }
            }
        });
    }

    // ---- simulated failure ----
    /**
     * Uses the engine's own region callback. It runs on the render thread while a frame is planned, after vanilla's
     * lists were read and before the regions are drawn, so that frame has to redraw the taken sections with vanilla.
     */
    private static void arm() throws ReflectiveOperationException {
        Class<?> terrain=Class.forName("vesper.engine.VesperTerrain");
        Class<?> callback=Class.forName("vesper.engine.VesperTerrainPlan$Visibility");
        Method fail=terrain.getDeclaredMethod("fail",String.class);
        fail.setAccessible(true);
        Object once=Proxy.newProxyInstance(callback.getClassLoader(),new Class<?>[]{callback},(proxy,method,args) -> {
            if (!method.getName().equals("visible")) return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy==args[0];
                default -> "vesper gate callback";
            };
            // Only in a frame drawn with the right view, or its picture could not be compared.
            var p=class_310.method_1551().field_1724;
            if (!injected&&steady&&p!=null&&!aim.turned(p.method_36454(),p.method_36455())) {
                fail.invoke(null,FAIL);
                injected=true;
            }
            return true;
        });
        terrain.getMethod("setVisibility",callback).invoke(null,once);
    }

    // ---- evidence ----
    private static String settings(class_310 mc) throws Exception {
        String text="bobView="+mc.field_1690.method_42448().method_41753()
                +"\nshowSubtitles="+mc.field_1690.method_42443().method_41753()+"\n";
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static boolean isolated(class_310 mc) throws IOException {
        if (!mc.method_1496()||mc.method_1576().method_3860()||!PLAYER.equals(mc.method_1548().method_1676())) return false;
        String cache=System.getenv("VESPER_DEV_CACHE");
        Path root=(cache==null?Path.of(System.getProperty("user.home"),".cache","vesper-dev"):Path.of(cache))
                .resolve("local-game").toRealPath();
        Path game=mc.field_1697.toPath().toRealPath();
        return root.equals(game.getParent())&&game.getFileName().toString().startsWith("gate-")
                &&game.resolve("saves").resolve(SAVE).equals(mc.method_1576().method_27050(class_5218.field_24188).toRealPath());
    }

    private static void stop(class_310 mc, String problem) {
        phase=Phase.DONE;
        if (problem!=null) result.addProperty("problem",problem);
        result.add("shots",saved);
        System.out.println("Vesper gate: "+(problem==null?"finished":"stopped: "+problem));
        try { Files.writeString(mc.field_1697.toPath().resolve("vesper-gate.json"),result.toString()); }
        catch (IOException e) { System.out.println("Vesper gate: result not written: "+e); }
        mc.method_1592();
    }
}
