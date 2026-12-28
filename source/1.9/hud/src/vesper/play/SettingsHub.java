package vesper.play;
import static vesper.play.VesperScreenId.*;

import java.util.*;
import java.util.function.*;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.PlayLayout.Box;

/** Settings draft belongs to this screen. Never mutate Options during drag or search. */
final class SettingsHub extends VesperSettingsShell {
    private final List<Row> rows=new ArrayList<>();
    private final List<PlayButton> dynamic=new ArrayList<>();
    private final List<String> sections=List.of("Appearance","GAMEPLAY","Controls","Chat","Accessibility","Language","Skin",
        "VISUALS","Video","Shaders","HUD & Look","Resource Packs","AUDIO","Sound","MULTIPLAYER & SOCIAL","Online","Social",
        "VESPER ENGINE","Performance","Profiles","Compatibility","Cosmetics");
    private final Map<String,VesperScreenId> pages=Map.of("Controls",CONTROLS_HUB,"Chat",CHAT_SETTINGS,"Accessibility",ACCESSIBILITY_OPTIONS,
        "Language",LANGUAGE_SELECT,"Skin",SKIN_CUSTOMIZATION,"Video",VIDEO_SETTINGS,"Resource Packs",RESOURCE_PACKS,"Sound",SOUND_OPTIONS,"Online",ONLINE_OPTIONS);
    private boolean heading(String s){return s.equals(s.toUpperCase(Locale.ROOT));}
    private void route(VesperScreenId id){VesperScreenRouter.open(id,this);}
    private static Object original(class_7172<?> o){return ((vesper.play.mixin.OptionDefault)(Object)o).vesperDefault();}
    private static String pretty(Object v){
        String s=String.valueOf(v).toLowerCase(Locale.ROOT).replace('_',' ');
        return s.isEmpty()?s:Character.toUpperCase(s.charAt(0))+s.substring(1);
    }
    boolean inside(VesperScreenId id){
        if(id==MOD_CONFIG){select("Video","General");return true;}
        var target=SettingsRoutes.resolve(id);
        if(target!=null){
            if(target.tab().equals("Mouse")&&VesperScreenRouter.vanilla(MOUSE_SETTINGS))route(MOUSE_SETTINGS);
            else select(target.section(),target.tab());
            return true;
        }
        if(id==KEY_BINDS){
            select("Controls","General");
            if(field_22787.field_1755==this){method_25395(null);mount(new VesperKeybindsPanel(this));}
            return true;
        }
        if(id==RESOURCE_PACKS||id==LANGUAGE_SELECT||id==TELEMETRY_INFO||id==CREDITS){
            select(switch(id){case RESOURCE_PACKS->"Resource Packs";case LANGUAGE_SELECT->"Language";case TELEMETRY_INFO->"Online";default->"Appearance";},"General");
            provider(()->{
                var child=VesperScreenRouter.nativeScreen(id,this);
                if(child instanceof class_429)unavailable();
                else if(child!=null)mount(child);
            });
            return true;
        }
        return false;
    }
    void unavailable(){warning="Provider unavailable · check Compatibility";refresh();}
    private void packs(){
        if(!category.equals("Shaders")&&!VesperScreenRouter.vanilla(IRIS_SHADERS))select("Shaders","General");
        openPacks();
    }
    private void openPacks(){
        if(VesperScreenRouter.vanilla(IRIS_SHADERS)){leave();route(IRIS_SHADERS);return;}
        try{
            var t=Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen");
            var page=(class_437)t.getConstructor(class_437.class).newInstance(this);
            VesperScreenRouter.show(IRIS_SHADERS,this,page);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            mods.entrySet().stream().filter(f->f.getKey().toLowerCase(Locale.ROOT).contains("iris"))
                .findFirst().ifPresentOrElse(f->f.getValue().run(),this::unavailable);
        }
    }
    private void extra(){
        var o=field_22787.field_1690;
        new VesperDropdownRow("Video","Advanced","Preset",o.method_75329(),0);
        var win=field_22787.method_22683();var monitor=win.method_20831();
        if(monitor!=null&&monitor.method_1621()>0){
            var modes=new ArrayList<class_319>();
            for(int i=0;i<monitor.method_1621();i++)modes.add(monitor.method_1620(i));
            int selected=win.method_4511().map(v->modes.indexOf(v)+1).orElse(0);
            new VesperSliderRow("Video","Advanced","Fullscreen Resolution",0,selected,0,modes.size(),1,"",value->{
                int i=(int)value;
                var current=win.method_20831();
                if(current==null||current!=monitor)throw new IllegalStateException("Monitor changed");
                win.method_4505(i==0?Optional.empty():Optional.of(modes.get(i-1)));
                win.method_4475();
            }){
                @Override String display(){
                    int n=(int)number();if(n==0)return "Current";
                    var m=modes.get(n-1);return m.method_1668()+"×"+m.method_1669()+" @ "+m.method_1671();
                }
            };
        }
        new VesperToggleRow("Video","Advanced","Fullscreen",o.method_42447(),false);
        new VesperDropdownRow("Video","Advanced","Reduce FPS",o.method_61970(),0);
        new VesperDropdownRow("Video","Advanced","Chunk Builder",o.method_41798(),0);
        new VesperToggleRow("Video","Advanced","Smooth Lighting",o.method_41792(),true);
        new VesperDropdownRow("Video","Advanced","Clouds",o.method_42528(),0);
        new VesperSliderRow("Video","Advanced","Biome Blend",o.method_41805(),2,0,7,1,"blend");
        new VesperSliderRow("Video","Advanced","Mipmap Levels",o.method_42563(),4,0,4,1,"");
        var iris=IrisDistance.detect();
        if(iris!=null)try{
            int n=iris.read();
            if(n>=0&&n<=32)new VesperSliderRow("Video","Advanced","Shadow Distance",12,n,0,32,1," chunks",v->iris.write((int)v));
        }catch(IllegalAccessException ignored){}
        boolean shaders=net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris");
        if(shaders){
            new Link("Video","Advanced","Shader Packs...",this::packs);
            new Link("Shaders","Shader Packs...",this::packs);
        }else{
            new Link("Video","Advanced","Shaders · Iris not installed",()->select("Shaders","General"));
            new Link("Shaders","Iris not installed · Open shaderpacks folder",()->{
                var folder=net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
                Thread.ofVirtual().start(()->{try{java.nio.file.Files.createDirectories(folder);class_156.method_668().method_673(folder.toUri());}
                    catch(Exception e){System.err.println(e);}});
            });
        }
        for(var channel:class_3419.values())if(channel!=class_3419.field_15250&&channel!=class_3419.field_15253)
            new VesperSliderRow("Sound","Mixer",pretty(channel),o.method_45578(channel),1.,0,1,.01,"%");
        new VesperToggleRow("Sound","Mixer","Directional Audio",o.method_42444(),false);
        new VesperToggleRow("Controls","Mouse","Raw Mouse Input",o.method_41807(),true);
        new VesperToggleRow("Controls","Mouse","Invert X",o.method_72706(),false);
        new VesperToggleRow("Controls","Mouse","Invert Y",o.method_42438(),false);
        new VesperToggleRow("Controls","Mouse","Discrete Scrolling",o.method_42439(),false);
        new VesperSliderRow("Controls","Mouse","Wheel Sensitivity",o.method_41806(),1.,.01,10,.01,"wheel");
        new VesperToggleRow("Controls","General","Toggle Sneak",o.method_42449(),false);
        new VesperToggleRow("Chat","Advanced","Chat Colors",o.method_42427(),true);
        new VesperToggleRow("Chat","Advanced","Prompt Before Links",o.method_42431(),true);
        new VesperDropdownRow("Chat","Advanced","Visibility",o.method_42539(),0);
        new VesperSliderRow("Chat","Advanced","Opacity",o.method_42542(),1.,0,1,.01,"%");
        new VesperSliderRow("Chat","Advanced","Width",o.method_42556(),1.,0,1,.01,"%");
        new VesperSliderRow("Chat","Advanced","Line Spacing",o.method_42546(),0.,0,1,.01,"%");
        new VesperSliderRow("Accessibility","Effects","FOV Effects",o.method_42454(),1.,0,1,.01,"%");
        new VesperSliderRow("Accessibility","Effects","Screen Effects",o.method_42453(),1.,0,1,.01,"%");
        new VesperSliderRow("Accessibility","Effects","Darkness",o.method_42472(),1.,0,1,.01,"%");
        new VesperToggleRow("Language","Fonts","Japanese Glyphs",o.method_57018(),false);
        new VesperToggleRow("Online","Privacy","Realms Notifications",o.method_42440(),true);
        new VesperToggleRow("Online","Privacy","Only Secure Chat",o.method_44026(),false);
        new VesperToggleRow("Online","Privacy","Hide Matched Names",o.method_42451(),true);
        for(var part:class_1664.values())new VesperToggleRow("Skin","Layers",pretty(part),true,o.method_32594(part),v->o.method_1635(part,(boolean)v));
    }
    private final class StyleRow extends Row {
        final boolean global;
        StyleRow(VesperScreenId id){
            super(id==null?"Appearance":"Compatibility","General",id==null?"Interface Style":id.name().toLowerCase(Locale.ROOT).replace('_',' '),
              id==null?InterfaceStyle.VESPER_SLEEK:InterfaceStyle.INHERIT,
              id==null?MenuLook.choices().globalInterfaceStyle():MenuLook.choices().override(id),
              v->{if(id==null)MenuLook.choices().global((InterfaceStyle)v);else MenuLook.choices().setOverride(id,(InterfaceStyle)v);});
            global=id==null;
        }
        @Override String display(){return switch((InterfaceStyle)value){case VESPER_SLEEK->"Vesper Sleek";case VANILLA_MC->"Vanilla MC";default->"Inherit";};}
        @Override void activate(){change(InterfaceStyle.values()[(((InterfaceStyle)value).ordinal()+1)%(global?2:3)]);}
    }
    private String category="Video",tab="General",query="";
    private int side,left,width,first,offset,tabStart,capacity,total;
    private class_342 search;
    private PlayButton apply,discard;
    private VesperSettingCard drag;
    private VesperDropdownRow popup;
    private Map<String,Runnable> mods;
    SettingsHub(class_437 home){super(home);}

