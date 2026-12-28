package vesper.play;

import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/** The offline provider has no access to Minecraft networking or the current server.
 * Pending invitations, presence and outgoing messages require a real provider. */
interface VesperSocialService {
    record Contact(String name,boolean blocked) {}
    record Draft(String text,long saved) {}
    record Snapshot(List<Contact> contacts,boolean mute,boolean hidden,int status){}
    CompletableFuture<Snapshot> load();
    CompletableFuture<Void> save(Snapshot snapshot);
    Map<String,Draft> localDrafts();
}

final class LocalSocial implements VesperSocialService {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(
        Thread.ofPlatform().daemon().name("Vesper local contacts").factory());
    private static final Map<Path,Map<String,Draft>> drafts=new HashMap<>();
    static final String[] STATUS={"Online","Idle","Do not disturb","Invisible"};
    private final Path path;
    LocalSocial(Path path){this.path=path;}
    static String key(String input){return input.strip().toLowerCase(Locale.ROOT);}
    static boolean valid(String input){return input!=null&&input.matches("[a-zA-Z0-9_]{1,16}");}
    static String recipients(String input,Collection<Contact> contacts){
        var ids=new TreeSet<String>();
        for(String raw:input.split(",",-1)){
            String k=key(raw);
            if(!valid(k)||contacts.stream().noneMatch(c->!c.blocked()&&key(c.name()).equals(k)))return "";
            ids.add(k);
        }
        return String.join(",",ids);
    }
    public Map<String,Draft> localDrafts(){return drafts.computeIfAbsent(path,k->new HashMap<>());}
    public CompletableFuture<Snapshot> load(){
        return CompletableFuture.supplyAsync(()->{
            var props=new Properties();
            try{
                if(Files.notExists(path))return new Snapshot(List.of(),false,true,3);
                if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>1048576)throw new IOException();
                try(var stream=Files.newInputStream(path)){props.load(stream);}
            }catch(IOException ex){throw new CompletionException(ex);}
            var users=new TreeMap<String,Contact>();
            for(String k:props.stringPropertyNames())if(k.startsWith("player.")&&valid(k.substring(7))){
                String name=k.substring(7);
                users.put(key(name),new Contact(name,!"contact".equals(props.getProperty(k))));
            }
            int status=Arrays.asList(STATUS).indexOf(props.getProperty("status","Invisible"));
            return new Snapshot(List.copyOf(users.values()),Boolean.parseBoolean(props.getProperty("mute")),
                !"false".equals(props.getProperty("hide")),status<0?3:status);
        },IO).orTimeout(5,TimeUnit.SECONDS);
    }
    public CompletableFuture<Void> save(Snapshot s){
        return CompletableFuture.runAsync(()->{
            var p=new Properties();
            for(var c:s.contacts())p.setProperty("player."+c.name(),c.blocked()?"blocked":"contact");
            p.setProperty("mute",String.valueOf(s.mute()));
            p.setProperty("hide",String.valueOf(s.hidden()));
            p.setProperty("status",STATUS[s.status()]);
            try{
                Files.createDirectories(path.getParent());
                Path tmp=Files.createTempFile(path.getParent(),"contacts-",".tmp");
                try{
                    try(var out=Files.newOutputStream(tmp)){p.store(out,"Vesper local social preferences");}
                    try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                    catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
                }finally{Files.deleteIfExists(tmp);}
            }catch(IOException ex){throw new CompletionException(ex);}
        },IO).orTimeout(5,TimeUnit.SECONDS);
    }
}

final class SocialHub extends HubPage {
    private final VesperSocialService service;
    private final String player;
    private final Map<String,VesperSocialService.Draft> drafts;
    private final TreeMap<String,VesperSocialService.Contact> contacts=new TreeMap<>();
    private CompletableFuture<VesperSocialService.Snapshot> loading;
    private CompletableFuture<Void> writing;
    private boolean temporary,adding,choosing;
    private String username="";
    private boolean hidden=true,mute,wide,multi,ready;
    private String notice="Loading contacts…",query="",find="",chat="",draft="",to="";
    private int presence=3,pane=1,filter,kind,offset,history,top,bottom;
    private final List<PlayButton> people=new ArrayList<>(),messages=new ArrayList<>();
    private List<String> filtered=List.of(),threads=List.of();
    private record Area(int x,int w){}
    private Area left,middle,right;
    private record SocialConversationRow(String id,VesperSocialService.Draft draft){
        String preview(){
            long min=Math.max(0,(System.currentTimeMillis()-draft.saved())/60000);
            return id+" · "+(min<60?min+"m":min/60+"h")+" · "+draft.text();
        }
    }
    private record SocialFriendCard(String key,String name,boolean blocked){}
    private record SocialInviteCard(String empty){}
    private record SocialQuickPlayWidget(boolean multiplayer){
        String recent(){return multiplayer?ServerIndex.recent().isEmpty()?"No recent connections":"Connections this session: "+ServerIndex.recent().size():"Choose a recent world in Play";}
    }

