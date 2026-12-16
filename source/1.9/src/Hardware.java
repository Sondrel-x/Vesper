import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.regex.*;

/**
 * What this computer has, read once per session in the background: CPU, cores,
 * RAM, graphics chips (with video memory and integrated or dedicated), OS, the
 * Java that runs the launcher and the display refresh rate. Presets use it to
 * pick settings; nothing here leaves the computer.
 */
final class Hardware {
    record GpuInfo(String name,long vramMb,boolean integrated){
        String label(){return name+(vramMb>0?" · "+(vramMb>=1024?Math.round(vramMb/1024.0)+" GB":vramMb+" MB"):"")+(integrated?" (integrated)":"");}
    }
    record Info(String cpu,int cores,long ramGb,List<GpuInfo> gpus,String os,String arch,int java,int refreshHz,boolean laptop){
        GpuInfo bestGpu(){
            return gpus.stream().max(Comparator.comparing((GpuInfo g)->!g.integrated()).thenComparingLong(GpuInfo::vramMb)).orElse(null);
        }
        boolean dedicated(){var g=bestGpu();return g!=null&&!g.integrated();}
        boolean appleSilicon(){return os.toLowerCase(Locale.ROOT).startsWith("mac")&&arch.equals("aarch64");}
        /** 0 = low end, 1 = mid range, 2 = high end. */
        int tier(){
            var g=bestGpu();
            boolean strongGpu=appleSilicon()?ramGb>=16:g!=null&&!g.integrated()&&(g.vramMb()==0||g.vramMb()>=6000);
            boolean weakGpu=!appleSilicon()&&(g==null||g.integrated());
            if(cores>=8&&ramGb>=16&&strongGpu)return 2;
            if(cores<=4||ramGb<8||weakGpu&&ramGb<16)return 0;
            return 1;
        }
        String tierName(){return switch(tier()){case 2->"High end";case 1->"Mid range";default->"Entry level";};}
        /** Distant terrain needs memory and a real GPU to stay smooth. */
        boolean distantTerrainOk(){return ramGb>=8&&cores>=4&&(dedicated()||appleSilicon());}
        List<String> lines(){
            var out=new ArrayList<String>();
            out.add(cpu+" · "+cores+" threads");
            out.add(ramGb+" GB memory");
            if(gpus.isEmpty())out.add("Graphics: not detected");
            for(var g:gpus)out.add(g.label());
            out.add(os+" ("+arch+") · Java "+java+(refreshHz>0?" · "+refreshHz+" Hz display":"")+(laptop?" · laptop":""));
            return out;
        }
    }

    private static volatile CompletableFuture<Info> pending;
    /** Starts detection (once) and returns the result when it is ready. */
    static CompletableFuture<Info> detect(){
        var p=pending;
        if(p==null)synchronized(Hardware.class){
            if(pending==null)pending=CompletableFuture.supplyAsync(Hardware::read);
            p=pending;
        }
        return p;
    }
    /** The result if detection already finished, else null. */
    static Info now(){var p=detect();return p.isDone()&&!p.isCompletedExceptionally()?p.join():null;}

    static Info read(){
        String osName=System.getProperty("os.name","");
        String os=osName.startsWith("Windows")?"Windows":osName.startsWith("Mac")?"macOS "+System.getProperty("os.version",""):osName;
        String arch=System.getProperty("os.arch","");
        int cores=Runtime.getRuntime().availableProcessors();
        long ram=Tuning.systemMemoryGb();
        String cpu="CPU";List<GpuInfo> gpus=new ArrayList<>();
        try{
            if(osName.startsWith("Windows")){cpu=windowsCpu();gpus=windowsGpus();}
            else if(osName.startsWith("Mac")){cpu=run("sysctl","-n","machdep.cpu.brand_string").strip();gpus=macGpus(run("system_profiler","SPDisplaysDataType"));}
            else{cpu=linuxCpu();gpus=linuxGpus();}
        }catch(Exception ignored){ /* Keep what we have. */ }
        if(cpu.isBlank())cpu="CPU";
        return new Info(cpu,cores,ram,gpus,os,arch,Runtime.version().feature(),refreshRate(),Battery.present());
    }
    static int refreshRate(){
        try{
            if(GraphicsEnvironment.isHeadless())return 0;
            int best=0;
            for(var d:GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()){
                int r=d.getDisplayMode().getRefreshRate();
                if(r!=DisplayMode.REFRESH_RATE_UNKNOWN)best=Math.max(best,r);
            }
            return best;
        }catch(Exception e){return 0;}
    }

    static String run(String... cmd)throws IOException,InterruptedException{
        var pb=new ProcessBuilder(cmd).redirectErrorStream(true);
        var proc=pb.start();
        var out=new ByteArrayOutputStream();
        var reader=CompletableFuture.runAsync(()->{try(var in=proc.getInputStream()){in.transferTo(out);}catch(IOException ignored){}});
        if(!proc.waitFor(8,TimeUnit.SECONDS)){proc.destroyForcibly();throw new IOException("Timed out: "+cmd[0]);}
        try{reader.get(2,TimeUnit.SECONDS);}catch(Exception ignored){}
        return out.toString(StandardCharsets.UTF_8);
    }

