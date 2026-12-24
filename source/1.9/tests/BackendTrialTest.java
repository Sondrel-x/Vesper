import java.util.*;

class BackendTrialTest {
    static BenchmarkAdvisor.Row row(String backend,double avg,double low1,double low01,double spread){
        var s=new BenchmarkAdvisor.Setup("backend-trial-x","spin","fps-boost","balanced","render=default;f3=default;particles=default","","",backend);
        return new BenchmarkAdvisor.Row(s,avg,low1,low01,spread,Double.NaN);
    }
    static List<BenchmarkAdvisor.Row> runs(String b,double[][] v){
        var out=new ArrayList<BenchmarkAdvisor.Row>();for(var x:v)out.add(row(b,x[0],x[1],x[2],x[3]));return out;
    }
    interface Attempt{void run()throws Exception;}
    static boolean refused(Attempt a)throws Exception{try{a.run();return false;}catch(java.io.IOException e){return true;}}
    /** Make file impossible to replace or delete until closed: an open handle on Windows, a read-only folder elsewhere. */
    static AutoCloseable block(java.nio.file.Path file)throws Exception{
        if(System.getProperty("os.name").startsWith("Windows")){var in=new java.io.FileInputStream(file.toFile());return in;}
        var dir=file.getParent();var before=java.nio.file.Files.getPosixFilePermissions(dir);
        java.nio.file.Files.setPosixFilePermissions(dir,java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
        return ()->java.nio.file.Files.setPosixFilePermissions(dir,before);
    }
    static void failedRecovery(Engine.Profile prof,java.nio.file.Path settings,java.nio.file.Path saves)throws Exception{
        // The backend can't be written back: recovery throws (so launch, options and a new trial stop) and the record survives.
        BackendTrial.begin(prof,"abcd2",RenderBackend.OPENGL);
        RenderBackend.write(prof,RenderBackend.VULKAN);
        try(var held=block(settings)){
            assert refused(()->BackendTrial.recover(prof)):"recovery must fail while the settings can't be saved";
        }
        var props=Engine.read(settings);
        assert "abcd2".equals(props.getProperty(BackendTrial.REC_ID))&&"opengl".equals(props.getProperty(BackendTrial.REC_ORIGINAL)):props;
        // A new trial can't replace that record with the temporary backend.
        assert refused(()->BackendTrial.begin(prof,"abcd3",RenderBackend.VULKAN));
        assert "opengl".equals(Engine.read(settings).getProperty(BackendTrial.REC_ORIGINAL));
        assert BackendTrial.recover(prof)!=null&&RenderBackend.read(prof)==RenderBackend.OPENGL&&BackendTrial.recover(prof)==null;

        // The backend is restored but the world can't be deleted: launching may go on, and a backend chosen
        // afterwards is not reverted when the cleanup is retried.
        var world=saves.resolve(BackendTrial.worldName("abcd4"));var region=world.resolve("region");
        java.nio.file.Files.createDirectories(region);var chunk=java.nio.file.Files.writeString(region.resolve("r.0.0.mca"),"x");
        java.nio.file.Files.writeString(world.resolve(BackendTrial.TOKEN),"abcd4");
        BackendTrial.begin(prof,"abcd4",RenderBackend.OPENGL);
        RenderBackend.write(prof,RenderBackend.VULKAN);
        try(var held=block(chunk)){
            assert BackendTrial.recover(prof).contains("could not be cleaned up");
        }
        assert RenderBackend.read(prof)==RenderBackend.OPENGL&&java.nio.file.Files.exists(chunk);
        assert refused(()->BackendTrial.begin(prof,"abcd5",RenderBackend.OPENGL)); // still recorded, so no new trial yet
        RenderBackend.write(prof,RenderBackend.VULKAN); // the person's own choice
        assert BackendTrial.recover(prof)!=null&&java.nio.file.Files.notExists(world);
        assert RenderBackend.read(prof)==RenderBackend.VULKAN&&BackendTrial.recover(prof)==null;
    }
    /** A saved backend Vesper does not know is reported: no guess, and the record, backend and world stay. */
    static void unknownBackend(Engine.Profile prof,java.nio.file.Path settings,java.nio.file.Path saves)throws Exception{
        var world=saves.resolve(BackendTrial.worldName("abcd6"));java.nio.file.Files.createDirectories(world);
        java.nio.file.Files.writeString(world.resolve(BackendTrial.TOKEN),"abcd6");
        for(String odd:List.of("vulcan","VULKAN","")){
            var props=Engine.read(settings);props.setProperty("renderBackend","vulkan");
            props.setProperty(BackendTrial.REC_ID,"abcd6");props.setProperty(BackendTrial.REC_ORIGINAL,odd);Engine.save(settings,props);
            byte[] before=java.nio.file.Files.readAllBytes(settings);String said="";
            try{BackendTrial.recover(prof);}catch(java.io.IOException e){said=e.getMessage();}
            assert said.contains("\""+odd+"\"")&&said.contains(BackendTrial.REC_ORIGINAL):odd+": "+said;
            assert Arrays.equals(before,java.nio.file.Files.readAllBytes(settings))&&java.nio.file.Files.exists(world):odd;
        }
        // Once corrected, the same record is undone normally.
        var props=Engine.read(settings);props.setProperty(BackendTrial.REC_ORIGINAL,"vulkan");Engine.save(settings,props);
        assert BackendTrial.recover(prof)!=null&&RenderBackend.read(prof)==RenderBackend.VULKAN&&java.nio.file.Files.notExists(world);
        // A trial would set such a profile back to a guess, so it does not start.
        props=Engine.read(settings);props.setProperty("renderBackend","vulcan");Engine.save(settings,props);
        assert refused(()->BackendTrial.begin(prof,"abcd7",RenderBackend.OPENGL));
        assert "vulcan".equals(Engine.read(settings).getProperty("renderBackend"))&&!Engine.read(settings).containsKey(BackendTrial.REC_ID);
    }
    static final class FakeGame extends Process{
        final java.util.concurrent.CountDownLatch stopped=new java.util.concurrent.CountDownLatch(1);
        public java.io.OutputStream getOutputStream(){return java.io.OutputStream.nullOutputStream();}
        public java.io.InputStream getInputStream(){return java.io.InputStream.nullInputStream();}
        public java.io.InputStream getErrorStream(){return java.io.InputStream.nullInputStream();}
        public int waitFor()throws InterruptedException{stopped.await();return 1;}
        public int exitValue(){if(isAlive())throw new IllegalThreadStateException();return 1;}
        public void destroy(){stopped.countDown();}
        public boolean isAlive(){return stopped.getCount()>0;}
    }
    static void runLimit()throws Exception{
        // Preparation takes longer than the limit: the game that starts afterwards still gets the whole limit, then is stopped.
        var expired=new java.util.concurrent.atomic.AtomicInteger();
        var limit=new BackendTrial.RunLimit(300,expired::incrementAndGet);
        Thread.sleep(600);
        assert expired.get()==0;
        var game=new FakeGame();long from=System.nanoTime();
        javax.swing.SwingUtilities.invokeAndWait(()->limit.started(game));
        assert game.stopped.await(10,java.util.concurrent.TimeUnit.SECONDS):"a late game must still be stopped";
        assert System.nanoTime()-from>=250_000_000L&&expired.get()==1;
        // A game that ended in time is left alone.
        var quick=new FakeGame();var other=new BackendTrial.RunLimit(200,expired::incrementAndGet);
        javax.swing.SwingUtilities.invokeAndWait(()->{other.started(quick);other.stop();});
        Thread.sleep(500);
        assert quick.isAlive()&&expired.get()==1;
    }
    public static void main(String[] args)throws Exception{
        // Plan: one warm-up, then three runs per backend, interleaved so drift hits both.
        var plan=BackendTrial.plan();
        assert plan.size()==7&&plan.get(0).warmup()&&plan.stream().filter(BackendTrial.Step::warmup).count()==1;
        assert plan.stream().filter(s->!s.warmup()&&s.backend()==RenderBackend.OPENGL).count()==3;
        assert plan.stream().filter(s->!s.warmup()&&s.backend()==RenderBackend.VULKAN).count()==3;
        // Launch properties: all pass Game's filter; warm-up rows are kept apart from measured rows.
        for(var s:plan)BackendTrial.props("abc",s).forEach((k,v)->{assert Game.validBench(k,v):k+"="+v;});
        assert !BackendTrial.label("abc",plan.get(0)).equals(BackendTrial.label("abc",plan.get(1)));
        assert BackendTrial.label("abc",plan.get(1)).equals(BackendTrial.label("abc",plan.get(2))); // same label, backend column differs
        assert BackendTrial.props("abc12",plan.get(1)).get("vesper.bench.join").equals("vesper-backend-trial-abc12");
        assert "vesper-backend-trial-abc12".matches("vesper-backend-trial-[a-z0-9]{4,16}")&&!"vesper-backend-trial-../x".matches("vesper-backend-trial-[a-z0-9]{4,16}");
        assert !Game.validBench("java.home","x")&&!Game.validBench("vesper.bench.label","a b")&&!Game.validBench("vesper.bench.x","-Dfoo=1;rm");

        var gl=runs("opengl",new double[][]{{540,220,135,1.1},{548,224,138,1.1},{552,219,133,1.2}});
        // Clearly faster with better lows: VulkanMod.
        var vk=runs("vulkan",new double[][]{{1550,390,225,0.6},{1570,398,230,0.6},{1560,395,221,0.7}});
        var v=BackendTrial.decide(gl,vk,null);
        assert v.best()==RenderBackend.VULKAN&&v.clear():v;
        // Higher average but a worse 1% low: not recommended (smoothness counts, not just the average).
        var spiky=runs("vulkan",new double[][]{{900,190,90,2.0},{910,185,95,2.1},{905,200,92,2.2}});
        v=BackendTrial.decide(gl,spiky,null);
        assert v.best()==RenderBackend.OPENGL&&!v.clear():v;
        // Overlapping runs (e.g. both at an FPS cap): no clear difference, OpenGL suggested, nothing offered.
        var capped=runs("opengl",new double[][]{{143,120,90,0.4},{144,121,92,0.4},{144,119,91,0.4}});
        var cappedVk=runs("vulkan",new double[][]{{144,121,91,0.4},{143,122,93,0.4},{144,118,90,0.4}});
        v=BackendTrial.decide(capped,cappedVk,null);
        assert v.best()==RenderBackend.OPENGL&&!v.clear()&&v.headline().startsWith("No clear"):v;
        // One big outlier run is not "every run beat every run".
        var lucky=runs("vulkan",new double[][]{{1500,380,220,0.6},{530,215,130,1.1},{545,221,136,1.1}});
        v=BackendTrial.decide(gl,lucky,null);
        assert !v.clear():v;
        // OpenGL clearly faster: says so.
        v=BackendTrial.decide(vk.stream().map(r->row("opengl",r.average(),r.low1(),r.low01(),r.spread())).toList(),
            gl.stream().map(r->row("vulkan",r.average(),r.low1(),r.low01(),r.spread())).toList(),null);
        assert v.best()==RenderBackend.OPENGL&&v.clear():v;
        // A VulkanMod failure always means OpenGL, even with no Vulkan rows; too few runs never changes anything.
        v=BackendTrial.decide(gl,List.of(),"it stopped with exit code -1");
        assert v.best()==RenderBackend.OPENGL&&v.clear()&&v.headline().contains("did not finish"):v;
        v=BackendTrial.decide(gl,vk.subList(0,2),null);
        assert !v.clear():v;
        // Ownership: only this trial's tokened world is deleted; user worlds and untokened folders stay.
        var dir=java.nio.file.Files.createTempDirectory("trial").toRealPath();
        new Engine(dir);
        var prof=new Engine.Profile(dir,"Test","FPS Boost",Engine.MC,"Fabric");
        java.nio.file.Files.writeString(dir.resolve("vesper.properties"),"name=Test\nkind=FPS Boost\n");
        var saves=prof.game().resolve("saves");java.nio.file.Files.createDirectories(saves);
        var mine=saves.resolve(BackendTrial.worldName("abcd1"));java.nio.file.Files.createDirectories(mine.resolve("region"));
        var user=saves.resolve("My World");java.nio.file.Files.createDirectories(user);
        assert BackendTrial.owned(prof,"abcd1")==null; // no token yet: never deleted
        java.nio.file.Files.writeString(mine.resolve(BackendTrial.TOKEN),"other");
        assert BackendTrial.owned(prof,"abcd1")==null; // wrong token
        java.nio.file.Files.writeString(mine.resolve(BackendTrial.TOKEN),"abcd1");
        assert BackendTrial.owned(prof,"abcd1")!=null&&BackendTrial.owned(prof,"../x")==null;
        // Recovery after a closed launcher: backend restored, world removed, record cleared.
        RenderBackend.write(prof,RenderBackend.VULKAN);
        var settings=ProfileUpgrade.settings(prof.dir(),"vesper.properties");
        var props=Engine.read(settings);props.setProperty(BackendTrial.REC_ID,"abcd1");props.setProperty(BackendTrial.REC_ORIGINAL,"opengl");Engine.save(settings,props);
        assert BackendTrial.recover(prof)!=null;
        assert RenderBackend.read(prof)==RenderBackend.OPENGL;
        assert java.nio.file.Files.notExists(mine)&&java.nio.file.Files.isDirectory(user);
        assert Engine.read(settings).getProperty(BackendTrial.REC_ID)==null&&BackendTrial.recover(prof)==null;
        // A failed warm-up can leave a folder without an ownership token.
        java.nio.file.Files.createDirectory(mine);
        props=Engine.read(settings);props.setProperty(BackendTrial.REC_ID,"abcd1");Engine.save(settings,props);
        assert BackendTrial.recover(prof).contains(mine.getFileName().toString());
        assert java.nio.file.Files.isDirectory(mine)&&BackendTrial.recover(prof)==null;
        // A crashed warm-up still gets marked on process exit, before normal recovery.
        BackendTrial.markWarmup(prof,"abcd1");
        props=Engine.read(settings);props.setProperty(BackendTrial.REC_ID,"abcd1");Engine.save(settings,props);
        assert BackendTrial.recover(prof)!=null;
        assert java.nio.file.Files.notExists(mine)&&java.nio.file.Files.isDirectory(user);
        failedRecovery(prof,settings,saves);
        unknownBackend(prof,settings,saves);
        runLimit();
        // A benchmark launch never quick-plays a stale world; a normal launch still does (the choice is used once).
        Game.quickPlayWorld="My World";
        assert Game.takeQuickPlayWorld(true)==null&&Game.quickPlayWorld==null;
        Game.quickPlayWorld="My World";
        assert "My World".equals(Game.takeQuickPlayWorld(false))&&Game.quickPlayWorld==null;
        System.out.println("BackendTrialTest passed");
    }
}
