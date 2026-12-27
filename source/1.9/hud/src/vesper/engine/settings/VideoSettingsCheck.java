package vesper.engine.settings;

import java.nio.file.*;
import java.io.IOException;

public final class VideoSettingsCheck {
    public static void main(String[] args)throws IOException{
        var middle=VideoAccess.placement(320,240,java.util.List.of(
                new VideoAccess.Box(0,0,100,240),new VideoAccess.Box(220,0,100,240)));
        if(middle==null||middle.x()<102||middle.x()+middle.w()>218)throw new AssertionError();
        if(VideoAccess.replace(true,true)||!VideoAccess.replace(true,false)
                ||VideoAccess.replace(false,false)||VideoAccess.replace(false,true))throw new AssertionError();
        var blocked=new VideoAccess.Box(0,210,320,30);
        var box=VideoAccess.placement(320,240,java.util.List.of(blocked));
        if(box==null||box.overlaps(blocked)||VideoAccess.placement(100,100,java.util.List.of())!=null)
            throw new AssertionError();
        checkReport();
        checkMapping();
        checkSwitching();
        checkStartup();
        checkConflict();
        checkNoReloads();
        Path f=Files.createTempFile("video-check",".properties");
        try{
            Files.writeString(f,"\ufeffENGINE : ON\n# keep\nengine=off\nengine=bad\nfuture=x\n");
            Preferences p=new Preferences(f);
            if(!p.get("engine").equals("off")||!p.get("missing").equals("auto"))throw new AssertionError();
            for(String expected:new String[]{"auto","on","off"}){
                p.cycle("engine");
                if(!new Preferences(f).get("engine").equals(expected)
                        ||!Files.readString(f).contains("# keep")||!Files.readString(f).contains("future=x"))
                    throw new AssertionError();
            }
            Files.writeString(f,"external=edit");
            try{p.cycle("engine");throw new AssertionError();}catch(IOException expected){}
            if(!Files.readString(f).equals("external=edit"))throw new AssertionError();
        }finally{Files.deleteIfExists(f);}
        checkRetry();
    }

    /** A failed save or a file changed by the launcher is told to the player and tried again; the screen is not locked. */
    private static void checkRetry()throws IOException{
        boolean broken=VideoStats.broken;int failures=VideoStats.failures;
        Path f=Files.createTempFile("video-retry",".properties");
        try{
            Files.writeString(f,"engine=auto\nfuture=x\n");
            boolean[] full={true};
            Preferences p=new Preferences(f,(file,content)->{
                if(full[0])throw new IOException("disk full");
                VideoStore.replace(file,content);
            });
            check(p.click("engine").contains("try again")&&p.get("engine").equals("auto")&&Files.readString(f).equals("engine=auto\nfuture=x\n"));
            full[0]=false;
            check(p.click("engine")==null&&p.get("engine").equals("on")&&Files.readString(f).contains("engine=on"));
            // The launcher's engine switch while the screen is open: its choice stays and shows, and the next click works.
            Files.writeString(f,"engine=off\nfuture=y\n");
            check(p.click("engine").contains("changed")&&p.get("engine").equals("off")&&Files.readString(f).equals("engine=off\nfuture=y\n"));
            check(p.click("engine")==null&&p.get("engine").equals("auto")&&Files.readString(f).contains("future=y"));
            // Gone for a moment: nothing is written. Back with other content, it is reloaded first, then saved.
            Files.delete(f);
            check(p.click("engine").startsWith("Not saved")&&!Files.exists(f));
            Files.writeString(f,"engine=off\n");
            check(p.click("engine").contains("changed")&&p.get("engine").equals("off"));
            check(p.click("engine")==null&&p.get("engine").equals("auto"));
            check(VideoStats.broken==broken&&VideoStats.failures==failures);
        }finally{Files.deleteIfExists(f);}
        // The screen uses that path, not the one that throws.
        var screen=constants("/vesper/engine/settings/VideoScreen.class");
        check(screen.contains("click")&&!screen.contains("cycle"));
    }

    private static void check(boolean ok){if(!ok)throw new AssertionError();}

