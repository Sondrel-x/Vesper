package vesper.play;

import java.util.*;
import net.minecraft.*;
import vesper.play.PlayLayout.Box;
import net.minecraft.class_4267.class_4270;

/** Retain the actual multiplayer screen as the controller for selection, dialogs and joining. */
final class ServerBrowser extends class_500 {
    private final class_437 parent;
    private final TitleHost host;
    private final Runnable realms;
    private final List<class_4270> saved=new ArrayList<>(), shown=new ArrayList<>();
    private final List<PlayButton> controls=new ArrayList<>();
    private final Map<String,class_4185> actions=new HashMap<>();
    private class_342 search;
    private ServerStatus status;
    private boolean compact,recent;
    private int index,columns,capacity;
    private String query="";

    ServerBrowser(class_437 parent,TitleHost host,Runnable realms){
        super(parent);
        this.parent=parent;
        this.host=host;
        this.realms=realms;
    }
    @Override protected void method_25426(){
        if(status!=null){status.close();status=null;}
        search=null;
        super.method_25426();
        actions.clear();
        for(var child:method_25396())if(child instanceof class_4185 b)
            for(String key:List.of("direct","add","edit","delete"))
                if(b.method_25369().equals(class_2561.method_43471("selectServer."+key)))actions.put(key,b);
        if(actions.size()!=4||field_22789<300||field_22790<200||!MenuLook.styled(this))return;
        method_37067();
        controls.clear();
        search=method_37063(new class_342(field_22793,7,7,field_22789-196,18,class_2561.method_43470("Search servers")));
        search.method_47404(class_2561.method_43470("Search servers"));
        search.method_1852(query);
        search.method_1863(s->{query=s;filter();});
        reload();
    }
    private void reload(){
        saved.clear();
        for(var entry:field_3043.method_25396())if(entry instanceof class_4270 row&&row.method_20133()!=null&&row.method_20133().field_3752!=null)saved.add(row);
        status=new ServerStatus();
        filter();
    }
    @Override protected void method_48640(){
        super.method_48640();
        if(search!=null&&status==null){
            // Returning from a vanilla dialog. Its callback updated the saved list before redisplay.
            search.method_25358(Math.max(60,field_22789-196));
            reload();
            return;
        }
        if(status!=null){
            search.method_25358(Math.max(60,field_22789-196));
            layout();
        }
    }
    @Override public void method_25393(){
        super.method_25393();
        if(status!=null)status.tick();
    }
    @Override public void method_25432(){
        if(status!=null)status.close();
        status=null;
        super.method_25432();
    }
    private static String key(class_4270 row){return ServerIndex.key(row.method_20133().field_3761);}
    private void filter(){
        shown.clear();
        var history=ServerIndex.recent();
        for(var row:saved){
            var s=row.method_20133();
            if((!recent||history.contains(key(row)))&&ServerIndex.matches(s.field_3752,s.field_3761,query))shown.add(row);
        }
        if(recent)shown.sort(Comparator.comparingInt(row->history.indexOf(key(row))));
        index=shown.isEmpty()?-1:0;
        layout();
    }
    private PlayButton add(int x,int y,int width,String label,Runnable run){
        var b=new PlayButton(new Box(x,y,width,20),label,run);
        controls.add(b);
        return method_37063(b);
    }
    private void action(String key){
        var button=actions.get(key);
        if(button.field_22763)button.method_25306(null);
    }
    private void refresh(){
        var next=new ServerBrowser(parent,host,realms);
        next.compact=compact;
        next.recent=recent;
        next.query=query;
        field_22787.method_1507(next);
    }
    private void choose(int i){index=i;layout();}
    private static boolean valid(class_642 s){
        try{return s.field_3761!=null&&!s.field_3761.isBlank()&&class_639.method_36224(s.field_3761);}
        catch(RuntimeException bad){return false;}
    }
    private void play(){
        if(index>=0&&valid(shown.get(index).method_20133()))method_2548(shown.get(index).method_20133());
    }
    @Override public void method_2548(class_642 s){
        if(host.vesperNoMultiplayer()!=null||!valid(s))return;
        ServerIndex.remember(s.field_3761);
        super.method_2548(s);
    }
    private void layout(){
        if(method_25399() instanceof PlayButton)method_25395(null);
        controls.forEach(this::method_37066);
        controls.clear();
        int w=field_22789,h=field_22790,x=w-110;
        columns=ServerIndex.columns(w,compact);
        int step=compact?27:53;
        capacity=columns*Math.max(1,(h-58)/step);
        int start=index<0?0:index/capacity*capacity;
        var selected=index<0?null:shown.get(index);
        field_3043.method_20122(selected);
        add(w-185,6,40,"All",()->{recent=false;filter();}).selected=!recent;
        add(w-142,6,58,"Recent",()->{recent=true;filter();}).selected=recent;
        add(w-81,6,75,compact?"Cards":"Compact",()->{compact=!compact;layout();});
        int cw=(x-9)/columns;
        for(int i=start;i<Math.min(shown.size(),start+capacity);i++){
            int n=i-start;
            var b=new Card(new Box(6+n%columns*cw,31+n/columns*step,cw-3,step-3),i,shown.get(i).method_20133());
            controls.add(method_37063(b));
            b.selected=index==i;
        }
        if(selected==null)add(6,32,x-12,saved.isEmpty()?"No saved servers":query.isBlank()?"No recent servers":"No matches",()->{}).field_22763=false;
        else add(x,31,104,selected.method_20133().field_3752,()->{}).field_22763=false;
        var go=add(x,54,104,"Play",this::play);
        go.primary=true;
        go.field_22763=selected!=null&&valid(selected.method_20133())&&host.vesperNoMultiplayer()==null;
        add(x,77,50,"Edit",()->action("edit")).field_22763=selected!=null;
        add(x+53,77,51,"Delete",()->action("delete")).field_22763=selected!=null;
        add(x,100,104,"LAN / Vanilla",()->field_22787.method_1507(new class_500(parent)));
        if(realms!=null)add(x,123,104,"Realms",realms);
        int y=146;
        for(String k:ServerIndex.recent()){
            if(y+21>h-26)break;
            for(var row:saved)if(key(row).equals(k)){
                add(x,y,104,"Recent: "+row.method_20133().field_3752,()->{
                    recent=false;search.method_1852("");filter();choose(shown.indexOf(row));
                });
                y+=23;
                break;
            }
        }
        int bottom=h-24;
        add(6,bottom,68,"Add Server",()->action("add"));
        add(77,bottom,88,"Direct Connect",()->action("direct"));
        add(168,bottom,54,"Refresh",this::refresh);
        add(w-75,bottom,20,"<",()->choose(start-capacity)).field_22763=start>0;
        add(w-52,bottom,20,">",()->choose(start+capacity)).field_22763=start+capacity<shown.size();
        add(w-29,bottom,23,"X",this::method_25419).tip("Back");
    }
    @Override public boolean method_25404(class_11908 event){
        if(status==null)return super.method_25404(event);
        int key=event.comp_4795();
        if(key==294){refresh();return true;}
        if(!search.method_25370()||key==264||key==265){
            int delta=switch(key){case 262->1;case 263->-1;case 264->columns;case 265->-columns;
                case 266->-capacity;case 267->capacity;default->0;};
            if(delta!=0&&index>=0){
                choose(ServerIndex.move(index,delta,shown.size()));
                method_25395(controls.get(3+index%capacity));
                return true;
            }
        }
        if(key==257&&(method_25399() instanceof Card||search.method_25370())){play();return true;}
        return super.method_25404(event);
    }

