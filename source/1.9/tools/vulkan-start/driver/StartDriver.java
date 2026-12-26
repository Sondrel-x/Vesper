package vesper.gatedriver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.class_310;
import net.minecraft.class_318;
import net.minecraft.class_4063;
import net.minecraft.class_408;
import net.minecraft.class_429;
import net.minecraft.class_437;
import net.minecraft.class_490;
import net.minecraft.class_5218;
import org.lwjgl.glfw.GLFW;

/**
 * Test only, never shipped: start.py compiles this into its own isolated game folders. It plays the same short list of steps in
 * the OpenGL and in the Vulkan start, saves a picture at the same places and closes the game. No timings, no frame rates.
 *
 * It must not name any OpenGL class: vkgame looks for those in every mod and would then use OpenGL.
 */
public final class StartDriver {
    private StartDriver() {}
    private static final String PLAYER="VesperLocalTest", SAVE="vesper-local-test";
    private static final int FLOOR=200, SPACING=24, WIDTH=1600, HEIGHT=900;
    private static final double JOIN_LIMIT=150, STEP_LIMIT=40;

    /** least: seconds before `ready` is asked. picture: the step ends with one, under its own name. */
    private record Step(String name, double least, boolean picture, Runnable begin, Runnable each, BooleanSupplier ready) {}

    private static final List<Step> steps=new ArrayList<>();
    private static final JsonObject result=new JsonObject();
    private static final JsonArray done=new JsonArray(), pictures=new JsonArray();
    private static class_310 mc;
    private static boolean joined, begun, shooting, over;
    private static volatile boolean saved;
    private static int at, x, z;
    private static long since;
    private static GateAim aim;
    private static double fromX, fromZ;

    // Written by the client thread, drained by the integrated server's thread.
    private static final ArrayDeque<String> commands=new ArrayDeque<>();
    private static boolean serverBusy;
    private static volatile String commandError;

    // ---------------------------------------------------------------- called by the mixins

    public static void tick(class_310 game) {
        if (over) return;
        mc=game;
        try { step(); }
        catch (Exception | LinkageError e) { stop(e.toString()); }
    }

    /** End of a drawn frame, before it is shown: holds the view against mouse input and takes the picture. */
    public static void frame() {
        if (over||!begun||aim==null||mc.field_1724==null) return;
        try {
            var p=mc.field_1724;
            boolean steady=aim.steady(System.nanoTime(),p.method_23317(),p.method_23318(),p.method_23321(),p.method_36454(),p.method_36455());
            if (aim.turned(p.method_36454(),p.method_36455())) {
                p.method_36456(aim.yaw);
                p.method_36457(aim.pitch);
            }
            if (!shooting||!steady) return;
            shooting=false;
            String name=steps.get(at).name();
            class_318.method_22690(mc.field_1697,"start-"+name+".png",mc.method_1522(),1,message->saved=true);
            pictures.add(name);
        } catch (RuntimeException | LinkageError e) { stop(e.toString()); }
    }

    // ---------------------------------------------------------------- one step after the other

    private static void step() throws IOException {
        long now=System.nanoTime();
        if (since==0) since=now;
        double waited=(now-since)/1e9;
        if (!joined) {
            if (mc.field_1687==null||mc.field_1724==null||mc.field_1755!=null) {
                if (waited>JOIN_LIMIT) stop("the test world did not open");
                return;
            }
            if (!isolated()) { stop("this is not the isolated test world"); return; }
            joined=true;
            System.out.println("Vesper start: joined the isolated test world");
            // Part of the world copy, so both starts get the same place.
            x=(int)Math.floor(mc.field_1724.method_23317());
            z=(int)Math.floor(mc.field_1724.method_23321());
            result.addProperty("origin",x+","+z);
            plan();
            return;
        }
        if (mc.field_1687==null||mc.field_1724==null||!mc.field_1724.method_5805()) { stop("the test world was left"); return; }
        if (at==steps.size()) { stop(null); return; }
        Step s=steps.get(at);
        if (!begun) {
            System.out.println("Vesper start: step "+s.name());
            begun=true;
            saved=false;
            since=now;
            s.begin().run();
            return;
        }
        if (waited>STEP_LIMIT) {
            stop("step "+s.name()+" did not finish"+(commandError==null?"":", last command problem: "+commandError)
                    +(shooting?", the view never held still":""));
            return;
        }
        if (waiting()) return;
        s.each().run();
        if (waited<s.least()||!s.ready().getAsBoolean()) return;
        if (s.picture()&&!saved) {
            if (pictures.size()==shot()) shooting=true;
            return;
        }
        done.add(s.name());
        at++;
        begun=false;
        since=now;
    }
    /** Pictures of the steps before this one: with one more, this step's was taken and is only not saved yet. */
    private static int shot() { return (int)steps.subList(0,at).stream().filter(Step::picture).count(); }