    private static void checkMapping(){
        check(VideoBackend.detect(id->false,false)==VideoBackend.STANDALONE);
        check(VideoBackend.detect(id->false,true)==VideoBackend.NATIVE_VULKAN);
        check(VideoBackend.detect("sodium"::equals,true)==VideoBackend.NATIVE_VULKAN);
        check(VideoBackend.provider("sodium"::equals)==VideoBackend.SODIUM);
        check(VideoBackend.detect("vulkanmod"::equals,false)==VideoBackend.VULKANMOD);
        check(VideoBackend.detect(id->true,false)==VideoBackend.VULKANMOD);
        check(VideoBackend.of("gone")==null&&VideoBackend.of(null)==null);
        var keys=new java.util.HashSet<String>();
        for(VideoOption o:VideoOption.values()){
            check(keys.add(o.key)&&o.tab>=0&&o.tab<=3);
            check(o.on(VideoBackend.STANDALONE).editable()&&o.on(VideoBackend.NATIVE_VULKAN).editable());
            check(!o.on(VideoBackend.SODIUM).editable());
            // Nothing is disabled without an explanation.
            for(VideoBackend b:VideoBackend.values())check(o.on(b).editable()||o.on(b).note()!=null);
        }
        check(!VideoOption.SMOOTH_LIGHTING.on(VideoBackend.VULKANMOD).editable());
        for(int tab=0;tab<4;tab++)check(!VideoOption.onTab(tab).isEmpty()&&VideoOption.onTab(tab).size()<=5);
    }

    private static final String VULKAN="{\"windowMode\":0,\"entityCulling\":true,\"device\":-1,\"ambientOcclusion\":%s,\"backFaceCulling\":true}";
    private static final String SODIUM="{\"quality\":{\"hidden_fluid_culling\":true},\"performance\":{\"use_entity_culling\":%s,\"use_block_face_culling\":true}}";

    /** One profile folder. */
    private record Profile(Path game){
        static Profile create(Path root,String name)throws IOException{
            Path game=root.resolve(name);
            Files.createDirectories(game.resolve("config"));
            Files.writeString(game.resolve("config/"+VideoStore.FILE),"# keep\nengine=auto\nfuture=x\n");
            Files.writeString(game.resolve("options.txt"),"version:4671\nao:true\nlang:en_us\n");
            return new Profile(game);
        }
        int start(VideoBackend b)throws IOException{return VideoStore.sync(game,game.resolve("config"),b);}
        void write(String file,String text)throws IOException{Files.writeString(game.resolve(file),text);}
        String text(String file)throws IOException{return Files.readString(game.resolve(file));}
        com.google.gson.JsonObject json(String file)throws IOException{
            return com.google.gson.JsonParser.parseString(text("config/"+file)).getAsJsonObject();
        }
        int vulkanAo()throws IOException{return json(VideoStore.VULKANMOD_FILE).get("ambientOcclusion").getAsInt();}
    }