    SocialHub(class_437 home){
        super(home,"Social");
        String name=null;
        try{name=class_310.method_1551().method_1548().method_1676();}
        catch(RuntimeException | LinkageError unavailable){System.err.println("Vesper Social session unavailable");}
        player=LocalSocial.valid(name)?name:"Guest";
        Path path=null;
        if(LocalSocial.valid(name))try{
            path=FabricLoader.getInstance().getConfigDir().resolve("vesper-social").resolve(LocalSocial.key(name)+".properties");
        }catch(RuntimeException | LinkageError unavailable){System.err.println("Vesper Social storage unavailable");}
        service=new LocalSocial(path);
        if(path==null){
            temporary=ready=true;notice="Session only · local storage unavailable";
            drafts=new HashMap<>();
        }else drafts=service.localDrafts();
    }
    private void store(){
        if(temporary)return;
        writing=service.save(new VesperSocialService.Snapshot(List.copyOf(contacts.values()),mute,hidden,presence));
    }
    @Override public void method_25393(){
        super.method_25393();
        if(loading!=null&&loading.isDone()){
            var f=loading;loading=null;
            try{
                var s=f.join();
                for(var c:s.contacts())contacts.put(LocalSocial.key(c.name()),c);
                presence=s.status();mute=s.mute();hidden=s.hidden();
                ready=true;notice="";
                redraw();
            }catch(CompletionException | CancellationException e){temporary=ready=true;
                System.err.println("Vesper Social: contacts unavailable, using session only. "+e.getClass().getSimpleName());
                notice="Contact load failed. Reopen to retry.";redraw();}
        }
        if(writing!=null&&writing.isDone()){
            if(writing.isCompletedExceptionally()){temporary=true;notice="Session only · could not save local settings";}
            writing=null;
        }
    }
    @Override public void method_25432(){
        if(loading!=null){loading.cancel(false);loading=null;}
        super.method_25432(); // finish queued local preference writes
    }
    private void redraw(){method_41843();}
    private void page(int p){pane=p;choosing=false;redraw();}
    private void friends(){chat="";draft="";page(1);}
    private void field(int x,int y,int w,String hint,String value,int limit,Consumer<String> changed){
        var input=method_37063(new class_342(field_22793,x,y,w,17,class_2561.method_43470(hint)));
        input.method_1880(limit);
        input.method_47404(class_2561.method_43470(hint));
        input.method_1852(value);
        input.method_1863(changed);
    }
    private void pills(int x,int y,int w,String[] labels,int index,java.util.function.IntConsumer set){
        for(int i=0;i<labels.length;i++){
            int n=i,l=w*i/labels.length,r=w*(i+1)/labels.length;
            action(x+l,y,r-l-2,16,labels[i],()->set.accept(n)).selected=index==i;
        }
    }
    @Override protected void method_25426(){
        method_37067();
        people.clear();messages.clear();nav();
        if(!ready&&loading==null){
            try{loading=service.load().orTimeout(4,TimeUnit.SECONDS);}
            catch(RuntimeException unavailable){loading=CompletableFuture.failedFuture(unavailable);}
        }
        int w=field_22789,h=field_22790;
        wide=w>=480&&h>=180;top=wide?46:64;bottom=h-17;
        if(!wide)pills(7,32,w-12,new String[]{"Messages","Friends","Invites / Play"},pane,this::page);
        int gap=6,usable=w-4*gap,l=usable*26/100,r=usable*24/100;
        Area single=new Area(gap,w-2*gap);
        left=wide?new Area(gap,l):pane==0?single:null;
        middle=wide?new Area(2*gap+l,usable-l-r):pane==1?single:null;
        right=wide?new Area(w-r-gap,r):pane==2?single:null;
        if(!ready)return;
        if(adding){
            int mw=Math.min(238,w-24),mx=(w-mw)/2,my=top+21;
            field(mx,my,mw,"Minecraft username",username,16,v->username=v);
            action(mx,my+22,mw/2-2,18,"Cancel",()->{adding=false;notice="";redraw();});
            action(mx+mw/2+2,my+22,mw/2-2,18,"Save locally",this::addContact).primary=true;
            return;
        }
        if(left!=null)inbox();
        if(middle!=null)center();
        if(right!=null)quick();
    }
    private void inbox(){
        int x=left.x+5,w=left.w-10,y=top+5;
        action(x,y,w-49,16,LocalSocial.STATUS[presence],()->{choosing=!choosing;redraw();}).tip("Local status preference");
        action(x+w-47,y,47,16,mute?"Muted":"Mute",()->{mute=!mute;store();redraw();}).selected=mute;
        if(choosing){
            for(int i=0;i<4;i++){
                int j=i;
                action(x,y+18+i*17,w,16,LocalSocial.STATUS[i],()->{presence=j;choosing=false;store();redraw();}).selected=i==presence;
            }
            return;
        }
        action(x,y+18,w,16,hidden?"Activity hidden":"Hide activity",()->{hidden=!hidden;store();redraw();}).selected=hidden;
        pills(x,y+37,w,new String[]{"All","Direct","Groups"},kind,i->{kind=i;history=0;listMessages();redraw();});
        field(x,y+56,w,"Find drafts",find,48,v->{find=v;history=0;listMessages();});
        listMessages();
    }
    private void clear(List<PlayButton> buttons){for(var b:buttons)method_37066(b);buttons.clear();}
    private int lines(int from,int reserve){return Math.max(0,(bottom-from-reserve)/21);}
    private void listMessages(){
        clear(messages);
        int x=left.x+5,y=top+78,w=left.w-10,n=lines(y,bottom-top<121?0:19);
        threads=drafts.keySet().stream().filter(k->kind==0||(kind==2)==k.contains(","))
            .filter(k->!LocalSocial.recipients(k,contacts.values()).isEmpty())
            .filter(k->LocalSocial.key(k+" "+drafts.get(k).text()).contains(LocalSocial.key(find)))
            .sorted(Comparator.comparingLong((String k)->drafts.get(k).saved()).reversed()).toList();
        history=Math.clamp(history,0,Math.max(0,threads.size()-n));
        for(int i=history;i<Math.min(threads.size(),history+n);i++){
            String k=threads.get(i);
            var item=new SocialConversationRow(k,drafts.get(k));
            messages.add(action(x,y,w,19,item.preview(),()->open(k)));
            y+=21;
        }
    }
    private void open(String key){
        chat=key;draft=drafts.containsKey(key)?drafts.get(key).text():"";notice="";page(1);
    }
    private void center(){
        int x=middle.x+5,w=middle.w-10,y=top+5;
        if(!chat.isEmpty()){
            action(x,y,54,17,"← Back",this::friends);
            field(x,y+39,w,"Private draft",draft,512,v->draft=v);
            action(x,y+60,w/2-2,17,"Save draft",()->{
                if(!draft.isBlank()){drafts.put(chat,new VesperSocialService.Draft(draft.strip(),System.currentTimeMillis()));friends();}
            }).primary=true;
            action(x+w/2,y+60,w/2,17,"Delete draft",()->{drafts.remove(chat);friends();});
            return;
        }
        field(x,y,w-83,"Search friends",query,32,v->{query=v;offset=0;listFriends();});
        action(x+w-81,y,81,17,"+ Add friend",()->{
            adding=true;username=query;notice="";redraw();
        }).primary=true;
        pills(x,y+20,w,new String[]{"All","Online","Requests","Blocked"},filter,i->{filter=i;offset=0;redraw();});
        field(x,y+40,w-67,"Names, comma separated",to,144,v->to=v);
        action(x+w-65,y+40,65,17,"+ Draft",()->{
            var ids=LocalSocial.recipients(to,contacts.values());
            if(ids.isEmpty()){notice="Use saved names separated by commas";return;}
            open(ids);
        });
        listFriends();
    }
    private void addContact(){
        String k=LocalSocial.key(username);
        if(!LocalSocial.valid(k)||k.equals(LocalSocial.key(player))){notice="Enter another Minecraft username";return;}
        if(contacts.containsKey(k)){notice=contacts.get(k).blocked()?"Unblock this name first":"Already saved";return;}
        contacts.put(k,new VesperSocialService.Contact(username.strip(),false));
        store();adding=false;query="";notice="";filter=offset=0;redraw();
    }
    @Override public void method_25419(){
        if(adding){adding=false;notice="";redraw();}
        else if(choosing){choosing=false;redraw();}
        else super.method_25419();
    }
    private void change(SocialFriendCard card,boolean remove){
        if(remove)contacts.remove(card.key);
        else contacts.put(card.key,new VesperSocialService.Contact(card.name,!card.blocked));
        store();notice="";redraw();
    }
    private void listFriends(){
        clear(people);
        int x=middle.x+5,w=middle.w-10,y=top+66,n=lines(y,2);
        filtered=contacts.entrySet().stream().filter(e->filter==(e.getValue().blocked()?3:0))
            .map(Map.Entry::getKey).filter(k->k.contains(LocalSocial.key(query))).toList();
        offset=Math.clamp(offset,0,Math.max(0,filtered.size()-n));
        for(int i=offset;i<Math.min(filtered.size(),offset+n);i++){
            String k=filtered.get(i);var c=contacts.get(k);
            var card=new SocialFriendCard(k,c.name(),c.blocked());
            if(!card.blocked)people.add(action(x,y,w-108,18,c.name()+" · Draft",()->open(k)).tip("Write a private draft for "+c.name()));
            else people.add(action(x,y,w-108,18,c.name(),()->change(card,false)).tip("Unblock "+c.name()));
            people.add(action(x+w-106,y,53,18,c.blocked()?"Unblock":"Block",()->change(card,false)));
            people.add(action(x+w-51,y,51,18,"Remove",()->change(card,true)));
            y+=21;
        }
    }
    private void quick(){
        int x=right.x+5,w=right.w-10;
        int y=bottom-48;
        if(!(home instanceof PlayStage)){action(x,y+20,w,22,"Return to Game Menu",this::method_25419);return;}
        pills(x,y,w,new String[]{"Singleplayer","Multiplayer"},multi?1:0,i->{multi=i==1;redraw();});
        action(x,y+20,w-49,22,"Open Play",()->((PlayStage)home).quick(multi)).primary=true;
        action(x+w-46,y+20,46,22,"All →",()->((PlayStage)home).all(multi));
    }
    @Override public boolean method_25401(double x,double y,double dx,double dy){
        if(adding||!ready||dy==0||y<top||y>bottom)return false;
        if(!choosing&&left!=null&&x>=left.x&&x<left.x+left.w){history+=dy<0?1:-1;listMessages();return true;}
        if(middle!=null&&chat.isEmpty()&&x>=middle.x&&x<middle.x+middle.w){offset+=dy<0?1:-1;listFriends();return true;}
        return false;
    }
    @Override public void method_25394(class_332 g,int mouseX,int my,float dt){
        if(adding){
            int mw=Math.min(238,field_22789-24),mx=(field_22789-mw)/2;
            surface(g,mx-6,top,mw+12,68);
            label(g,"Add friend · local contact",mx,top+6,mw);
        }else{
        for(Area a:new Area[]{left,middle,right})if(a!=null)surface(g,a.x,top,a.w,bottom-top);
        if(left!=null)label(g,"Messages",left.x+4,top-11,left.w-8);
        if(middle!=null)label(g,chat.isEmpty()?"Friends":"Local DM",middle.x+4,top-11,middle.w-8);
        if(right!=null)label(g,"Invites & Quick Play",right.x+4,top-11,right.w-8);
        if(ready&&left!=null&&!choosing){
            if(threads.isEmpty()&&bottom-top>=118)label(g,"No saved drafts",left.x+7,top+84,left.w-14);
            if(bottom-top>=121)label(g,player+" · Local",left.x+7,bottom-13,left.w-14);
        }
        if(ready&&middle!=null){
            int x=middle.x+7,w=middle.w-14;
            if(!chat.isEmpty()){
                label(g,chat,x+58,top+10,w-58);
                label(g,"Private draft · never sent",x,top+30,w);
            }else if(filtered.isEmpty()){
                label(g,switch(filter){
                    case 1 -> "Presence unavailable offline";
                    case 2 -> "No incoming requests";
                    case 3 -> "No blocked names";
                    default -> contacts.isEmpty()?"No friends yet · select Add friend":"No matching contacts";
                },x,top+70,w);
            }
        }
        if(ready&&right!=null){
            int x=right.x+6,w=right.w-12;
            label(g,"Invites and requests",x,top+7,w);
            label(g,new SocialInviteCard("Nothing waiting").empty(),x,top+21,w);
            if(bottom-top>=114){
                label(g,"Quick Play",x,bottom-83,w);
                label(g,new SocialQuickPlayWidget(multi).recent(),x,bottom-67,w);
            }
        }
        }
        surface(g,5,field_22790-16,84,15);
        label(g,"Local Preview",9,field_22790-12,78);
        label(g,(temporary?"Session only · ":"")+(notice.isEmpty()?"Drafts stay here · no messages sent":notice),93,field_22790-12,field_22789-100);
        super.method_25394(g,mouseX,my,dt);
    }
}