    private static void add(String name, double least, boolean picture, Runnable begin, Runnable each, BooleanSupplier ready) {
        steps.add(new Step(name,least,picture,begin,each,ready));
    }
    private static void add(String name, double least, boolean picture, Runnable begin) { add(name,least,picture,begin,()->{},()->true); }

    private static void plan() {
        var options=mc.field_1690;
        add("prepare",8,false,() -> {
            options.field_1842=true;
            run("gamemode creative "+PLAYER,"gamerule minecraft:spawn_mobs false","gamerule minecraft:advance_time false",
                    "gamerule minecraft:advance_weather false","gamerule minecraft:random_tick_speed 0","time set noon","weather clear",
                    "fill "+box(-2,FLOOR,-2,2,FLOOR,22)+" smooth_stone");
            stand(0,0,0,0);
        });
        add("blocks",4,true,() -> {
            stage(2);
            String[] blocks={"stone","oak_planks","bricks","iron_block","grass_block","oak_leaves[persistent=true]","glowstone","ladder[facing=north]"};
            for (int i=0; i<blocks.length; i++)
                run("fill "+box(i*2-8,FLOOR+1,2*SPACING+9,i*2-7,FLOOR+1+i%3,2*SPACING+9)+" "+blocks[i]);
            stand(0,2*SPACING,0,0);
        });
        add("water",4,true,() -> {
            stage(3);
            int o=3*SPACING;
            run("fill "+box(-5,FLOOR+1,o+6,0,FLOOR+3,o+9)+" glass","fill "+box(-4,FLOOR+2,o+7,-1,FLOOR+3,o+8)+" water",
                    "fill "+box(2,FLOOR+1,o+7,3,FLOOR+3,o+7)+" red_stained_glass","fill "+box(3,FLOOR+1,o+8,5,FLOOR+3,o+8)+" blue_stained_glass");
            stand(0,o,0,0);
        });
        add("mobs",4,true,() -> {
            stage(4);
            int o=4*SPACING;
            String still=" {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[180f,0f]}";
            run("summon minecraft:armor_stand "+GateCoords.at(x-4,FLOOR+1,z+o+6)+" {Rotation:[180f,0f]}",
                    "summon minecraft:cow "+GateCoords.at(x-1,FLOOR+1,z+o+6)+still,
                    "summon minecraft:husk "+GateCoords.at(x+2,FLOOR+1,z+o+6)+still,
                    "summon minecraft:creeper "+GateCoords.at(x+4,FLOOR+1,z+o+6)+still,
                    "effect give @e[type=minecraft:cow,distance=..500] minecraft:glowing infinite 0 true");
            stand(0,o,0,0);
        });
        // On an invisible barrier, away from the platforms: natural terrain below, and far chunks need a while.
        add("landscape",12,true,() -> {
            run("setblock "+block(-SPACING,FLOOR,0)+" barrier");
            stand(-SPACING,0,90,40);
        },()->{},() -> mc.field_1769.method_3281()||(System.nanoTime()-since)/1e9>20);
        add("clouds",5,true,() -> {
            options.method_42528().method_41748(class_4063.field_18164);
            stand(-SPACING,0,90,10);
        });
        add("night",5,true,() -> {
            options.method_42528().method_41748(class_4063.field_18162);
            run("time set midnight");
            stand(-SPACING,0,90,-35);
        });
        add("hud",5,true,() -> {   // the name of a new item fades after two seconds
            options.field_1842=false;
            run("time set noon","gamemode survival "+PLAYER,"item replace entity "+PLAYER+" hotbar.0 with stone 12",
                    "item replace entity "+PLAYER+" hotbar.1 with diamond_sword","item replace entity "+PLAYER+" hotbar.2 with apple 3");
            stand(0,2*SPACING,0,0);
        });
        add("inventory",3,true,() -> screen(new class_490(mc.field_1724)));
        add("chat",3,true,() -> screen(new class_408("Vesper test",false)));
        add("settings",3,true,() -> screen(new class_429(null,options)));
        add("turn",4,false,() -> { screen(null); aim=null; },
                () -> mc.field_1724.method_36456(mc.field_1724.method_36454()+9),()->true);
        add("walk-start",1.5,false,() -> stand(0,0,0,0));
        add("walk",3,false,() -> {
            aim=null;
            fromX=mc.field_1724.method_23317();
            fromZ=mc.field_1724.method_23321();
        },() -> options.field_1894.method_23481(true),
                () -> Math.hypot(mc.field_1724.method_23317()-fromX,mc.field_1724.method_23321()-fromZ)>3);
        add("back",3,true,() -> {
            options.field_1894.method_23481(false);
            options.field_1842=true;
            stand(0,2*SPACING,0,0);
        });
        add("small-window",3,true,() -> size(1000,700));
        add("old-size",2,false,() -> size(WIDTH,HEIGHT));
        add("vsync-on",2,false,() -> options.method_42433().method_41748(true));
        add("vsync-off",2,false,() -> options.method_42433().method_41748(false));
        add("fullscreen",4,true,() -> options.method_42447().method_41748(true),()->{},() -> mc.method_22683().method_4498());
        add("window-again",3,true,() -> options.method_42447().method_41748(false),()->{},() -> !mc.method_22683().method_4498());
    }