    private static void checkSwitching()throws IOException{
        Path root=Files.createTempDirectory("video-switch");
        try{
            String vulkan="config/"+VideoStore.VULKANMOD_FILE,sodium="config/"+VideoStore.SODIUM_FILE,store="config/"+VideoStore.FILE;
            Profile p=Profile.create(root,"a"),other=Profile.create(root,"b");
            p.write(vulkan,VULKAN.formatted(2));
            p.write(sodium,SODIUM.formatted("false"));
            // Migration: a profile without stored choices is only recorded, never changed.
            check(p.start(VideoBackend.SODIUM)==0&&p.vulkanAo()==2&&p.text("options.txt").contains("ao:true"));
            check(p.text(store).contains("# keep")&&p.text(store).contains("future=x")&&p.text(store).contains("video.backend=sodium"));
            // Same backend again: no write at all.
            String saved=p.text(store);
            check(p.start(VideoBackend.SODIUM)==0&&p.text(store).equals(saved));
            // Sodium -> VulkanMod: entity culling off is carried; AO already on keeps VulkanMod's finer level.
            check(p.start(VideoBackend.VULKANMOD)==1&&p.vulkanAo()==2);
            check(!p.json(VideoStore.VULKANMOD_FILE).get("entityCulling").getAsBoolean()
                    &&p.json(VideoStore.VULKANMOD_FILE).get("device").getAsInt()==-1);
            // Changed in VulkanMod's own menu, then standalone: AO reaches options.txt, other lines stay.
            p.write(vulkan,VULKAN.formatted(0).replace("\"entityCulling\":true","\"entityCulling\":false"));
            check(p.start(VideoBackend.STANDALONE)==1&&p.text("options.txt").equals("version:4671\nao:false\nlang:en_us\n"));
            // Standalone has no entity culling setting: the choice waits in the store and reaches Sodium again.
            p.write(sodium,SODIUM.formatted("true"));
            check(p.start(VideoBackend.SODIUM)==1&&!p.json(VideoStore.SODIUM_FILE).getAsJsonObject("performance").get("use_entity_culling").getAsBoolean()
                    &&p.json(VideoStore.SODIUM_FILE).getAsJsonObject("quality").get("hidden_fluid_culling").getAsBoolean());
            // Native Vulkan uses options.txt like standalone.
            check(p.start(VideoBackend.NATIVE_VULKAN)==0&&p.text("options.txt").contains("ao:false"));
            // Per profile: the other folder saw none of this.
            check(!other.text(store).contains("video.")&&other.text("options.txt").contains("ao:true"));

            // First VulkanMod start: no file yet, so "off" is sent on the next start, once.
            other.write("options.txt","ao:false\n");
            check(other.start(VideoBackend.STANDALONE)==0&&other.start(VideoBackend.VULKANMOD)==0);
            check(!Files.exists(other.game().resolve(vulkan))&&other.text(store).contains("video.pending=ao"));
            other.write(vulkan,VULKAN.formatted(1));
            check(other.start(VideoBackend.VULKANMOD)==1&&other.vulkanAo()==0&&other.text(store).contains("video.pending=none"));
            other.write(vulkan,VULKAN.formatted(1));
            check(other.start(VideoBackend.VULKANMOD)==0&&other.vulkanAo()==1);

            // Changed in VulkanMod's own menu during that first run, before the pending "off" was sent: the change wins.
            for(VideoBackend next:new VideoBackend[]{VideoBackend.VULKANMOD,VideoBackend.STANDALONE}){
                Profile first=Profile.create(root,"first-"+next.id);
                first.write("options.txt","ao:false\n");
                first.start(VideoBackend.STANDALONE);
                first.start(VideoBackend.VULKANMOD);
                check(first.text(store).contains("video.pending=ao"));
                first.write(vulkan,VULKAN.formatted(2));
                boolean stays=next==VideoBackend.VULKANMOD;
                check(first.start(next)==(stays?0:1)&&first.vulkanAo()==2&&first.text("options.txt").equals(stays?"ao:false\n":"ao:true\n"));
                check(first.text(store).contains("video.ao=on")&&first.text(store).contains("video.pending=none"));
            }
            // Switching away while VulkanMod still has its untouched default keeps the unsent "off".
            Profile left=Profile.create(root,"left");
            left.write("options.txt","ao:false\n");
            left.start(VideoBackend.STANDALONE);
            left.start(VideoBackend.VULKANMOD);
            left.write(vulkan,VULKAN.formatted(1));
            check(left.start(VideoBackend.STANDALONE)==0&&left.text("options.txt").equals("ao:false\n")&&left.text(store).contains("video.ao=off"));
            check(left.start(VideoBackend.VULKANMOD)==1&&left.vulkanAo()==0);

            // A broken file fails without touching it or recording the switch, so the next start retries.
            saved=other.text(store);
            other.write(sodium,"{broken");
            try{other.start(VideoBackend.SODIUM);throw new AssertionError();}catch(com.google.gson.JsonParseException expected){}
            check(other.text(sodium).equals("{broken")&&other.text(store).equals(saved));
        }finally{
            try(var walk=Files.walk(root)){
                for(Path f:walk.sorted(java.util.Comparator.reverseOrder()).toList())Files.deleteIfExists(f);
            }
        }
    }

