import java.awt.*;
import java.awt.geom.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * The redesigned Home page: a large hero on the theme or profile background with the
 * profile, a split Play button, the account card and the last session, then three
 * cards (Performance, Jump back in, Friends & party, Screenshots). Everything shown is real data.
 */
final class HomePage {
    private HomePage(){}

    static boolean dashboard;
    static List<Engine.Profile> recent(List<Engine.Profile> all,Engine.Profile active,PlayHistory history){
        var sorted=new ArrayList<>(all);
        var times=new HashMap<Engine.Profile,Long>();
        for(var q:all)times.put(q,history.last(q));
        sorted.sort(Comparator.<Engine.Profile>comparingLong(times::get).reversed());
        var visible=new ArrayList<>(sorted.subList(0,Math.min(5,sorted.size())));
        if(!visible.contains(active)){
            if(visible.size()==5)visible.remove(4);
            visible.add(active);
        }
        return visible;
    }
    static JButton tile(Engine.Profile q,boolean active,Image art){
        var button=new JButton(){
            protected void paintComponent(Graphics raw){
                int w=getWidth(),h=getHeight();
                if(w<4||h<4)return;
                var g=Look.brush(raw);
                var outline=new RoundRectangle2D.Float(1.5f,1.5f,w-3,h-3,20,20);
                g.clip(outline);
                Look.crop(g,art,w,h);
                g.setPaint(new GradientPaint(0,0,new Color(5,7,18,25),0,h,new Color(5,7,18,245)));
                g.fillRect(0,0,w,h);
                g.setColor(Color.WHITE);
                g.setFont(Look.font(12,false));
                g.drawString(q.version()+"  "+q.loader(),14,h-39);
                g.setFont(Look.font(17,true));
                var fm=g.getFontMetrics();
                String title=q.name();
                if(fm.stringWidth(title)>w-28){
                    int i=0;
                    while(i<title.length()&&fm.stringWidth(title.substring(0,i+1)+"…")<=w-28)i++;
                    title=title.substring(0,i)+"…";
                }
                g.drawString(title,14,h-15);
                g.setClip(null);
                g.setColor(hasFocus()||getModel().isRollover()?Color.WHITE:active?Look.accent:Look.line());
                g.setStroke(new BasicStroke(active?3:1.5f));g.draw(outline);g.dispose();
            }
        };
        button.setOpaque(false);button.setContentAreaFilled(false);button.setBorderPainted(false);
        button.setToolTipText(q.name());button.getAccessibleContext().setAccessibleName(q.name()+" "+q.version());
        button.setSelected(active);button.setRolloverEnabled(true);
        return button;
    }
    static JComponent rail(Vesper app,Studio studio,Engine.Profile p){
        var rail=new JPanel(new BorderLayout(12,0));rail.setOpaque(false);
        var cards=new JPanel(new GridLayout(1,0,12,0));cards.setOpaque(false);
        for(var q:recent(Collections.list(app.model.elements()),p,studio.history)){
            boolean active=q.equals(p);
            var art=active&&app.cover.image!=null?app.cover.image:Look.scenes[Math.floorMod(q.name().hashCode(),Look.scenes.length)];
            var b=tile(q,active,art);
            b.addActionListener(e->app.list.setSelectedValue(q,true));cards.add(b);
        }
        rail.add(cards);
        rail.add(Vesper.action("All profiles  ›",()->{studio.page="Profiles";app.refresh();},app),BorderLayout.EAST);
        rail.setPreferredSize(new Dimension(700,112));return rail;
    }
    static JComponent build(Vesper app,Studio studio,Engine.Profile p)throws Exception{
        if(!dashboard)return hero(app,studio,p);
        var page=new JPanel(new BorderLayout(0,18));page.setOpaque(false);
        page.add(hero(app,studio,p),BorderLayout.NORTH);
        var cards=new JPanel(new GridLayout(0,4,16,16));cards.setOpaque(false);
        cards.add(performanceCard(app,studio,p));
        cards.add(worldsCard(app,p));
        cards.add(PartyCard.build(app,p));
        cards.add(screenshotsCard(app,studio,p));
        page.add(cards);
        var holder=Studio.gridHolder(cards,4,1240);
        holder.add(page);
        return Look.scroll(holder);
    }