    private static void screen(class_437 s) { mc.method_1507(s); }
    /** As if the window's edge was dragged: the game hears of it through its own callbacks. */
    private static void size(int width, int height) { GLFW.glfwSetWindowSize(mc.method_22683().method_4490(),width,height); }

    // ---------------------------------------------------------------- places

    private static void stand(int dx, int dz, float yaw, float pitch) {
        run("tp "+PLAYER+" "+GateCoords.at(x+dx,FLOOR+1,z+dz)+" "+(int)yaw+" "+(int)pitch);
        aim=new GateAim(x+dx+0.5,FLOOR+1,z+dz+0.5,yaw,pitch);
    }
    /** A floor and a white wall behind it, seen from the near end along +Z. */
    private static void stage(int number) {
        int o=number*SPACING;
        run("fill "+box(-9,FLOOR,o-1,9,FLOOR,o+10)+" smooth_stone","fill "+box(-9,FLOOR+1,o+10,9,FLOOR+8,o+10)+" white_concrete");
    }
    private static String block(int dx, int y, int dz) { return (x+dx)+" "+y+" "+(z+dz); }
    private static String box(int ax, int ay, int az, int bx, int by, int bz) { return block(ax,ay,az)+" "+block(bx,by,bz); }

    // ---------------------------------------------------------------- commands

    private static void run(String... list) {
        synchronized (commands) { commands.addAll(List.of(list)); }
        drain();
    }
    /** True while commands are waiting. One for a chunk that is not loaded yet is tried again. */
    private static boolean waiting() {
        synchronized (commands) { if (commands.isEmpty()) return false; }
        drain();
        return true;
    }
    private static void drain() {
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

    // ---------------------------------------------------------------- safety and the end

    /** Offline test user, a folder of start.py inside the developer cache, and the copied world. */
    private static boolean isolated() throws IOException {
        if (!mc.method_1496()||mc.method_1576().method_3860()||!PLAYER.equals(mc.method_1548().method_1676())) return false;
        String cache=System.getenv("VESPER_DEV_CACHE");
        Path root=(cache==null?Path.of(System.getProperty("user.home"),".cache","vesper-dev"):Path.of(cache)).resolve("local-game").toRealPath();
        Path game=mc.field_1697.toPath().toRealPath();
        return root.equals(game.getParent())&&game.getFileName().toString().startsWith("vulkan-start")
                &&game.resolve("saves").resolve(SAVE).equals(mc.method_1576().method_27050(class_5218.field_24188).toRealPath());
    }

    /** Written before the game closes, so it says nothing about the closing: start.py takes that from the end of the process. */
    private static void stop(String problem) {
        over=true;
        result.addProperty("joined",joined);
        result.addProperty("allSteps",problem==null);
        result.addProperty("askedToCloseAfter",ManagementFactory.getRuntimeMXBean().getUptime()/1000);
        if (problem!=null) result.addProperty("problem",problem);
        if (at<steps.size()) result.addProperty("stoppedAt",steps.get(at).name());
        result.add("steps",done);
        result.add("pictures",pictures);
        System.out.println("Vesper start: "+(problem==null?"all steps done":"stopped: "+problem)+"; closing the game");
        try { Files.writeString(mc.field_1697.toPath().resolve("vesper-start.json"),result.toString()); }
        catch (IOException e) { System.out.println("Vesper start: result not written: "+e); }
        mc.method_1592();
    }
}