    /** Starts keep the player's frame limits (no 30 FPS cap appears, a chosen one stays), and repeated starts write nothing. */
    private static void checkStartup()throws IOException{
        Path root=Files.createTempDirectory("video-startup");
        try{
            String vulkan="config/"+VideoStore.VULKANMOD_FILE;
            for(int cap:new int[]{260,120,30}){
                Profile p=Profile.create(root,"cap-"+cap);
                String options="version:4671\nmaxFps:"+cap+"\nenableVsync:false\ninactivityFpsLimit:\"minimized\"\nao:%s\nrenderDistance:12\n";
                p.write("options.txt",options.formatted(true));
                p.write("config/"+VideoStore.SODIUM_FILE,SODIUM.formatted("true"));
                p.write(vulkan,VULKAN.formatted(1));
                for(VideoBackend b:VideoBackend.values()){
                    check(p.start(b)==0&&p.text("options.txt").equals(options.formatted(true)));
                    checkRepeat(p,b);
                }
                // A choice that really is carried into options.txt changes its own line only.
                p.start(VideoBackend.VULKANMOD);
                p.write(vulkan,VULKAN.formatted(0));
                check(p.start(VideoBackend.STANDALONE)==1&&p.text("options.txt").equals(options.formatted(false)));
                checkRepeat(p,VideoBackend.STANDALONE);
            }
            // First launch ever: Minecraft creates options.txt with its own defaults, Vesper does not.
            Profile fresh=Profile.create(root,"fresh");
            Files.delete(fresh.game().resolve("options.txt"));
            for(VideoBackend b:VideoBackend.values())check(fresh.start(b)==0&&!Files.exists(fresh.game().resolve("options.txt")));
        }finally{
            try(var walk=Files.walk(root)){
                for(Path f:walk.sorted(java.util.Comparator.reverseOrder()).toList())Files.deleteIfExists(f);
            }
        }
    }

    /** Sodium and VulkanMod together: no file changes, although a choice is waiting. VulkanMod alone then gets it. */
    private static void checkConflict()throws IOException{
        check(VideoBackend.conflict(java.util.Set.of("sodium","vulkanmod")::contains));
        for(String one:new String[]{"sodium","vulkanmod","none"})check(!VideoBackend.conflict(one::equals));
        Path root=Files.createTempDirectory("video-conflict");
        try{
            Profile p=Profile.create(root,"both");
            Path config=p.game().resolve("config");
            String vulkan="config/"+VideoStore.VULKANMOD_FILE;
            p.write("options.txt","ao:false\n");
            p.write("config/"+VideoStore.SODIUM_FILE,SODIUM.formatted("false"));
            p.write(vulkan,VULKAN.formatted(1));
            VideoStore.startup(p.game(),config,"sodium"::equals);
            check(VideoStore.active==VideoBackend.SODIUM);

            var old=java.nio.file.attribute.FileTime.fromMillis(1_000_000_000_000L);
            var before=new java.util.HashMap<String,String>();
            for(String name:new String[]{"options.txt","config/"+VideoStore.FILE,"config/"+VideoStore.SODIUM_FILE,vulkan}){
                before.put(name,p.text(name));
                Files.setLastModifiedTime(p.game().resolve(name),old);
            }
            for(int i=0;i<2;i++)VideoStore.startup(p.game(),config,java.util.Set.of("sodium","vulkanmod")::contains);
            check(VideoStore.active==null&&VideoStore.carried==0);
            for(String name:before.keySet())
                check(p.text(name).equals(before.get(name))&&Files.getLastModifiedTime(p.game().resolve(name)).equals(old));

            VideoStore.startup(p.game(),config,"vulkanmod"::equals);
            check(VideoStore.active==VideoBackend.VULKANMOD&&VideoStore.carried==2&&p.vulkanAo()==0
                    &&!p.json(VideoStore.VULKANMOD_FILE).get("entityCulling").getAsBoolean());
        }finally{
            VideoStore.active=null;
            VideoStore.carried=0;
            try(var walk=Files.walk(root)){
                for(Path f:walk.sorted(java.util.Comparator.reverseOrder()).toList())Files.deleteIfExists(f);
            }
        }
    }

    /**
     * The start after a switch may still record choices only the new backend has (the switch itself read the previous
     * backend). From then on nothing is written: old time stamps show any write, also one that puts back the same text.
     */
    private static void checkRepeat(Profile p,VideoBackend b)throws IOException{
        String options=p.text("options.txt");
        check(p.start(b)==0&&p.text("options.txt").equals(options));
        var old=java.nio.file.attribute.FileTime.fromMillis(1_000_000_000_000L);
        var files=new java.util.ArrayList<Path>();
        for(String name:new String[]{"options.txt","config/"+VideoStore.FILE,"config/"+VideoStore.SODIUM_FILE,"config/"+VideoStore.VULKANMOD_FILE})
            files.add(p.game().resolve(name));
        for(Path f:files)Files.setLastModifiedTime(f,old);
        check(p.start(b)==0);
        for(Path f:files)check(Files.getLastModifiedTime(f).equals(old));
    }