    // ---- Hero ---------------------------------------------------------------------
    static final class Hero extends JPanel{
        final Vesper app;
        Hero(Vesper app){super(new BorderLayout());this.app=app;setOpaque(false);setBorder(new EmptyBorder(30,36,30,36));}
        protected void paintComponent(Graphics raw){
            var g=Look.brush(raw);int w=getWidth(),h=getHeight();
            var shape=new RoundRectangle2D.Float(0,0,w,h,22,22);
            g.setClip(shape);
            g.setColor(Look.mix(Look.base,Look.accent,.10f,6));g.fillRect(0,0,w,h);
            Image img=app.cover.image;
            if(img!=null)Look.crop(g,img,w,h);
            Color b=Look.base;
            g.setPaint(new LinearGradientPaint(0,0,w,0,new float[]{0f,.45f,.8f},new Color[]{Look.alpha(b,242),Look.alpha(b,180),Look.alpha(b,40)}));
            g.fillRect(0,0,w,h);
            g.setPaint(new GradientPaint(0,h*.55f,Look.alpha(b,0),0,h,Look.alpha(b,170)));g.fillRect(0,0,w,h);
            g.setClip(null);g.setColor(Look.line());g.draw(new RoundRectangle2D.Float(.5f,.5f,w-1,h-1,22,22));
            g.dispose();
        }
    }