    private abstract class Row {
        final String group,page,name;
        final Object initial;
        Object saved,value;
        final Consumer<Object> writer;
        Row(String group,String page,String name,Object initial,Object current,Consumer<Object> writer){
            this.group=group;this.page=page;this.name=name;this.initial=initial;
            this.saved=this.value=current;this.writer=writer;rows.add(this);
        }
        boolean dirty(){return !Objects.equals(saved,value);}
        void change(Object val){value=val;updateButtons();}
        void activate(){change(!Boolean.TRUE.equals(value));}
        String display(){return Boolean.TRUE.equals(value)?"On":"Off";}
    }
    @SuppressWarnings("unchecked")
    private static <T> void write(class_7172<T> option,Object value){option.method_41748((T)value);}
    private class VesperToggleRow extends Row {
        VesperToggleRow(String group,String page,String name,Object reset,Object value,Consumer<Object> write){
            super(group,page,name,reset,value,write);
        }
        VesperToggleRow(String group,String page,String name,class_7172<?> option,boolean reset){
            super(group,page,name,original(option),option.method_41753(),v->write(option,v));
        }
    }
    private final class VesperSegmentedRow extends Row {
        VesperSegmentedRow(String group,MenuChoices.Surface s){
            super(group,"General","Vesper "+s.label,false,MenuLook.choices().vesper(s),
                v->MenuLook.choices().set(s,(boolean)v?MenuChoices.Look.VESPER:MenuChoices.Look.VANILLA));
        }
    }
    private final class VesperDropdownRow extends Row {
        final Object[] choices;final String[] labels;
        VesperDropdownRow(String group,String page,String name,class_7172<?> option,int reset,String... labels){
            super(group,page,name,original(option),option.method_41753(),v->write(option,v));
            this.choices=((Enum<?>)value).getDeclaringClass().getEnumConstants();
            this.labels=Arrays.stream(choices).map(SettingsHub::pretty).toArray(String[]::new);
        }
        @Override String display(){return labels[((Enum<?>)value).ordinal()]+" ▾";}
        @Override void activate(){popup=this;refresh();}
    }
    private class VesperSliderRow extends Row {
        final double min,max,step;final String unit;
        VesperSliderRow(String group,String page,String name,Number reset,Number current,double min,double max,double step,String unit,Consumer<Object> write){
            super(group,page,name,reset,current,write);this.min=min;this.max=max;this.step=step;this.unit=unit;
        }
        VesperSliderRow(String group,String page,String name,class_7172<?> option,Number reset,double min,double max,double step,String unit){
            super(group,page,name,original(option),option.method_41753(),v->write(option,v));
            this.min=min;this.max=max;this.step=step;this.unit=unit;
        }
        double number(){return ((Number)value).doubleValue();}
        void adjust(double n){
            double next=Math.clamp(min+Math.round((n-min)/step)*step,min,max);
            if(saved instanceof Integer)change((int)Math.round(next));else change(next);
        }
        @Override String display(){
            int n=(int)number();
            if(unit.equals("blend"))return n==0?"Off":(2*n+1)+"×"+(2*n+1);
            if(unit.equals("wheel"))return String.format(Locale.ROOT,"%.2f",number());
            if(unit.equals("%"))return Math.round(number()*100)+"%";
            if(unit.equals("sens"))return Math.round(number()*200)+"%";
            if(unit.equals("x")&&n==0)return "Auto";
            if(unit.equals(" FPS")&&n==260)return "Unlimited";
            if(unit.equals("°")&&n==110)return "Quake Pro";
            return n+unit;
        }
    }
    private final class Link extends Row {
        final Runnable open;
        Link(String group,String label,Runnable open){this(group,"General",label,open);}
        Link(String group,String page,String label,Runnable open){super(group,page,label,null,null,null);this.open=open;}
        @Override void activate(){open.run();}
        @Override String display(){return "→";}
    }
    private void register(){
        rows.clear();
        var o=field_22787.field_1690;
        new VesperSliderRow("Video","General","FOV",o.method_41808(),70,30,110,1,"°");
        new VesperSliderRow("Video","General","Render Distance",o.method_42503(),12,2,32,1," chunks");
        new VesperSliderRow("Video","General","Simulation Distance",o.method_42510(),12,5,32,1," chunks");
        new VesperSliderRow("Video","General","Brightness",o.method_42473(),.5,0,1,.01,"%");
        new VesperSliderRow("Video","General","GUI Scale",o.method_42474(),0,0,Math.max(1,field_22787.method_22683().method_4476(0,field_22787.method_1573())),1,"x");
        new VesperToggleRow("Video","General","VSync",o.method_42433(),true);
        new VesperSliderRow("Video","General","Max Framerate",o.method_42524(),120,10,260,10," FPS");
        new VesperToggleRow("Video","General","View Bobbing",o.method_42448(),true);
        new VesperDropdownRow("Video","General","Attack Indicator",o.method_42565(),1,"Off","Crosshair","Hotbar");
        new VesperToggleRow("Video","Quality","Entity Shadows",o.method_42435(),true);
        new VesperDropdownRow("Video","Quality","Particles",o.method_42475(),0,"All","Decreased","Minimal");
        new VesperSliderRow("Video","Performance","Entity Distance",o.method_42517(),1.,.5,5,.25,"%");
        new VesperToggleRow("Video","Advanced","Autosave Indicator",o.method_42452(),true);
        new VesperSliderRow("Sound","General","Master Volume",o.method_45578(class_3419.field_15250),1.,0,1,.01,"%");
        new VesperSliderRow("Sound","General","Music",o.method_45578(class_3419.field_15253),1.,0,1,.01,"%");
        new VesperSliderRow("Controls","General","Sensitivity",o.method_42495(),.5,0,1,.005,"sens");
        new VesperToggleRow("Controls","General","Auto Jump",o.method_42423(),false);
        new VesperToggleRow("Controls","General","Toggle Sprint",o.method_42450(),false);
        new VesperDropdownRow("Skin","General","Main Hand",o.method_42552(),1,"Left","Right");
        new VesperToggleRow("Accessibility","General","Subtitles",o.method_42443(),false);
        new VesperToggleRow("Accessibility","General","Hide Lightning Flashes",o.method_41784(),false);
        new VesperToggleRow("Language","General","Force Unicode Font",o.method_42437(),false);
        new VesperSliderRow("Chat","General","Chat Scale",o.method_42554(),1.,0,1,.01,"%");
        new VesperToggleRow("Chat","General","Chat Links",o.method_42429(),true);
        new VesperToggleRow("Online","General","Allow Server Listing",o.method_42441(),true);
        extra();
        new StyleRow(null);
        for(var id:VesperScreenId.values())new StyleRow(id);
        for(var surface:MenuChoices.Surface.values())if(VesperScreenId.of(surface)==null)new VesperSegmentedRow("Compatibility",surface);
        new Link("Appearance","Menu look · Theme and backgrounds",()->mount(new MenuLookScreen(this)));
        new Link("Appearance","Credits",()->route(CREDITS));
        new Link("Cosmetics","Open Wardrobe",()->route(WARDROBE));
        new Link("HUD & Look","Open HUD editor",()->mount(vesper.hud.Menu.shortcut()));
        new Link("HUD & Look","Menu look",()->mount(new MenuLookScreen(this)));
        new Link("Performance","Video performance",()->select("Video","Performance"));
        new Link("Profiles","Manage profiles in the launcher · open profile folder",()->class_156.method_668().method_673(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().toUri()));
        new Link("Social","Open Social",()->VesperScreenRouter.open(SOCIAL_HUB,home));
        pages.forEach((name,id)->new Link(name,"More · "+name,()->route(id)));
        new Link("Controls","Mouse settings",()->route(MOUSE_SETTINGS));
        new Link("Controls","Key Binds",()->route(KEY_BINDS));
        new Link("Language","Font settings",()->route(FONT_SETTINGS));
        new Link("Online","Telemetry information",()->route(TELEMETRY_INFO));
        mods.forEach((name,open)->new Link("Video",name,open));
    }
    @Override protected void method_25426(){
        method_37067();dynamic.clear();nav();
        if(mods==null)mods=ModTabs.detect(this);
        if(!saving&&(rows.isEmpty()||rows.stream().noneMatch(Row::dirty))){
            register();
            if(pages.containsKey(category)&&VesperScreenRouter.vanilla(pages.get(category))){category="Appearance";tab="General";}
        }
        side=Math.clamp(field_22789/5,104,154);left=side+14;width=field_22789-left-10;
        action(9,35,side-10,17,"← Settings",this::method_25419);
        search=method_37063(new class_342(field_22793,9,56,side-10,17,class_2561.method_43470("Search settings")));
        search.method_47404(class_2561.method_43470("Search settings"));search.method_1852(query);
        search.method_1863(s->{closeCanvas();warning="";query=s;offset=0;popup=null;refresh();});
        apply=action(left+width-44,58,44,17,"Apply",this::commit);
        discard=action(left+width-94,58,47,17,"Discard",()->{rows.forEach(r->r.value=r.saved);popup=null;refresh();});
        viewport(left,95,width,field_22790-104);refresh();
    }
    private void select(String group,String page){
        var id=group.equals("Shaders")&&net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")?IRIS_SHADERS:pages.get(group);
        if(id==IRIS_SHADERS&&VesperScreenRouter.vanilla(id)){leave();route(id);return;}
        if(id!=null&&VesperScreenRouter.vanilla(id)){leave();route(id);return;}
        closeCanvas();warning="";category=group;tab=page;offset=0;popup=null;
        if(!query.isEmpty())search.method_1852("");
        tabStart=Math.max(0,tabs().indexOf(tab));
        int pos=sections.indexOf(group);
        if(pos<first||pos>=first+sideCount())first=Math.max(0,pos-1);
        refresh();
    }
    private void updateButtons(){
        boolean dirty=rows.stream().anyMatch(Row::dirty);
        apply.field_22763=apply.primary=discard.field_22763=dirty;
    }
    @Override void leave(){
        if(saving)return;
        saving=true;
        try{
        int mip=field_22787.field_1690.method_42563().method_41753();
        boolean vanilla=false,vesper=false,resize=false;
        for(Row r:rows)if(r.dirty()){
            if(r instanceof VesperSegmentedRow||r instanceof StyleRow)vesper=true;else vanilla=true;
            resize|=r.name.equals("GUI Scale")||r.name.equals("Force Unicode Font");
            try{r.writer.accept(r.value);r.saved=r.value;}
            catch(RuntimeException|LinkageError e){warning="Could not apply "+r.name;System.err.println(warning+" "+e);}
        }
        if(vesper)MenuLook.save();
        if(vanilla)field_22787.field_1690.method_1640();
        int now=field_22787.field_1690.method_42563().method_41753();
        if(now!=mip){field_22787.method_24041(now);field_22787.method_1513();}
        if(resize)field_22787.method_15993();
        }finally{saving=false;}
    }
    private boolean saving;
    private void commit(){
        popup=null;warning="";leave();
        if(VesperScreenRouter.vanilla(OPTIONS_HUB)){VesperScreenRouter.open(OPTIONS_HUB,home);return;}
        if(warning.isEmpty())register();
        if(pages.containsKey(category)&&VesperScreenRouter.vanilla(pages.get(category)))select("Appearance","General");
        else refresh();
    }
    private PlayButton add(int x,int y,int w,int h,String label,Runnable run){
        PlayButton b=action(x,y,w,h,label,run);dynamic.add(b);return b;
    }
    private List<String> tabs(){
        List<String> result=new ArrayList<>();
        for(Row r:rows)if(r.group.equals(category)&&!result.contains(r.page))result.add(r.page);
        if(result.remove("General"))result.addFirst("General");
        if(category.equals("Video"))result.addAll(mods.keySet());
        return result;
    }
    private int sideCount(){return Math.max(1,(field_22790-88)/18);}
    @Override void refresh(){
        if(dynamic.contains(method_25399()))method_25395(null);
        dynamic.forEach(this::method_37066);dynamic.clear();drag=null;updateButtons();
        first=Math.clamp(first,0,Math.max(0,sections.size()-sideCount()));
        for(int i=first;i<Math.min(sections.size(),first+sideCount());i++){
            String s=sections.get(i);
            if(heading(s))continue;
            add(9,78+18*(i-first),side-10,16,s,()->select(s,"General")).selected=s.equals(category)&&query.isBlank();
        }
        var style=rows.stream().filter(r->r instanceof StyleRow sr&&sr.global).findFirst().orElseThrow();
        add(left,77,width-54,15,"Interface Style · "+style.display(),()->{
            if(embedded())closeCanvas();
            style.activate();refresh();
        }).tip("Change default style · Apply to save");
        add(left+width-51,77,51,15,"Reset",()->{
            for(Row r:rows)if(r.group.equals(category)&&r.initial!=null)r.change(r.initial);
            refresh();
        }).tip("Reset "+category+" · Apply to save").field_22763=!embedded()&&query.isBlank()&&rows.stream().anyMatch(r->r.group.equals(category)&&r.initial!=null);
        if(embedded()){
            add(left,35,Math.min(120,width),17,"← "+category,this::backCanvas);
            apply.field_22763=discard.field_22763=false;return;
        }
        int x=left;
        if(query.isBlank()){
            var all=tabs();tabStart=Math.clamp(tabStart,0,all.size()-1);
            if(tabStart>0){add(x,35,16,17,"‹",()->{tabStart--;refresh();});x+=19;}
            for(int i=tabStart;i<all.size();i++){
                String t=all.get(i);
                int w=Math.min(width-40,field_22793.method_1727(t)+14);
                if(x+w>left+width-18){add(left+width-16,35,16,17,"›",()->{tabStart++;refresh();});break;}
                var b=add(x,35,w,17,t,()->{
                    if(t.equals("Mouse")&&VesperScreenRouter.vanilla(MOUSE_SETTINGS))route(MOUSE_SETTINGS);
                    else if(t.equals("Fonts")&&VesperScreenRouter.vanilla(FONT_SETTINGS))route(FONT_SETTINGS);
                    else if(mods.containsKey(t)){mods.get(t).run();}
                    else {tab=t;popup=null;offset=0;refresh();}
                });
                b.selected=t.equals(tab);x+=w+3;
            }
        }else add(x,35,Math.min(106,width),17,"Clear search",()->search.method_1852(""));
        if(popup!=null){
            var p=popup;
            for(int i=0;i<p.labels.length;i++){
                int n=i;
                add(left+(i%2)*(width/2),96+(i/2)*18,width/2-2,16,p.labels[i],()->{p.change(p.choices[n]);popup=null;refresh();}).selected=p.value==p.choices[i];
            }
            add(left,96+((p.labels.length+1)/2)*18,width,16,"Cancel",()->{popup=null;refresh();});return;
        }
        String q=query.strip().toLowerCase(Locale.ROOT);
        int cols=width>=368?2:1,cell=(width+6)/cols-6;
        int stride=Scene.compact()?31:35;
        capacity=Math.max(1,(field_22790-101)/stride);
        List<List<Row>> lines=new ArrayList<>();
        for(Row r:rows){
            if(!q.isEmpty()&&((r.page.equals("Mouse")&&VesperScreenRouter.vanilla(MOUSE_SETTINGS))||(r.page.equals("Fonts")&&VesperScreenRouter.vanilla(FONT_SETTINGS))))continue;
            if(!q.isEmpty()&&pages.containsKey(r.group)&&VesperScreenRouter.vanilla(pages.get(r.group))&&!(r instanceof Link))continue;
            if(q.isEmpty()?(!r.group.equals(category)||!r.page.equals(tab)||mods.containsKey(r.name)):
                 !(r.group+" "+r.page+" "+r.name).toLowerCase(Locale.ROOT).contains(q))continue;
            if(lines.isEmpty()||lines.getLast().size()==cols||r.name.equals("Fullscreen Resolution")||lines.getLast().getFirst().name.equals("Fullscreen Resolution")||lines.getLast().getFirst().name.equals("FOV"))lines.add(new ArrayList<>());
            lines.getLast().add(r);
        }
        total=lines.size();offset=Math.clamp(offset,0,Math.max(0,total-capacity));
        for(int i=offset;i<Math.min(total,offset+capacity);i++){
            var line=lines.get(i);int y=95+stride*(i-offset);
            for(int j=0;j<line.size();j++){
                Row r=line.get(j);int bx=left+j*(cell+6),w=(line.size()==1?width:cell);
                boolean reset=r.initial!=null;
                var b=new VesperSettingCard(new Box(bx,y,w-(reset?20:0),stride-4),r);
                dynamic.add(method_37063(b));
                if(reset)add(bx+w-18,y+(stride-22)/2,18,18,"↺",()->r.change(r.initial)).tip("Reset "+r.name);
            }
        }
    }
    private final class VesperSettingCard extends PlayButton {
        final SettingsHub.Row row;
        private float position;private long last;
        VesperSettingCard(Box b,SettingsHub.Row r){super(b,r.name,()->{if(r instanceof VesperSliderRow s)s.adjust(s.number()+s.step);else r.activate();});row=r;position=Boolean.TRUE.equals(r.value)?1:0;tip(r.group+" / "+r.page+" / "+r.name);}
        @Override String spoken(){return row.name+", "+row.display();}
        void adjust(double mx){
            var slider=(VesperSliderRow)row;
            slider.adjust(slider.min+(slider.max-slider.min)*(mx-method_46426()-7)/(method_25368()-14));
        }
        @Override public void method_25348(class_11909 click,boolean twice){
            if(row instanceof VesperSliderRow){drag=this;adjust(click.comp_4798());}
            else if(row instanceof VesperSegmentedRow)row.change(click.comp_4798()>=method_46426()+method_25368()-24);
            else super.method_25348(click,twice);
        }
        @Override protected void method_75752(class_332 g,int mx,int my,float delta){
            int x=method_46426(),y=method_46427(),w=method_25368(),right=x+w-6;
            g.method_44379(x,y,x+w,y+method_25364());
            try{
                base(g);
                int accent=Scene.accent();
                String value=fit(row.display(),Math.max(32,w/2-4));
                int n=font().method_1727(value);
                boolean slider=row instanceof VesperSliderRow,seg=row instanceof VesperSegmentedRow;
                int ty=y+(slider?3:9);
                g.method_25303(font(),fit(row.name,w-(seg?54:row instanceof VesperToggleRow?38:n+17)),x+6,ty,ink(false));
                if(seg){
                    Paint.round(g,right-40,y+7,40,17,0x60808080);
                    Paint.round(g,right-40+((boolean)row.value?21:0),y+7,19,17,accent);
                    g.method_25303(font(),"Off",right-39,y+11,ink(false));g.method_25303(font(),"On",right-16,y+11,ink(false));
                }else if(row instanceof VesperToggleRow){
                    Paint.round(g,right-23,y+9,23,12,(boolean)row.value?accent:0x90808080);
                    long now=System.nanoTime();
                    float target=(boolean)row.value?1:0;
                    position+= (target-position)*(Scene.get("reduced",0,1)==1?1:1-(float)Math.exp(-22e-9*(now-last)));
                    last=now;
                    Paint.round(g,right-21+Math.round(11*position),y+11,8,8,0xffffffff);
                }else g.method_25303(font(),value,right-n,ty,ink(true));
                if(row instanceof VesperSliderRow s){
                    int pos=x+7+(int)Math.round((w-14)*Math.clamp((s.number()-s.min)/(s.max-s.min),0.,1.));
                    g.method_25294(x+7,y+20,right,y+22,0x80808080);g.method_25294(x+7,y+20,pos,y+22,accent);
                    int color=ink(false);
                    for(int j=-3;j<=3;j++){int span=Math.abs(j)==3?1:Math.abs(j)==2?2:3;
                        g.method_25294(pos-span,y+21+j,pos+span+1,y+22+j,color);}
                }
                if(row.dirty())g.method_25294(x,y+5,x+2,y+26,accent);
            }finally{g.method_44380();}
        }
    }
    @Override public boolean method_25401(double x,double y,double dx,double dy){
        if(canvasScroll(x,y,dx,dy))return true;
        int d=(int)Math.signum(dy==0?-dx:-dy);
        if(x<left)first+=d;else if(y<56)tabStart+=d;else if(popup==null)offset+=d;
        refresh();return true;
    }
    @Override public boolean method_25403(class_11909 click,double dx,double dy){
        if(drag==null)return super.method_25403(click,dx,dy);
        drag.adjust(click.comp_4798());return true;
    }
    @Override public boolean method_25406(class_11909 click){drag=null;return super.method_25406(click);}
    @Override public boolean method_25404(class_11908 key){
        if(canvasKey(key))return true;
        int k=key.comp_4795();
        if(k==256&&popup!=null){popup=null;refresh();return true;}
        if(method_25399() instanceof VesperSettingCard b&&b.row instanceof VesperSliderRow s&&(k==263||k==262)){
            s.adjust(s.number()+(k==263?-s.step:s.step));return true;
        }
        if(k==266||k==267){int d=k==266?-1:1;if(method_25399() instanceof PlayButton b&&b.method_46426()<left)first+=d*sideCount();else offset+=d*capacity;refresh();return true;}
        return super.method_25404(key);
    }
    @Override public void method_25420(class_332 g,int x,int y,float dt){
        super.method_25420(g,x,y,dt);
        surface(g,5,30,side-2,field_22790-35);surface(g,left-5,30,width+10,field_22790-35);
        for(int i=first;i<Math.min(sections.size(),first+sideCount());i++)if(heading(sections.get(i)))label(g,sections.get(i),12,82+(i-first)*18,side-14);
        if(!warning.isEmpty())label(g,warning,left,61,width-96);
        if(!embedded()&&total==0&&popup==null)label(g,"No matching settings",left,100,width);
        String source=!pages.containsKey(category)?"Vesper":"Vanilla";
        if(warning.isEmpty())label(g,popup!=null?popup.name:query.isBlank()?category+" · "+source:"Search results",left,62,width-97);
        for(var b:dynamic)if(b.selected&&b.method_46427()==35)g.method_25294(b.method_46426(),52,b.method_46426()+b.method_25368(),54,Scene.accent());
    }
    @Override public void method_25394(class_332 g,int x,int y,float dt){super.method_25394(g,x,y,dt);}
}