    /**
     * World entry: the video hooks run every tick and on every screen change, so they must stay clear of the expensive
     * calls. Reads the compiled classes only; no Minecraft class is loaded.
     */
    private static void checkNoReloads()throws IOException{
        String save="method_1640"; // GameOptions.write
        // SimpleOption.setValue, MinecraftClient.reloadResources, WorldRenderer.reload
        var never=java.util.List.of("method_41748","method_1521","method_3279");
        String settings="/vesper/engine/settings/", mixins="/vesper/engine/mixin/videosettings/";
        for(String name:new String[]{settings+"VideoScreen",settings+"VideoStore",settings+"VideoStats",settings+"VideoAccess",
                settings+"VideoOption",settings+"VideoBackend",settings+"Preferences",
                mixins+"VideoMixin",mixins+"OptionsMixin",mixins+"ReportMixin"}){
            var names=constants(name+".class");
            for(String call:never)if(names.contains(call))throw new AssertionError(name+" uses "+call);
            // A failure has to go through VideoStats.broke, which stops the hooks. Counting it alone would leave them running.
            if(names.contains("failures")!=name.endsWith("VideoStats"))throw new AssertionError(name+" counts a failure itself");
            if((name.endsWith("VideoMixin")||name.endsWith("OptionsMixin"))&&!names.contains("broken"))
                throw new AssertionError(name+" ignores an earlier failure");
            // Options are saved when the player leaves the settings screen, nowhere else.
            if(names.contains(save)!=name.endsWith("VideoScreen"))throw new AssertionError(name+" and options.txt");
            // Choices are read once at start and by the open settings screen, never by a hook.
            if(name.startsWith(mixins)&&(names.contains("vesper/engine/settings/VideoStore")||names.contains("vesper/engine/settings/Preferences")))
                throw new AssertionError(name+" reads the config");
        }
    }

    /** Every text constant of a class file (JVMS 4.4), which includes the names of all methods and classes it uses. */
    private static java.util.Set<String> constants(String resource)throws IOException{
        try(var raw=VideoSettingsCheck.class.getResourceAsStream(resource)){
            if(raw==null)throw new IOException("missing "+resource);
            var in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(raw.readAllBytes()));
            check(in.readInt()==0xCAFEBABE);
            in.readInt();
            var out=new java.util.HashSet<String>();
            int count=in.readUnsignedShort();
            for(int i=1;i<count;i++){
                int tag=in.readUnsignedByte();
                switch(tag){
                    case 1 -> out.add(in.readUTF());
                    case 3,4,9,10,11,12,17,18 -> in.readInt();
                    case 5,6 -> {in.readLong();i++;}
                    case 7,8,16,19,20 -> in.readUnsignedShort();
                    case 15 -> {in.readUnsignedByte();in.readUnsignedShort();}
                    default -> throw new IOException("constant pool tag "+tag);
                }
            }
            return out;
        }
    }

    private static com.google.gson.JsonObject report(){
        var root=new com.google.gson.JsonObject();
        var modules=new com.google.gson.JsonObject();
        var entry=new com.google.gson.JsonObject();
        root.add("modules",modules);
        modules.add("videosettings",entry);
        entry.addProperty("state","on");
        VideoStats.report(root);
        return entry;
    }

    private static void checkReport(){
        try{
            if(!report().get("state").getAsString().equals("off"))throw new AssertionError();
            var screen=new VideoStats();
            screen.built(false);
            screen.built(false);
            new VideoStats().built(true);
            var entry=report();
            if(!entry.get("engaged").getAsBoolean()||!entry.get("state").getAsString().equals("on")
                    ||entry.get("screenBuilds").getAsInt()!=3||entry.get("screenOpens").getAsInt()!=2
                    ||entry.get("videoReplacements").getAsInt()!=1||entry.get("sodiumPageOpens").getAsInt()!=1)
                throw new AssertionError();
            VideoStats.failures++;
            if(report().get("engaged").getAsBoolean()||!report().get("state").getAsString().equals("off"))throw new AssertionError();
        }finally{
            VideoStats.opens=VideoStats.builds=VideoStats.failures=VideoStats.replacements=VideoStats.sodiumPageOpens=0;
        }
    }
}