    static JComponent hero(Vesper app,Studio studio,Engine.Profile p)throws Exception{
        var hero=new Hero(app);hero.setPreferredSize(new Dimension(800,360));
        var row=new JPanel(new GridBagLayout());row.setOpaque(false);
        var c=new GridBagConstraints();c.anchor=GridBagConstraints.SOUTHWEST;c.gridy=0;c.weighty=1;

        var left=column();
        var tag=Vesper.label("ACTIVE PROFILE",12,true);tag.setForeground(Look.accent);left.add(tag);left.add(gap(10));
        var title=new JLabel(app.cover.title==null||app.cover.title.isBlank()?p.name():app.cover.title);
        title.setFont(Look.font(54,true));title.setForeground(Vesper.INK);left.add(title);left.add(gap(12));
        var chips=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));chips.setOpaque(false);chips.setAlignmentX(0);
        long mods=Content.list(app.e,p,false).stream().filter(Content.Item::on).count();
        chips.add(chip(p.loader()+" "+p.version()));chips.add(chip(mods+(mods==1?" mod":" mods")));
        String preset=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).getProperty("preset");
        chips.add(chip(app.personal(p).getProperty("ram",Tuning.defaultMemory())+" GB memory"));
        if(preset!=null)chips.add(chip(preset));
        left.add(chips);left.add(gap(20));
        var buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,10,0));buttons.setOpaque(false);buttons.setAlignmentX(0);
        buttons.add(playSplit(app,studio,p));
        var settings=Look.button("Profile settings",false);settings.setFont(Look.font(15,true));settings.setBorder(new EmptyBorder(16,22,16,22));
        settings.addActionListener(e->app.safe(()->{studio.page="Settings";app.refresh();}));
        buttons.add(settings);
        buttons.add(Vesper.action(dashboard?"Home":"Dashboard",()->{dashboard=!dashboard;app.refresh();},app));
        left.add(buttons);
        if(!dashboard){
            c.anchor=GridBagConstraints.WEST;c.weightx=1;row.add(left,c);
            hero.add(row);hero.add(rail(app,studio,p),BorderLayout.SOUTH);return hero;
        }
        c.gridx=0;c.weightx=1;row.add(left,c);

        c.gridx=1;c.weightx=0;c.insets=new Insets(0,16,0,16);row.add(accountCard(app),c);

        var recent=studio.history.latest(Collections.list(app.model.elements()));
        if(recent!=null){
            var last=glass(new BorderLayout(0,4));last.setBorder(new EmptyBorder(14,16,14,16));
            var when=Instant.ofEpochMilli(recent.time()).atZone(ZoneId.systemDefault());
            last.add(muted("Last played",12),BorderLayout.NORTH);
            last.add(Vesper.label(recent.profile().name(),15,true));
            last.add(muted(when.format(DateTimeFormatter.ofPattern("MMM d, HH:mm")),12),BorderLayout.SOUTH);
            c.gridx=2;c.insets=new Insets(0,0,0,0);row.add(last,c);
        }
        hero.add(row);
        return hero;
    }

    /** Play, plus a chevron that switches profile or opens the official launcher. */
    static JComponent playSplit(Vesper app,Studio studio,Engine.Profile p){
        var split=new JPanel(new BorderLayout(1,0)){
            protected void paintComponent(Graphics raw){
                var g=Look.brush(raw);g.setColor(Look.alpha(Look.accent,60));
                for(int i=6;i>0;i-=2)g.fillRoundRect(-i/2+2,i,getWidth()+i-4,getHeight(),16+i,16+i);
                g.dispose();
            }
        };split.setOpaque(false);
        var play=app.play;play.setText("Play");play.setIcon(Look.icon("Play"));
        play.setFont(Look.font(18,true));play.setBorder(new EmptyBorder(16,34,16,34));
        play.putClientProperty("JButton.buttonType",null);
        var more=Look.button("",true);more.setIcon(Look.icon("Down"));more.setText(more.getIcon()==null?"▾":"");
        more.setBorder(new EmptyBorder(16,14,16,14));more.getAccessibleContext().setAccessibleName("Switch profile");
        more.addActionListener(e->{
            var menu=new JPopupMenu();
            for(int i=0;i<app.model.size();i++){var other=app.model.get(i);
                var item=menu.add((other.equals(p)?"✓  ":"     ")+other.name()+"   ·   "+other.loader()+" "+other.version());
                item.addActionListener(ev->app.list.setSelectedValue(other,true));}
            menu.addSeparator();
            menu.add("Open in the official launcher").addActionListener(ev->app.safe(()->app.openOfficial(p)));
            menu.add("Manage profiles").addActionListener(ev->app.safe(()->{studio.page="Profiles";app.refresh();}));
            menu.show(more,0,more.getHeight()+4);
        });
        split.add(play);split.add(more,BorderLayout.EAST);
        return split;
    }

    /** The account you play as, your other saved accounts, and Add account. */
    static JComponent accountCard(Vesper app)throws Exception{
        var card=glass(null);card.setLayout(new BoxLayout(card,BoxLayout.Y_AXIS));card.setBorder(new EmptyBorder(14,16,14,16));
        var head=new JPanel(new BorderLayout());head.setOpaque(false);head.setAlignmentX(0);
        var tag=Vesper.label("ACCOUNT",12,true);tag.setForeground(Look.accent);head.add(tag,BorderLayout.WEST);head.add(muted("Microsoft",11),BorderLayout.EAST);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE,20));card.add(head);card.add(gap(10));
        var saved=app.shelf.saved();
        boolean signedIn=Files.isRegularFile(app.accounts.vault());
        if(signedIn){
            var me=new JPanel(new BorderLayout(10,0)){
                protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.mix(Look.base,Look.accent,.04f,2));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);g.setColor(Look.mix(Look.line(),Look.accent,.35f,0));g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);g.dispose();}
            };me.setOpaque(false);me.setBorder(new EmptyBorder(10,10,10,12));me.setAlignmentX(0);me.setMaximumSize(new Dimension(Integer.MAX_VALUE,60));
            me.add(avatar(app.accounts.display()),BorderLayout.WEST);
            var who=new JPanel(new GridLayout(2,1));who.setOpaque(false);
            who.add(Vesper.label(app.accounts.display(),14,true));
            var playing=new JLabel(app.accountsProfileReady()?"Playing as this account":"Java profile pending");playing.setFont(Look.font(12,false));playing.setForeground(Look.accent);who.add(playing);
            me.add(who);me.add(new JLabel("✓"){{setForeground(Look.accent);setFont(Look.font(15,true));}},BorderLayout.EAST);
            card.add(me);
        }
        int shown=0;
        for(var other:saved){
            if(other.base.equals(app.accounts.base))continue;
            if(++shown>2)break;
            var row=new JButton(){{setLayout(new BorderLayout(10,0));setContentAreaFilled(false);setBorderPainted(false);setFocusPainted(true);setBorder(new EmptyBorder(8,8,8,8));setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));}};
            row.setAlignmentX(0);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,46));
            String name;try{name=other.display();}catch(Exception ex){name="Saved account";}
            row.add(avatar(name),BorderLayout.WEST);row.add(Vesper.label(name,13,true));row.add(muted("Switch",12),BorderLayout.EAST);
            row.getAccessibleContext().setAccessibleName("Switch to "+name);
            row.addActionListener(e->app.safe(()->{if(app.busy)return;app.shelf.activate(other);app.accounts=other;app.refresh();}));
            card.add(gap(4));card.add(row);
        }
        card.add(gap(10));
        var add=Look.button(signedIn?"+  Add account":"Sign in with Microsoft",!signedIn);add.setAlignmentX(0);add.setMaximumSize(new Dimension(Integer.MAX_VALUE,40));
        add.addActionListener(e->app.safe(app::addAccount));
        card.add(add);
        card.setPreferredSize(new Dimension(290,card.getPreferredSize().height));
        return card;
    }

    // ---- Cards --------------------------------------------------------------------
    static JComponent performanceCard(Vesper app,Studio studio,Engine.Profile p)throws Exception{
        var card=card("Performance","Open",()->{studio.page="Performance";app.refresh();},app);
        var tiles=new JPanel(new GridLayout(1,2,10,0));tiles.setOpaque(false);
        var hw=Hardware.now();
        String preset=Engine.read(ProfileUpgrade.settings(p.dir(),"vesper.properties")).getProperty("preset","Not set");
        tiles.add(tile("This computer",hw==null?"Checking…":hw.tierName()));
        tiles.add(tile("Preset",preset));
        card.body.add(tiles,BorderLayout.NORTH);
        var bench=Studio.benchmarks(p);
        if(!bench.isEmpty())card.body.add(muted("Last benchmark: "+bench.getFirst().replaceAll("\\s{2,}"," "),12));
        var open=Look.button("Preset options",false);open.addActionListener(e->app.safe(app::options));
        card.body.add(open,BorderLayout.SOUTH);
        return card;
    }
    static JComponent worldsCard(Vesper app,Engine.Profile p){
        var card=card("Jump back in",null,null,app);
        var list=column();
        card.body.add(list,BorderLayout.NORTH);
        list.add(muted("Looking for worlds…",13));
        Thread.startVirtualThread(()->{
            var worlds=recentWorlds(p,3);
            var dates=new HashMap<Path,String>();
            for(var world:worlds){
                try{
                    var time=Files.getLastModifiedTime(world).toInstant().atZone(ZoneId.systemDefault());
                    dates.put(world,time.format(DateTimeFormatter.ofPattern("MMM d")));
                }catch(java.io.IOException missing){ /* A save may have moved during discovery. */ }
            }
            SwingUtilities.invokeLater(()->{
                list.removeAll();
                populateWorlds(app,p,list,worlds,dates);
                list.revalidate();
                list.repaint();
            });
        });
        return card;
    }
    static void populateWorlds(Vesper app,Engine.Profile p,JPanel list,List<Path> worlds,Map<Path,String> dates){
        if(worlds.isEmpty())list.add(muted("Your worlds will appear here.",13));
        for(var w:worlds){
            var row=new JPanel(new BorderLayout(10,0));row.setOpaque(false);row.setAlignmentX(0);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,44));
            var info=new JPanel(new GridLayout(2,1));info.setOpaque(false);
            info.add(Vesper.label(w.getFileName().toString(),14,true));
            String when=dates.get(w);
            info.add(muted(when==null?"Singleplayer":"Singleplayer · "+when,12));row.add(info);
            var play=Look.button("Play",false);play.setToolTipText("Start Minecraft straight into this world");
            String name=w.getFileName().toString();
            play.getAccessibleContext().setAccessibleName("Play "+name);
            play.addActionListener(e->app.safe(()->{Game.quickPlayWorld=name;app.runGame(p,false);}));
            row.add(play,BorderLayout.EAST);list.add(row);list.add(gap(8));
        }

    }
    static JComponent screenshotsCard(Vesper app,Studio studio,Engine.Profile p){
        var card=card("Screenshots","All",()->{studio.page="Screenshots";app.refresh();},app);
        var count=muted("Checking screenshots…",13);
        card.body.add(count,BorderLayout.NORTH);
        Thread.startVirtualThread(()->{
            try(var files=Files.list(Screenshots.folder(p))){
                long n=files.filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")).count();
                SwingUtilities.invokeLater(()->count.setText(n==0?"Press F2 in game to take one.":n+(n==1?" screenshot":" screenshots")+" in this profile."));
            }catch(NoSuchFileException missing){
                SwingUtilities.invokeLater(()->count.setText("Press F2 in game to take one."));
            }catch(java.io.IOException|java.io.UncheckedIOException error){
                SwingUtilities.invokeLater(()->count.setText("Could not read screenshots."));
            }
        });
        var themes=Look.button("Themes",false);themes.addActionListener(e->app.safe(()->{studio.page="Themes";app.refresh();}));
        var wardrobe=Look.button("Wardrobe",false);wardrobe.addActionListener(e->app.safe(()->{studio.page="Wardrobe";app.refresh();}));
        var row=new JPanel(new GridLayout(1,2,8,0));row.setOpaque(false);row.add(themes);row.add(wardrobe);
        card.body.add(row,BorderLayout.SOUTH);
        return card;
    }

    static List<Path> recentWorlds(Engine.Profile p,int max){
        Path saves=p.game().resolve("saves");
        if(!Files.isDirectory(saves))return List.of();
        try(var dirs=Files.list(saves)){
            return dirs.filter(d->Files.isRegularFile(d.resolve("level.dat"))).sorted(Comparator.comparing((Path d)->{
                try{return Files.getLastModifiedTime(d.resolve("level.dat")).toMillis();}catch(Exception e){return 0L;}}).reversed()).limit(max).toList();
        }catch(Exception e){return List.of();}
    }

    // ---- Small parts --------------------------------------------------------------
    static final class Card extends JPanel{
        final JPanel body=new JPanel(new BorderLayout(0,12));
        Card(){super(new BorderLayout(0,14));setOpaque(false);setBorder(new EmptyBorder(18,20,18,20));body.setOpaque(false);add(body);}
        protected void paintComponent(Graphics raw){var g=Look.brush(raw);Look.surface(g,getWidth(),getHeight(),Look.surface);g.dispose();}
    }
    static Card card(String title,String link,Vesper.Action open,Vesper app){
        var card=new Card();
        var head=new JPanel(new BorderLayout());head.setOpaque(false);head.add(Vesper.label(title,15,true),BorderLayout.WEST);
        if(link!=null){var a=new JButton(link);a.setContentAreaFilled(false);a.setBorderPainted(false);a.setForeground(Look.accent);a.setFont(Look.font(13,true));a.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));a.addActionListener(e->app.safe(open));head.add(a,BorderLayout.EAST);}
        card.add(head,BorderLayout.NORTH);return card;
    }
    static JPanel glass(LayoutManager layout){
        var p=new JPanel(layout){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.alpha(Look.mix(Look.base,Look.accent,.05f,4),232));g.fillRoundRect(0,0,getWidth(),getHeight(),16,16);g.setColor(Look.line());g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,16,16);g.dispose();}
        };p.setOpaque(false);return p;
    }
    static JComponent tile(String label,String value){
        var t=new JPanel(new GridLayout(2,1,0,2)){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.mix(Look.base,Look.accent,.02f,1));g.fillRoundRect(0,0,getWidth(),getHeight(),12,12);g.dispose();}
        };t.setOpaque(false);t.setBorder(new EmptyBorder(10,12,10,12));
        t.add(muted(label,11));t.add(Vesper.label(value,15,true));return t;
    }
    static JLabel chip(String text){
        var l=new JLabel(text){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.alpha(Look.surface,215));g.fillRoundRect(0,0,getWidth(),getHeight(),10,10);g.setColor(Look.line());g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,10,10);g.dispose();super.paintComponent(raw);}
        };l.setFont(Look.font(13,false));l.setForeground(Look.mix(Vesper.INK,Look.base,.15f,0));l.setBorder(new EmptyBorder(6,10,6,10));return l;
    }
    static JComponent avatar(String name){
        var a=new JComponent(){
            protected void paintComponent(Graphics raw){var g=Look.brush(raw);g.setColor(Look.mix(Look.surface,Look.accent,.35f,0));g.fillRoundRect(0,0,getWidth(),getHeight(),9,9);
                g.setColor(Look.on(g.getColor()));g.setFont(Look.font(14,true));String s=name==null||name.isBlank()?"?":name.substring(0,1).toUpperCase(Locale.ROOT);
                var fm=g.getFontMetrics();g.drawString(s,(getWidth()-fm.stringWidth(s))/2,(getHeight()+fm.getAscent()-fm.getDescent())/2);g.dispose();}
        };a.setPreferredSize(new Dimension(34,34));return a;
    }
    static JLabel muted(String text,int size){var l=Vesper.label(text,size,false);l.setForeground(Vesper.MUTED);return l;}
    static JPanel column(){var p=new JPanel();p.setOpaque(false);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));p.setAlignmentX(0);return p;}
    static Component gap(int h){return Box.createVerticalStrut(h);}
}

