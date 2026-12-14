package sonder.hud;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

public final class Layout {
    enum Widget { FPS, PING, CPS, EFFECTS, ARMOR, COORDS, KEYS, FACING, SCOREBOARD, SPEED, PLAYERS, ADDRESS, HEARTS, SATURATION, SPRINT, CLOCK }
    static final Layout INSTANCE=new Layout(FabricLoader.getInstance().getConfigDir().resolve("vesper-hud.properties"));
    final Path file;
    final Properties values=new Properties();
    final Set<String> hidden=new HashSet<>();
    final double[][] positions=new double[Widget.values().length][2];
    final int[] scales=new int[Widget.values().length];
    static final Set<String> OFF_BY_DEFAULT=Set.of("ARMOR","COORDS","KEYS","FACING","SPEED","PLAYERS","ADDRESS","HEARTS","SATURATION","SPRINT","CLOCK");
    Layout(Path file){
        this.file=file;
        Path saved=Files.exists(file)?file:file.resolveSibling("sonder-hud.properties");
        if(Files.isRegularFile(saved))try(var in=Files.newInputStream(saved)){values.load(in);}catch(IOException|IllegalArgumentException ex){System.err.println("Vesper HUD settings: "+ex.getMessage());}
        readGeometry();
        for(String id:values.getProperty("hidden","").split(","))if(!id.isBlank())hidden.add(id);
    }
    public boolean flag(String key){return Boolean.parseBoolean(values.getProperty(key,OFF_BY_DEFAULT.contains(key)?"false":"true"));}
    void toggle(String key){values.setProperty(key,Boolean.toString(!flag(key)));}
    static double limit(double n){return Double.isFinite(n)?Math.max(0,Math.min(n,1)):0;}
    void readGeometry(){
        for(var w:Widget.values()){
            for(int i=0;i<2;i++){
                String value=values.getProperty(w+(i==0?".x":".y"));
                double position=Double.NaN;
                if(value!=null)try{position=limit(Double.parseDouble(value));}catch(NumberFormatException ignored){}
                positions[w.ordinal()][i]=position;
            }
            int scale=100;
            try{scale=Math.clamp(Integer.parseInt(values.getProperty(w+".scale","100")),50,200);}catch(NumberFormatException ignored){}
            scales[w.ordinal()]=scale;
        }
    }
    int pos(Widget w,String axis,int range,int initial){
        double position=positions[w.ordinal()][axis.equals("x")?0:1];
        int span=Math.max(0,range);
        return Double.isNaN(position)?Math.clamp(initial,0,span):(int)Math.round(position*span);
    }
    void place(Widget w,String axis,int value,int range){
        double position=limit((double)value/Math.max(1,range));
        positions[w.ordinal()][axis.equals("x")?0:1]=position;
        values.setProperty(w+"."+axis,Double.toString(position));
    }
    int percent(Widget w){return scales[w.ordinal()];}
    void resize(Widget w,int steps){
        int scale=Math.clamp(percent(w)+steps*10,50,200);
        scales[w.ordinal()]=scale;
        values.setProperty(w+".scale",Integer.toString(scale));
    }
    boolean customBoard(){return percent(Widget.SCOREBOARD)!=100||values.containsKey("SCOREBOARD.x")||values.containsKey("SCOREBOARD.y");}
    void reset(){values.clear();hidden.clear();readGeometry();}
    String layoutName(){return values.getProperty("layout","Main");}
    void cycleLayout(){
        var names=List.of("Main","PvP","SMP");
        String current=layoutName(), next=names.get((names.indexOf(current)+1)%names.size());
        values.setProperty("hidden",String.join(",",hidden));
        var active=new Properties();
        for(String key:values.stringPropertyNames())
            if(!key.startsWith("saved.")&&!key.equals("layout"))active.setProperty(key,values.getProperty(key));
        String backup="saved."+current+".", target="saved."+next+".";
        values.keySet().removeIf(key->key.toString().startsWith(backup));
        for(String key:active.stringPropertyNames())values.setProperty(backup+key,active.getProperty(key));
        if(values.containsKey(target+"hidden")){
            for(String key:active.stringPropertyNames())values.remove(key);
            for(String key:new ArrayList<>(values.stringPropertyNames()))
                if(key.startsWith(target))values.setProperty(key.substring(target.length()),values.getProperty(key));
        }
        values.setProperty("layout",next);hidden.clear();
        for(String id:values.getProperty("hidden","").split(","))if(!id.isBlank())hidden.add(id);
        readGeometry();save();
    }
    void save(){
        try{Files.createDirectories(file.getParent());Path tmp=Files.createTempFile(file.getParent(),"vesper-hud",".tmp");
            try{values.setProperty("hidden",String.join(",",new TreeSet<>(hidden)));try(var out=Files.newOutputStream(tmp)){values.store(out,"Vesper HUD");}
                try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(tmp);}
        }catch(IOException ex){System.err.println("Vesper HUD save: "+ex.getMessage());}
    }
}