    // ---- Windows -------------------------------------------------------------
    static String windowsCpu()throws Exception{
        return run("powershell","-NoProfile","-NonInteractive","-Command","(Get-CimInstance Win32_Processor | Select-Object -First 1).Name").strip();
    }
    static List<GpuInfo> windowsGpus()throws Exception{
        // AdapterRAM stops at 4 GB, so read the driver's 64-bit memory size from the registry where it exists.
        String script="$k='HKLM:\\SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}';"
            +"$m=@{};Get-ChildItem $k -ErrorAction SilentlyContinue|ForEach-Object{$p=Get-ItemProperty $_.PSPath -ErrorAction SilentlyContinue;"
            +"if($p.DriverDesc -and $p.'HardwareInformation.qwMemorySize'){$m[$p.DriverDesc]=[int64]$p.'HardwareInformation.qwMemorySize'}};"
            +"Get-CimInstance Win32_VideoController|ForEach-Object{$v=$m[$_.Name];if(-not $v){$v=[int64]$_.AdapterRAM};$_.Name+'|'+$v}";
        return windowsParse(run("powershell","-NoProfile","-NonInteractive","-Command",script));
    }
    static List<GpuInfo> windowsParse(String out){
        var gpus=new ArrayList<GpuInfo>();
        for(String line:out.split("\\R")){
            int bar=line.lastIndexOf('|');if(bar<=0)continue;
            String name=line.substring(0,bar).strip();long bytes=0;
            try{bytes=Long.parseLong(line.substring(bar+1).strip());}catch(NumberFormatException ignored){}
            if(name.isEmpty()||virtual(name))continue;
            gpus.add(new GpuInfo(name,bytes/(1024*1024),integrated(name)));
        }
        return gpus;
    }

    // ---- macOS ---------------------------------------------------------------
    static List<GpuInfo> macGpus(String out){
        var gpus=new ArrayList<GpuInfo>();
        String name=null;long vram=0;
        for(String raw:out.split("\\R")){
            String line=raw.strip();
            if(line.startsWith("Chipset Model:")){
                if(name!=null)gpus.add(new GpuInfo(name,vram,integrated(name)));
                name=line.substring(14).strip();vram=0;
            }else if(line.startsWith("VRAM")&&line.contains(":")){
                vram=sizeMb(line.substring(line.indexOf(':')+1));
            }
        }
        if(name!=null)gpus.add(new GpuInfo(name,vram,integrated(name)));
        return gpus;
    }

    // ---- Linux ---------------------------------------------------------------
    static String linuxCpu()throws IOException{
        for(String line:Files.readAllLines(Path.of("/proc/cpuinfo")))
            if(line.startsWith("model name"))return line.substring(line.indexOf(':')+1).strip();
        return "CPU";
    }
    static List<GpuInfo> linuxGpus(){
        var gpus=new ArrayList<GpuInfo>();
        try(var cards=Files.newDirectoryStream(Path.of("/sys/class/drm"),"card[0-9]")){
            for(Path card:cards){
                Path dev=card.resolve("device");
                String vendor=readOr(dev.resolve("vendor")).strip();
                long vram=0;
                try{vram=Long.parseLong(readOr(dev.resolve("mem_info_vram_total")).strip())/(1024*1024);}catch(NumberFormatException ignored){}
                String name=lspciName(dev);
                if(name.isEmpty())name=switch(vendor){case "0x10de"->"NVIDIA GPU";case "0x1002"->"AMD GPU";case "0x8086"->"Intel graphics";default->"GPU "+vendor;};
                // AMD APUs report a small carve-out as VRAM; treat under 1 GB on AMD as integrated.
                boolean igpu=integrated(name)||vendor.equals("0x8086")&&!name.toLowerCase(Locale.ROOT).contains("arc a")||vendor.equals("0x1002")&&vram>0&&vram<1024;
                gpus.add(new GpuInfo(name,vram,igpu));
            }
        }catch(IOException ignored){}
        return gpus;
    }
    static String lspciName(Path dev){
        try{
            String slot=dev.toRealPath().getFileName().toString();
            String out=run("lspci","-s",slot);
            int colon=out.indexOf(": ");
            return colon<0?"":out.substring(colon+2).strip().replaceAll("\\s*\\(rev [0-9a-f]+\\)$","");
        }catch(Exception e){return "";}
    }
    static String readOr(Path p){try{return Files.readString(p);}catch(IOException e){return "";}}

    // ---- Shared --------------------------------------------------------------
    static long sizeMb(String text){
        var m=Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*(GB|MB)",Pattern.CASE_INSENSITIVE).matcher(text);
        if(!m.find())return 0;
        double v=Double.parseDouble(m.group(1));
        return Math.round(m.group(2).equalsIgnoreCase("GB")?v*1024:v);
    }
    static boolean virtual(String name){
        String n=name.toLowerCase(Locale.ROOT);
        return n.contains("basic display")||n.contains("basic render")||n.contains("remote display")||n.contains("parsec")||n.contains("virtual")||n.contains("meta virtual monitor");
    }
    /** Integrated graphics share system memory with the CPU. */
    static boolean integrated(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.startsWith("apple m")||n.contains("apple m"))return true;
        if(n.contains("intel")&&(n.contains("uhd")||n.contains("hd graphics")||n.contains("iris")||n.matches(".*intel\\(r\\) graphics.*")||n.contains("arc graphics")))return true;
        if((n.contains("amd")||n.contains("radeon"))&&!n.matches(".*\\b(rx|pro|r9|r7|hd [0-9]{4})\\b.*")&&(n.contains("radeon(tm) graphics")||n.contains("radeon graphics")||n.matches(".*radeon\\s*(vega|[0-9]{3}m).*")))return true;
        return false;
    }
}
