import com.google.gson.JsonParser;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Home page card for friends and parties (see Party). Network calls run on one background thread and the card redraws
 * itself; the launcher stays responsive while the free service wakes up. Status is "in-game" while the selected profile's
 * game runs (the HUD writes vesper-session.json with its multiplayer server), otherwise "online".
 */
final class PartyCard {
    private PartyCard(){}
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"Vesper party");t.setDaemon(true);return t;});
    static final Map<Path,Party> clients=new ConcurrentHashMap<>(); // per account folder; PartyCardPreview injects a test client
    private static volatile String problem;
    private static volatile boolean polling;
    private static volatile HomePage.Card shown;
    private static volatile Vesper shownApp;
    private static volatile Engine.Profile shownProfile;

    static Party party(Vesper app){
        return clients.computeIfAbsent(app.accounts.base,dir->new Party(dir,new Party.Http(Party.SERVICE),()->{
            try{return app.accounts.forPlay();}catch(Exception ex){return null;}
        }));
    }
    static boolean share(Vesper app){
        try{return Boolean.parseBoolean(Engine.read(app.accounts.base.resolve("party.properties")).getProperty("shareServer","false"));}catch(Exception e){return false;}
    }
    static void share(Vesper app,boolean on)throws Exception{
        var p=new Properties();p.setProperty("shareServer",Boolean.toString(on));Engine.save(app.accounts.base.resolve("party.properties"),p);
    }
    /** The selected profile's running game and its multiplayer server, from the HUD's vesper-session.json. */
    static String[] game(Engine.Profile p){
        try{
            var o=JsonParser.parseString(Files.readString(p.game().resolve("vesper-session.json"))).getAsJsonObject();
            long pid=o.get("pid").getAsLong();
            if(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false))
                return new String[]{"in-game",o.get("server").isJsonNull()?null:o.get("server").getAsString()};
        }catch(Exception none){}
        return new String[]{"online",null};
    }

    static JComponent build(Vesper app,Engine.Profile p){
        var card=HomePage.card("Friends & party","Manage",()->manage(app),app);
        shown=card;shownApp=app;shownProfile=p;
        fill(card,app,p);
        if(!polling){polling=true;poll();}
        return card;
    }
    private static void poll(){
        worker.submit(()->{
            var app=shownApp;var p=shownProfile;
            if(app!=null&&p!=null&&Files.isRegularFile(app.accounts.vault())){
                var g=game(p);
                try{party(app).presence(g[0],g[1],share(app),Party.platform());problem=null;}
                catch(Exception ex){problem=ex.getMessage();}
                redraw();
            }
            CompletableFuture.delayedExecutor(15,TimeUnit.SECONDS).execute(PartyCard::poll);
        });
    }
    private static void redraw(){
        SwingUtilities.invokeLater(()->{var c=shown;if(c!=null&&c.isShowing()){fill(c,shownApp,shownProfile);c.revalidate();c.repaint();}});
    }
    /** Runs an action off the UI thread, then refreshes; errors show as the card's status line. */
    private static void act(Vesper app,Vesper.Action a){
        worker.submit(()->{
            try{a.run();var p=shownProfile;var g=p==null?new String[]{"online",null}:game(p);
                party(app).presence(g[0],g[1],share(app),Party.platform());problem=null;}
            catch(Exception ex){problem=ex.getMessage();}
            redraw();
        });
    }

    private static void fill(HomePage.Card card,Vesper app,Engine.Profile p){
        card.body.removeAll();
        var list=HomePage.column();
        if(!Files.isRegularFile(app.accounts.vault())){
            list.add(HomePage.muted("Sign in with Microsoft to add friends and play together.",13));
            card.body.add(list,BorderLayout.NORTH);return;
        }
        var client=party(app);var snap=client.last();String me=client.me();
        if(problem!=null){var l=HomePage.muted(problem,12);l.setForeground(Look.accent);list.add(l);list.add(HomePage.gap(6));}
        for(var inv:snap.invites()){
            var row=row(HomePage.muted((inv.fromName()==null?"A friend":inv.fromName())+" invited you to a party",13));
            row.add(buttons(small("Join",true,()->act(app,()->client.answer(inv.party(),true))),small("Decline",false,()->act(app,()->client.answer(inv.party(),false)))),BorderLayout.EAST);
            list.add(row);list.add(HomePage.gap(6));
        }
        if(!snap.requests().isEmpty())list.add(link(snap.requests().size()+(snap.requests().size()==1?" friend request":" friend requests")+" · Review",()->manage(app),app));
        var group=snap.party();
        if(group!=null){
            boolean lead=group.leads(me);
            list.add(HomePage.muted(lead?"Your party · friends here see your server":"Party",12));list.add(HomePage.gap(4));
            for(var m:group.members()){
                boolean leader=Party.same(m.uuid(),group.leader()),self=Party.same(m.uuid(),me);
                var row=row(person(m.name(),(leader?"★ ":"")+(m.name()==null?"Player":m.name())+(self?" (you)":""),describe(m)));
                if(lead&&!self)row.add(buttons(small("Lead",false,()->act(app,()->client.promote(m.uuid()))),small("Remove",false,()->act(app,()->client.kick(m.uuid())))),BorderLayout.EAST);
                list.add(row);list.add(HomePage.gap(4));
            }
            var leader=group.leaderMember().orElse(null);
            var actions=new JPanel(new GridLayout(1,0,8,0));actions.setOpaque(false);
            if(!lead&&leader!=null&&leader.server()!=null){
                actions.add(button("Join "+leader.name(),true,()->{if(app.busy)return;Game.quickPlayServer=leader.server();try{app.runGame(p,false);}finally{if(!app.busy)Game.quickPlayServer=null;}},app));
            }
            actions.add(button(lead?"Disband":"Leave",false,()->act(app,lead?client::disband:client::leave),app));
            card.body.add(actions,BorderLayout.SOUTH);
        }
        // Friends already in the party are listed above; show the others, as many as fit next to the party.
        var online=snap.friends().stream().filter(Party.Member::online)
            .filter(f->group==null||group.members().stream().noneMatch(m->Party.same(m.uuid(),f.uuid()))).toList();
        int room=group==null?4:Math.max(0,2-group.members().size());
        list.add(HomePage.gap(6));
        if(group==null||room>0&&!online.isEmpty()){list.add(HomePage.muted(online.isEmpty()?(group==null?"No friends online.":"No other friends online."):"Online friends",12));list.add(HomePage.gap(4));}
        boolean canInvite=group==null||group.leads(me);
        for(var f:online.subList(0,Math.min(room,online.size()))){
            var row=row(person(f.name(),f.name(),describe(f)));
            boolean member=group!=null&&group.members().stream().anyMatch(m->Party.same(m.uuid(),f.uuid()));
            boolean invited=group!=null&&group.invited().stream().anyMatch(u->Party.same(u,f.uuid()));
            if(canInvite&&!member)row.add(invited?HomePage.muted("Invited",12):small("Invite",false,()->act(app,()->{if(client.last().party()==null)client.create();client.invite(f.uuid());})),BorderLayout.EAST);
            list.add(row);list.add(HomePage.gap(4));
        }
        if(online.size()>room){int n=online.size()-room;
            list.add(link((room==0?n+(n==1?" friend":" friends")+" online":"+"+n+" more online")+(canInvite?" · Invite":" · Manage"),()->manage(app),app));}
        if(group==null&&online.isEmpty()&&client.friends().isEmpty())list.add(link("+ Add a friend",()->manage(app),app));
        card.body.add(list,BorderLayout.NORTH);
    }
    static String describe(Party.Member m){
        if(!m.online())return "Offline";
        String s=switch(m.status()){case "in-game"->"In game";case "idle"->"Away";default->"In the launcher";};
        return m.server()==null?s:s+" · "+m.server();
    }

    /** Friends list, requests, add by name and the share setting. */
    static void manage(Vesper app){
        var client=party(app);var snap=client.last();
        var panel=new JPanel(new BorderLayout(0,12));panel.setBorder(new EmptyBorder(6,6,6,6));
        var top=new JPanel(new BorderLayout(8,0));
        var name=new JTextField(16);name.getAccessibleContext().setAccessibleName("Minecraft name");
        var add=Look.button("Send request",true);
        top.add(new JLabel("Add a friend (Minecraft name):"),BorderLayout.NORTH);top.add(name);top.add(add,BorderLayout.EAST);
        panel.add(top,BorderLayout.NORTH);
        var list=HomePage.column();
        for(var r:snap.requests()){
            var row=row(person(r.name(),r.name(),"Wants to be friends"));
            row.add(buttons(small("Accept",true,()->act(app,()->client.respond(r.uuid(),r.name(),true))),small("Decline",false,()->act(app,()->client.respond(r.uuid(),r.name(),false)))),BorderLayout.EAST);
            list.add(row);list.add(HomePage.gap(4));
        }
        var known=client.friends();
        if(known.isEmpty())list.add(HomePage.muted("No friends yet. Friends appear once they accept, while both of you are online.",12));
        for(var e:known.entrySet()){
            var live=snap.friends().stream().filter(f->Party.same(f.uuid(),e.getKey())).findFirst();
            boolean pending=snap.outgoing().stream().anyMatch(u->Party.same(u,e.getKey()));
            String state=live.map(PartyCard::describe).orElse(pending?"Request sent":"Offline or not confirmed");
            String shownName=e.getValue().isBlank()?e.getKey():e.getValue();
            var row=row(person(shownName,shownName,state));
            row.add(small("Remove",false,()->act(app,()->client.remove(e.getKey()))),BorderLayout.EAST);
            list.add(row);list.add(HomePage.gap(4));
        }
        var scroll=new JScrollPane(list);scroll.setPreferredSize(new Dimension(420,260));scroll.setBorder(null);
        panel.add(scroll);
        var shareBox=new JCheckBox("Show my friends which server I'm on (party members always see the leader's server)",share(app));
        panel.add(shareBox,BorderLayout.SOUTH);
        add.addActionListener(ev->{
            String n=name.getText().strip();
            act(app,()->{String id=((Party.Http)new Party.Http(Party.SERVICE)).lookup(n);
                if(id==null)throw new java.io.IOException("There is no Minecraft player called "+n+".");
                client.request(id,n);});
            name.setText("");
        });
        JOptionPane.showMessageDialog(app,panel,"Friends",JOptionPane.PLAIN_MESSAGE);
        app.safe(()->share(app,shareBox.isSelected()));
    }

    // ---- Small parts -------------------------------------------------------------------
    private static JPanel row(JComponent left){
        var row=new JPanel(new BorderLayout(10,0));row.setOpaque(false);row.setAlignmentX(0);row.setMaximumSize(new Dimension(Integer.MAX_VALUE,40));
        row.add(left);return row;
    }
    private static JComponent person(String name,String label,String detail){
        var p=new JPanel(new BorderLayout(8,0));p.setOpaque(false);
        var avatar=HomePage.avatar(name);avatar.setPreferredSize(new Dimension(28,28));p.add(avatar,BorderLayout.WEST);
        var text=new JPanel(new GridLayout(2,1));text.setOpaque(false);
        text.add(Vesper.label(label==null?"Player":label,13,true));text.add(HomePage.muted(detail,11));p.add(text);return p;
    }
    private static JPanel buttons(JComponent... b){var p=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));p.setOpaque(false);for(var x:b)p.add(x);return p;}
    private static JButton small(String text,boolean primary,Runnable r){
        var b=Look.button(text,primary);b.setFont(Look.font(12,true));b.setMargin(new Insets(2,8,2,8));b.addActionListener(e->r.run());return b;
    }
    private static JButton button(String text,boolean primary,Vesper.Action a,Vesper app){
        var b=Look.button(text,primary);b.addActionListener(e->app.safe(a));return b;
    }
    private static JComponent link(String text,Vesper.Action a,Vesper app){
        var b=new JButton(text);b.setContentAreaFilled(false);b.setBorderPainted(false);b.setForeground(Look.accent);b.setFont(Look.font(12,true));
        b.setHorizontalAlignment(SwingConstants.LEFT);b.setAlignmentX(0);b.setMargin(new Insets(0,0,0,0));b.setBorder(new EmptyBorder(2,0,2,0));b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.addActionListener(e->app.safe(a));return b;
    }
}