    private final class Card extends PlayButton {
        final class_642 server;
        ServerStatus.Result result;
        final boolean usable;
        Card(Box box,int i,class_642 s){
            super(box,s.field_3752,()->choose(i));
            server=s;
            usable=valid(s);
        }
        @Override public void method_25348(class_11909 click,boolean twice){
            super.method_25348(click,twice);
            if(twice)play();
        }
        @Override protected void method_75752(class_332 g,int mx,int my,float delta){
            if(result==null&&usable&&status!=null)result=status.visible(server);
            base(g);
            int x=method_46426()+4,y=method_46427()+3,size=compact?18:24;
            var icon=result==null?null:result.icon();
            if(icon!=null)g.method_25290(class_10799.field_56883,icon,x,y,0f,0f,size,size,size,size);
            int left=x+size+4,room=method_25368()-size-12;
            String state=result==null?(usable?"Pending":"Invalid address"):result.display();
            var data=result==null?null:result.data;
            String count=data==null||data.field_3753==null?"":data.field_3753.getString();
            String info=state+(count.isBlank()?"":"  "+count);
            if(compact){
                info=fit(info,room*2/3);
                room-=font().method_1727(info)+4;
                g.method_25303(font(),info,left+room+4,y+5,ink(true));
            }else{
                g.method_25303(font(),fit(info,room),left,y+12,ink(true));
                if(data!=null&&data.field_3757!=null){
                    var lines=font().method_1728(data.field_3757,method_25368()-8);
                    for(int i=0;i<Math.min(2,lines.size());i++)g.method_51430(font(),lines.get(i),x,y+25+10*i,ink(true),false);
                }
            }
            g.method_25303(font(),fit(server.field_3752,room),left,y+(compact?5:1),ink(false));
        }
    }
}

