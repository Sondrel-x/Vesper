import com.google.gson.*;
import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.jar.JarFile;

final class Catalog {
    static final String MR="https://api.modrinth.com/v2/";
    record Hit(String id,String name,String summary,String web,String icon){
        Hit(String id,String name,String summary,String web){this(id,name,summary,web,"");}
        public String toString(){return name;}}
    record Artifact(String filename,String url,String alg,String hash){}
    final Engine engine;final Engine.Profile profile;final boolean packs;
    record Release(String id,String label,String channel,String date){public String toString(){return label+"   ·   "+channel+"   "+date;}}
    List<Release> versions(String id)throws Exception{
        var data=Net.get(MR+"project/"+id+"/version?game_versions="+Net.enc(Net.JSON.toJson(List.of(profile.version())))+(packs?"":"&loaders="+Net.enc("[\"fabric\"]")));
        var result=new ArrayList<Release>();for(var entry:data.getAsJsonArray()){
            var v=entry.getAsJsonObject();String date=Net.str(v,"date_published");
            result.add(new Release(Net.str(v,"id"),Net.str(v,"version_number"),Net.str(v,"version_type"),date.substring(0,Math.min(10,date.length()))));
        }return result;
    }
    Catalog(Engine e,Engine.Profile p,boolean packs){engine=e;profile=p;this.packs=packs;}
    String type(){return packs?"resourcepack":"mod";}
    // Browser filters. Sort values are Modrinth's search indexes.
    static final String[] SORTS={"relevance","downloads","follows","newest","updated"};
    static final String[] SORT_NAMES={"Most relevant","Most downloaded","Most followed","Newest","Recently updated"};
    static final String[] MOD_CATEGORIES={"All","optimization","utility","decoration","adventure","magic","technology","storage","worldgen","food","library"};
    static final String[] PACK_CATEGORIES={"All","16x","32x","64x","128x","simplistic","realistic","themed","combat","gui","audio","fonts"};
    String sort="relevance",category="All";boolean clientOnly;
    List<Hit> search(String query)throws Exception{
        List<Hit> hits=new ArrayList<>();
        var facets=new ArrayList<List<String>>();facets.add(List.of("project_type:"+type()));facets.add(List.of("versions:"+profile.version()));if(!packs)facets.add(List.of("categories:fabric"));
        if(!category.equals("All"))facets.add(List.of("categories:"+category));
        if(clientOnly&&!packs)facets.add(List.of("client_side:required","client_side:optional"));
        var response=Net.get(MR+"search?limit=40&index="+sort+"&query="+Net.enc(query)+"&facets="+Net.enc(Net.JSON.toJson(facets))).getAsJsonObject();
        for(var el:response.getAsJsonArray("hits")){var o=el.getAsJsonObject();hits.add(new Hit(Net.str(o,"project_id"),Net.str(o,"title"),Net.str(o,"description"),"https://modrinth.com/"+type()+"/"+Net.str(o,"slug"),Net.str(o,"icon_url")));}
        return hits;
    }
    void resolve(String id,String version,Map<String,Artifact> files,Set<String> seen)throws Exception{
        if(!seen.add(id+(version==null?"":"/"+version)))return;
        if(!packs&&version==null){
            var controls=Engine.read(Content.stateFile(profile));
            for(var m:engine.chosen(profile,engine.extras(profile)))if(m.id().equals(id)){
                if(!Content.active(controls,m.file()))throw new IOException(m.file()+" is disabled or removed. Restore the preset entry in Settings or enable its switch.");
                return;
            }
        }
        JsonObject v;
        if(version==null){var a=Net.get(MR+"project/"+id+"/version?game_versions="+Net.enc("[\""+profile.version()+"\"]")+(packs?"":"&loaders="+Net.enc("[\"fabric\"]"))).getAsJsonArray();if(a.isEmpty())throw new IOException("No compatible version for "+id);
            v=a.asList().stream().map(JsonElement::getAsJsonObject).filter(o->"release".equals(Net.str(o,"version_type"))).findFirst().orElse(a.get(0).getAsJsonObject());
        }else v=Net.get(MR+"version/"+version).getAsJsonObject();
        var file=v.getAsJsonArray("files").asList().stream().map(JsonElement::getAsJsonObject).filter(o->o.get("primary").getAsBoolean()).findFirst().orElse(v.getAsJsonArray("files").get(0).getAsJsonObject());
        var artifact=new Artifact(Net.str(file,"filename"),Net.str(file,"url"),"SHA-512",Net.str(file.getAsJsonObject("hashes"),"sha512"));
        if(files.containsKey(id)&&!files.get(id).equals(artifact))throw new IOException("Dependencies request conflicting versions of "+id);files.put(id,artifact);
        for(var el:v.getAsJsonArray("dependencies")){var d=el.getAsJsonObject();if("required".equals(Net.str(d,"dependency_type"))){String dep=Net.str(d,"project_id"),ver=Net.str(d,"version_id");if(dep.isBlank()&&!ver.isBlank())dep=Net.str(Net.get(MR+"version/"+ver).getAsJsonObject(),"project_id");if(!dep.isBlank())resolve(dep,ver.isBlank()?null:ver,files,seen);}}
    }
    static String modId(Path f)throws IOException{try(var z=new JarFile(f.toFile())){var entry=z.getEntry("fabric.mod.json");if(entry==null)throw new IOException("Expected a Fabric mod: "+f.getFileName());try(var in=new InputStreamReader(z.getInputStream(entry),java.nio.charset.StandardCharsets.UTF_8)){return Net.str(JsonParser.parseReader(in).getAsJsonObject(),"id");}}}
    String install(Hit hit,String version,Consumer<String> progress)throws Exception{
        return install(hit,version,progress,false);
    }
    String install(Hit hit,String version,Consumer<String> progress,boolean repairing)throws Exception{
        var files=new LinkedHashMap<String,Artifact>();resolve(hit.id(),version,files,new HashSet<>());
        return installFiles(files,progress,repairing);
    }
    // Updates Modrinth add-ons the user installed. Preset mods follow the tested set instead.
    String updateAll(Consumer<String> progress)throws Exception{
        var state=Engine.read(Content.stateFile(profile));var presetIds=new HashSet<String>();
        if(!packs)for(var m:engine.chosen(profile,engine.extras(profile)))presetIds.add(m.id());
        int updated=0,checked=0;var failed=new ArrayList<String>();
        for(var item:Content.list(engine,profile,packs)){
            String source=state.getProperty("source/"+item.name(),"");if(!source.startsWith("mr/"))continue;
            String id=source.substring(3);if(presetIds.contains(id))continue;checked++;
            try{
                progress.accept("Checking "+item.name());
                var newest=versions(id).stream().filter(r->"release".equals(r.channel())).findFirst();if(newest.isEmpty())continue;
                var files=new LinkedHashMap<String,Artifact>();resolve(id,newest.get().id(),files,new HashSet<>());
                var main=files.get(id);if(main==null||main.filename().equals(item.name()))continue;
                installFiles(files,progress,false);updated++;state=Engine.read(Content.stateFile(profile));
            }catch(Exception ex){failed.add(item.name());}
        }
        if(checked==0)return "No Modrinth "+(packs?"packs":"mods")+" to update. Preset mods update with Vesper.";
        return (updated==0?"Everything is up to date.":"Updated "+updated+" of "+checked+".")+(failed.isEmpty()?"":" Could not update: "+String.join(", ",failed)+".");
    }
    void installPerformance(Engine.Mod mod,Consumer<String> progress)throws Exception{
        if(packs||!profile.hud())throw new IOException("Requires Fabric "+Engine.MC);
        var files=new LinkedHashMap<String,Artifact>();
        var presets=engine.chosen(profile,engine.extras(profile));
        var controls=Engine.read(Content.stateFile(profile));
        var pending=new ArrayDeque<Engine.Mod>();pending.add(mod);
        while(!pending.isEmpty()){
            var m=pending.remove();
            if(files.containsKey(m.id()))continue;
            var managed=presets.stream().filter(x->x.id().equals(m.id())).findFirst();
            if(managed.isPresent()){
                if(!Content.active(controls,managed.get().file()))throw new IOException("Enable "+managed.get().file()+" first.");
                continue;
            }
            // Keep user-installed dependency versions. Fabric checks version ranges on launch.
            if(!m.id().equals(mod.id())){
                String file=controls.getProperty("file/mr/"+m.id());
                if(file!=null&&Files.isRegularFile(profile.game().resolve("mods").resolve(file))){
                    if(!Content.active(controls,file))throw new IOException("Enable "+file+" first.");
                    continue;
                }
                if(file!=null&&Files.isRegularFile(Content.parked(profile,file)))throw new IOException("Enable "+file+" first.");
            }
            files.put(m.id(),new Artifact(m.file(),m.url(),"SHA-512",m.hash()));
            for(String id:m.deps())pending.add(engine.catalog.stream().filter(x->x.id().equals(id)).findFirst()
                .orElseThrow(()->new IOException("Missing dependency "+id)));
        }
        if(!files.isEmpty())installFiles(files,progress,false);
    }
    private String installFiles(Map<String,Artifact> files,Consumer<String> progress,boolean repairing)throws Exception{
        Engine.checkSettings(profile);
        Path dest=profile.game().resolve(packs?"resourcepacks":"mods");Files.createDirectories(dest);
        Path stage=Files.createTempDirectory(dest,".vesper-install-");var backups=new LinkedHashMap<Path,Path>();var created=new ArrayList<Path>();
        var state=Engine.read(Content.stateFile(profile));var items=Content.list(engine,profile,packs);var presets=engine.chosen(profile,engine.extras(profile));
        var activePacks=Content.enabledPacks(profile);String oldPack=null,newPack=null;
        try{
            // Verify all downloads before moving installed files.
            for(var entry:files.entrySet()){
                var f=entry.getValue();if(!f.filename().matches("[^/\\\\:]+")||!f.filename().toLowerCase(Locale.ROOT).endsWith(packs?".zip":".jar"))throw new IOException("Unsupported filename.");
                Path tmp=stage.resolve(f.filename());if(Files.exists(tmp))throw new IOException("Conflicting download filenames.");
                progress.accept("Downloading "+f.filename());if(packs)Net.download(f.url(),tmp,f.alg(),f.hash());
                else ModDownload.install(engine,new ModDownload.Request(f.filename(),f.hash(),-1,List.of(f.url())),tmp,repairing);
                if(packs){if(!Packs.folder(tmp).equals("resourcepacks"))throw new IOException("Expected a resource pack.");}else modId(tmp);
            }
            Engine.checkSettings(profile); // again after the downloads
            for(var entry:files.entrySet()){
                var f=entry.getValue();String id=entry.getKey();Path tmp=stage.resolve(f.filename());String fabric=packs?"":modId(tmp);
                String project="mr/"+id;String old=state.getProperty("file/"+project,"");Engine.Mod preset=null;
                if(!packs)for(var m:presets)if(m.id().equals(id)||m.file().equals(old)){preset=m;old=m.file();break;}
                if(old.isEmpty()&&!packs)for(var item:items){Path path=Files.exists(item.file(profile))?item.file(profile):Content.parked(profile,item.name());
                    if(ProfileUpgrade.isHud(item.name()))continue;
                    try{if(Files.isRegularFile(path)&&fabric.equals(modId(path))){old=item.name();break;}}
                    catch(IOException|RuntimeException unrelated){/* Launch validation reports unreadable mods. */}}
                if(!packs&&preset==null)for(var m:presets)if(m.file().equals(old)){preset=m;break;}
                if(old.isEmpty()&&packs&&files.size()==1){
                    // Recognize older installs by their provider filenames when there is no receipt yet.
                    var known=Net.get(MR+"project/"+id+"/version?game_versions="+Net.enc(Net.JSON.toJson(List.of(profile.version())))).getAsJsonArray();
                    var names=new HashSet<String>();for(var v:known)for(var candidate:v.getAsJsonObject().getAsJsonArray("files"))names.add(Net.str(candidate.getAsJsonObject(),"filename"));
                    var matches=items.stream().filter(i->names.contains(i.name())).toList();if(matches.size()==1)old=matches.get(0).name();
                }
                if(!old.isEmpty()&&!Path.of(old).getFileName().toString().equals(old))throw new IOException("Invalid installed filename.");
                boolean disabled=!packs&&"disabled".equals(state.getProperty("mods/"+old));
                Path target=disabled?Content.parked(profile,f.filename()):dest.resolve(f.filename());Files.createDirectories(target.getParent());
                Path previous=old.isEmpty()?null:disabled&&!Files.exists(dest.resolve(old))?Content.parked(profile,old):dest.resolve(old);
                if(Files.exists(target)&&!target.equals(previous)&&Files.mismatch(tmp,target)!=-1)throw new IOException("A different file already uses "+f.filename());
                if(previous!=null&&Files.isRegularFile(previous)&&(!previous.equals(target)||Files.mismatch(tmp,previous)!=-1)){
                    Path backup=Files.createTempFile(stage,"old",".bak");Files.move(previous,backup,StandardCopyOption.REPLACE_EXISTING);backups.put(previous,backup);}
                if(!Files.exists(target)){Files.move(tmp,target);created.add(target);}
                if(preset!=null){
                    var override=new Engine.Mod(preset.group(),preset.slug(),preset.id(),f.filename(),Engine.hash(target),f.url(),preset.deps());
                    state.setProperty("override/"+preset.id(),Net.JSON.toJson(override));
                }
                if(!old.isEmpty()&&!old.equals(f.filename())){state.remove("source/"+old);state.remove("mods/"+old);}
                if(!packs){if(disabled)state.setProperty("mods/"+f.filename(),"disabled");else state.remove("mods/"+f.filename());}
                if(packs&&!old.equals(f.filename())&&activePacks.contains("file/"+old)){oldPack=old;newPack=f.filename();}
                state.setProperty("source/"+f.filename(),project);state.setProperty("file/"+project,f.filename());
            }
            if(oldPack!=null){Content.setPack(profile,newPack,true);Content.setPack(profile,oldPack,false);}
            Engine.save(Content.stateFile(profile),state);return "Installed in "+profile.name()+".";
        }catch(Exception ex){
            for(var path:created)Files.deleteIfExists(path);for(var backup:backups.entrySet())Files.move(backup.getValue(),backup.getKey());
            if(oldPack!=null){Content.setPack(profile,oldPack,true);if(!activePacks.contains("file/"+newPack))Content.setPack(profile,newPack,false);}throw ex;
        }finally{try(var paths=Files.list(stage)){for(var path:paths.toList())Files.deleteIfExists(path);}Files.deleteIfExists(stage);}
    }
    /** The mod check after the player installed or updated mods here. Packs have nothing to check. */
    String checked(String result){return packs?result:ModManager.auto(engine,profile,ModManager.RunPoint.PROFILE_CHANGE).after(result);}
    void open(Vesper app)throws Exception{open(app,null);}
    void open(Vesper app,Hit initial)throws Exception{
        if(!app.editable(profile))return;
        var installed=new HashSet<String>();
        var prefs=Engine.read(Content.stateFile(profile));
        var presetIds=new HashMap<String,String>();if(!packs)for(var mod:engine.chosen(profile,engine.extras(profile)))presetIds.put(mod.file(),mod.id());
        for(var item:Content.list(engine,profile,packs)){
            String source=prefs.getProperty("source/"+item.name(),"");
            if(source.startsWith("mr/"))installed.add(source.substring(3));else if(presetIds.containsKey(item.name()))installed.add(presetIds.get(item.name()));
        }
        var panel=new JPanel(new BorderLayout(8,8));panel.setBorder(new javax.swing.border.EmptyBorder(14,14,14,14));
        var bar=new JPanel(new BorderLayout(6,6));var input=Look.search();var search=Vesper.button("Search",true);bar.add(input);bar.add(search,BorderLayout.EAST);
        input.putClientProperty("JTextField.placeholderText",packs?"Search resource packs":"Search Fabric mods");
        var filters=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));filters.setOpaque(false);
        var sortBox=new JComboBox<>(SORT_NAMES);var categoryBox=new JComboBox<>(packs?PACK_CATEGORIES:MOD_CATEGORIES);
        categoryBox.setRenderer(new DefaultListCellRenderer(){public java.awt.Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean sel,boolean f){String t=String.valueOf(v);return super.getListCellRendererComponent(l,t.isEmpty()?t:Character.toUpperCase(t.charAt(0))+t.substring(1),i,sel,f);}});
        var clientBox=new JCheckBox("Works on the client");clientBox.setOpaque(false);clientBox.setToolTipText("Hide server-only mods");
        filters.add(Vesper.label("Sort",12,false));filters.add(sortBox);filters.add(Vesper.label("Category",12,false));filters.add(categoryBox);if(!packs)filters.add(clientBox);
        bar.add(filters,BorderLayout.SOUTH);var heading=new JPanel(new BorderLayout(0,8));heading.setOpaque(false);
        var title=new JPanel(new BorderLayout());title.setOpaque(false);title.add(Vesper.label("Browse Modrinth",26,true));
        var back=Vesper.action("Back to profile",()->{app.studio.page="Add-ons";app.activeTab=packs?1:0;app.refresh();},app);title.add(back,BorderLayout.EAST);heading.add(title,BorderLayout.NORTH);heading.add(Vesper.label(profile.name()+"    /    "+profile.loader()+" "+profile.version()+"    /    "+(packs?"Resource packs":"Mods"),13,false));heading.add(bar,BorderLayout.SOUTH);panel.add(heading,BorderLayout.NORTH);
        var model=new DefaultListModel<Hit>();var list=new JList<>(model);var results=Look.scroll(list);panel.add(results);
        var checked=new LinkedHashSet<Hit>();
        list.setFixedCellHeight(70);list.setCellRenderer((l,h,i,on,focus)->{
            var cell=new JPanel(new BorderLayout(10,0));cell.setBorder(BorderFactory.createEmptyBorder(5,10,5,10));cell.setBackground(on?app.side.tint(28):Look.surface);
            var tick=new JCheckBox();tick.setSelected(checked.contains(h));tick.setOpaque(false);var leading=new JPanel(new BorderLayout(5,0));leading.setOpaque(false);leading.add(tick,BorderLayout.WEST);var badge=new JLabel(ProjectIcons.get(h));if(badge.getIcon()==null)badge.setText(h.name().isEmpty()?"?":h.name().substring(0,1));badge.setHorizontalAlignment(SwingConstants.CENTER);badge.setPreferredSize(new Dimension(44,44));leading.add(badge);cell.add(leading,BorderLayout.WEST);
            var words=new JPanel(new GridLayout(2,1));words.setOpaque(false);words.add(Vesper.label(h.name(),16,true));words.add(Vesper.label(h.summary(),12,false));cell.add(words);var quick=Vesper.button(installed.contains(h.id())?"Added":"Add",!installed.contains(h.id()));quick.setPreferredSize(new Dimension(70,32));quick.setEnabled(!installed.contains(h.id()));cell.add(quick,BorderLayout.EAST);return cell;
        });
        Consumer<Hit> quickAdd=hit->{
            if(app.busy||installed.contains(hit.id())||!app.editable(profile))return;
            app.work("Adding "+hit.name()+"…",updates->{var available=versions(hit.id());if(available.isEmpty())throw new IOException("No compatible version.");var chosen=available.stream().filter(v->v.channel().equals("release")).findFirst().orElse(available.get(0));String result=checked(install(hit,chosen.id(),updates));SwingUtilities.invokeLater(()->{installed.add(hit.id());list.repaint();});return result;});
        };
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"),"installSelected");list.getActionMap().put("installSelected",new AbstractAction(){
            public void actionPerformed(java.awt.event.ActionEvent event){var hit=list.getSelectedValue();if(hit!=null)quickAdd.accept(hit);}
        });
        Runnable mark=()->{Hit h=list.getSelectedValue();if(h!=null){if(!checked.remove(h))checked.add(h);list.repaint();}};
        list.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent ev){int i=list.locationToIndex(ev.getPoint());if(i<0||!list.getCellBounds(i,i).contains(ev.getPoint()))return;if(ev.getX()<40)mark.run();else if(ev.getX()>=list.getWidth()-80)quickAdd.accept(model.get(i));}});
        list.getInputMap().put(KeyStroke.getKeyStroke("SPACE"),"mark");list.getActionMap().put("mark",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent ev){mark.run();}});
        var detail=app.studio.card();detail.setPreferredSize(new Dimension(255,230));detail.setBorder(BorderFactory.createEmptyBorder(16,12,16,12));
        var project=Vesper.label("Project",18,true);detail.add(project,BorderLayout.NORTH);
        var msg=new JTextArea();msg.setLineWrap(true);msg.setWrapStyleWord(true);msg.setEditable(false);msg.setOpaque(false);detail.add(Look.scroll(msg));
        var buttons=Vesper.row();var install=Vesper.button("Install checked",false);var site=Vesper.button("Project page",false);var all=Vesper.button("Select all",false);
        all.addActionListener(a->{checked.addAll(Collections.list(model.elements()));list.repaint();});var clear=Vesper.button("Clear",false);clear.addActionListener(a->{checked.clear();list.repaint();});
        buttons.add(all);buttons.add(clear);buttons.add(install);panel.add(buttons,BorderLayout.SOUTH);
        var releases=new JComboBox<Release>();var add=Vesper.button("Install version",true);var picker=new JPanel(new GridLayout(0,1,0,6));picker.setOpaque(false);add.setEnabled(false);
        picker.add(Vesper.label("Compatible version",13,true));picker.add(releases);picker.add(add);picker.add(site);detail.add(picker,BorderLayout.SOUTH);panel.add(detail,BorderLayout.WEST);
        list.addListSelectionListener(a->{if(a.getValueIsAdjusting())return;var hit=list.getSelectedValue();releases.removeAllItems();add.setEnabled(false);project.setText(hit==null?"Project":hit.name());if(hit==null)return;
            msg.setText(hit.summary());new SwingWorker<List<Release>,Void>(){
                protected List<Release> doInBackground()throws Exception{return versions(hit.id());}
                protected void done(){
                    if(!hit.equals(list.getSelectedValue()))return;
                    try{var rows=get();for(var v:rows)releases.addItem(v);add.setEnabled(list.isEnabled()&&!rows.isEmpty());
                        if(rows.isEmpty())msg.setText("No compatible files.");
                    }catch(Exception ex){msg.setText(Vesper.message(ex));}
                }
            }.execute();
        });
        add.addActionListener(a->{var hit=list.getSelectedValue();var release=(Release)releases.getSelectedItem();if(hit==null||release==null||!app.editable(profile))return;
            for(var control:List.of(list,releases,add,install,search,input))control.setEnabled(false);app.busy=true;
            background(()->checked(install(hit,release.id(),s->SwingUtilities.invokeLater(()->msg.setText(s)))),result->{installed.add(hit.id());list.repaint();msg.setText(result);},msg,()->{
                for(var control:List.of(list,releases,add,install,search,input))control.setEnabled(true);app.busy=false;app.safe(app::refresh);});
        });
        int[] revision={0};
        var debounce=new javax.swing.Timer(300,null);debounce.setRepeats(false);
        Runnable lookup=()->{
            debounce.stop();
            if(!input.isEnabled()||app.studio.browser!=panel)return;
            int request=++revision[0];String term=input.getText().strip();
            model.clear();msg.setText("Searching…");
            new SwingWorker<List<Hit>,Void>(){
                protected List<Hit> doInBackground()throws Exception{return search(term);}
                protected void done(){
                    if(request!=revision[0]||app.studio.browser!=panel)return;
                    try{var hits=get();for(var hit:hits){model.addElement(hit);ProjectIcons.load(hit,list);}
                        if(hits.isEmpty())msg.setText("No matching "+profile.version()+" files.");else list.setSelectedIndex(0);
                    }catch(Exception ex){msg.setText(Vesper.message(ex));}
                }
            }.execute();
        };
        debounce.addActionListener(a->lookup.run());
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            void changed(){revision[0]++;model.clear();msg.setText("Searching…");debounce.restart();}
            public void insertUpdate(javax.swing.event.DocumentEvent e){changed();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){changed();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){changed();}
        });
        search.addActionListener(a->lookup.run());input.addActionListener(a->lookup.run());
        sortBox.addActionListener(a->{sort=SORTS[sortBox.getSelectedIndex()];lookup.run();});
        categoryBox.addActionListener(a->{category=(String)categoryBox.getSelectedItem();lookup.run();});
        clientBox.addActionListener(a->{clientOnly=clientBox.isSelected();lookup.run();});
        site.addActionListener(a->app.safe(()->{if(list.getSelectedValue()!=null)Desktop.getDesktop().browse(URI.create(list.getSelectedValue().web()));}));
        install.addActionListener(a->{if(!app.editable(profile))return;var selected=List.copyOf(checked);if(selected.isEmpty()){msg.setText("Check the projects you want to install.");return;}for(var control:List.of(list,releases,add,install,search,input))control.setEnabled(false);app.busy=true;
            background(()->{int count=0;var errors=new ArrayList<String>();for(var hit:selected)try{install(hit,null,s->SwingUtilities.invokeLater(()->msg.setText(s)));count++;SwingUtilities.invokeLater(()->{installed.add(hit.id());list.repaint();});}catch(Exception ex){errors.add(hit.name()+": "+Vesper.message(ex));}return checked(count+" projects ready. "+String.join("\n",errors));},msg::setText,msg,()->{for(var control:List.of(list,releases,add,install,search,input))control.setEnabled(true);app.busy=false;app.safe(app::refresh);});});
        app.studio.page="Browse";app.studio.browser=panel;app.studio.show(profile);input.requestFocusInWindow();
        if(initial==null)search.doClick();else{model.addElement(initial);ProjectIcons.load(initial,list);list.setSelectedIndex(0);}
    }
    static <T> void background(Callable<T> task,Consumer<T> done,JTextArea msg,Runnable cleanup){new SwingWorker<T,Void>(){
        protected T doInBackground()throws Exception{return task.call();}
        protected void done(){try{done.accept(get());}catch(Exception ex){msg.setText(Vesper.message(ex));}finally{cleanup.run();}}
    }.execute();}
}
