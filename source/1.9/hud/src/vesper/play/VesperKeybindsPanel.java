package vesper.play;

import net.minecraft.*;
import java.util.*;
import vesper.hud.Paint;
import vesper.play.PlayLayout.Box;
import vesper.play.KeybindIndex.Filter;

/** Settings-owned, immediately persisted key editor. Only visible rows own widgets. */
final class VesperKeybindsPanel extends class_437 {
    private static final int TOP=46;
    private final class_437 parent;
    private final List<class_304> keys=new ArrayList<>();
    private final List<PlayButton> controls=new ArrayList<>();
    private final List<KeybindRow> rows=new ArrayList<>();
    private final Map<String,String> owners=new HashMap<>();
    private final List<KeybindIndex.Line> headers=new ArrayList<>();
    private record KeybindRow(int index,int y,Box pill){}
    private KeybindIndex index;
    private List<Integer> matches=List.of();
    private Filter filter=Filter.ALL;
    private String query="",category;
    private class_342 search;
    private boolean categories,confirm,dirty,modified;
    private int first,categoryFirst,listen=-1,categoryCapacity;
    private String count="";
    VesperKeybindsPanel(class_437 parent){
        super(class_2561.method_43470("Key Binds"));this.parent=parent;
    }
    private static String group(class_304 key){return key.method_1423().method_74697().getString();}
    private String owner(String id){
        return owners.computeIfAbsent(id,k->net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(k)
            .map(m->m.getMetadata().getName()).orElse(""));
    }
    @Override protected void method_25426(){
        controls.clear();keys.clear();listen=-1;
        for(var k:field_22787.field_1690.field_1839)if(k!=null)keys.add(k);
        keys.sort(Comparator.comparing(VesperKeybindsPanel::group,String.CASE_INSENSITIVE_ORDER));
        search=method_37063(new class_342(field_22793,3,2,field_22789-124,18,class_2561.method_43470("Search key binds")));
        search.method_47404(class_2561.method_43470("Search actions, mods or keys"));
        search.method_1852(query);
        search.method_1863(q->{query=q;categories=false;listen=-1;first=0;filter();});
        scan();build();
    }
    private void scan(){
        var values=new ArrayList<KeybindIndex.Entry>(keys.size());modified=false;
        for(var k:keys){
            boolean empty=k.method_1415();modified|=!k.method_1427();
            String id=k.method_1431(),namespace=k.method_1423().comp_4879().method_12836();
            String[] parts=id.split("[.:]",3);
            String aliases=id+" "+namespace+" "+owner(namespace)+(parts.length>1?" "+owner(parts[1]):"");
            values.add(new KeybindIndex.Entry(class_2561.method_43471(id).getString(),group(k),
                empty?"Not Bound":k.method_16007().getString(),empty?"":k.method_1428(),aliases));
        }
        index=new KeybindIndex(values,(a,b)->keys.get(a).method_1435(keys.get(b)));
        filter();
    }
    private void filter(){
        matches=index.filter(query,filter,category);
        first=Math.clamp(first,0,Math.max(0,matches.size()-1));
        count=matches.size()+" of "+keys.size()+" binds";dirty=true;
    }
    private void clear(){
        filter=Filter.ALL;category=null;categories=false;first=0;query="";search.method_1852("");filter();
    }
    private PlayButton button(int x,int y,int w,int h,String text,Runnable run){
        var b=method_37063(new PlayButton(new Box(x,y,w,h),text,run));controls.add(b);return b;
    }
    private int bottom(){return field_22790-27;}
    private void build(){
        dirty=false;
        if(controls.contains(method_25399()))method_25395(null);
        controls.forEach(this::method_37066);controls.clear();headers.clear();rows.clear();
        int w=field_22789,b=bottom();
        search.field_22764=!confirm;
        if(confirm){
            button(w/2-108,field_22790/2+6,104,20,"Cancel",()->{confirm=false;dirty=true;});
            button(w/2+4,field_22790/2+6,104,20,"Reset all",()->{
                for(var k:keys)if(!k.method_1427())k.method_1422(k.method_1429());
                confirm=false;save();
            });return;
        }
        if(!query.isEmpty())button(w-118,2,18,18,"×",()->search.method_1852("")).tip("Clear search");
        int x=3;
        String[] chips={"All","Bound","Unbound","Conflicts"};
        for(var f:Filter.values()){
            String name=chips[f.ordinal()];int width=field_22793.method_1727(name)+12;
            button(x,24,width,17,name,()->{filter=f;first=0;categories=false;filter();}).selected=filter==f;
            x+=width+3;
        }
        button(x,24,w-x-3,17,(category==null?"Mod / Category":category)+" ▾",()->{
            categories=!categories;categoryFirst=0;dirty=true;
        }).selected=categories||category!=null;
        button(3,b+5,80,19,"Reset Keys",()->{confirm=true;categories=false;dirty=true;}).field_22763=modified;
        button(w-64,b+5,61,19,"Done",this::method_25419).primary=true;
        if(categories){
            categoryCapacity=Math.max(1,(b-TOP-22)/20);
            int n=index.groups.size()+1;
            categoryFirst=Math.clamp(categoryFirst,0,Math.max(0,n-categoryCapacity));
            for(int i=categoryFirst;i<Math.min(n,categoryFirst+categoryCapacity);i++){
                String group=i==0?null:index.groups.get(i-1);
                button(3,TOP+20*(i-categoryFirst),w-6,18,i==0?"All categories":group,()->{
                    category=group;categories=false;first=0;filter();
                }).selected=Objects.equals(group,category);
            }
            button(3,b-21,65,18,"Previous",()->{categoryFirst-=categoryCapacity;dirty=true;}).field_22763=categoryFirst>0;
            button(w-68,b-21,65,18,"Next",()->{categoryFirst+=categoryCapacity;dirty=true;}).field_22763=categoryFirst+categoryCapacity<n;
            return;
        }
        if(matches.isEmpty()){
            button(w/2-52,(TOP+b)/2,104,19,"Clear Filters",this::clear);return;
        }
        int pw=Math.clamp(w/4,94,158);
        for(var line:index.lines(matches,first,TOP,b)){
            if(line.header()){headers.add(line);continue;}
            int i=line.index(),y=line.y();var e=index.get(i);
            var pill=new Box(w-pw-52,y+2,pw,19);
            rows.add(new KeybindRow(i,y,pill));
            String label=listen==i?"> Press a key <":e.label();
            var key=button(pill.x(),pill.y(),pw,19,label,()->{listen=i;method_25395(null);dirty=true;});
            key.selected=listen==i;
            key.tip(e.name()+" · "+e.label()+" · Right-click to unbind");
            button(w-48,y+2,43,19,"Reset",()->assign(i,keys.get(i).method_1429())).field_22763=!keys.get(i).method_1427();
        }
    }
    private void save(){
        class_304.method_1426();
        field_22787.field_1690.method_1640();
        scan();
    }
    private void assign(int i,class_3675.class_306 key){
        listen=-1;keys.get(i).method_1422(key);save();
    }
    private void cancel(){listen=-1;categories=false;confirm=false;dirty=true;}
    @Override public void method_25419(){
        if(listen>=0||categories||confirm){cancel();return;}
        field_22787.method_1507(parent);
    }
    @Override public boolean method_25404(class_11908 event){
        int code=event.comp_4795();
        if(listen>=0){
            if(code==256)cancel();else assign(listen,class_3675.method_15985(event));
            return true;
        }
        if(code==256){method_25419();return true;}
        if(!confirm&&(code==266||code==267))return method_25401(0,TOP,0,code==266?1:-1);
        return super.method_25404(event);
    }
    @Override public boolean method_25400(class_11905 c){return listen>=0||confirm||super.method_25400(c);}
    @Override public boolean method_25402(class_11909 c,boolean twice){
        int mouse=c.method_74245();
        if(listen>=0){
            assign(listen,mouse==1?class_3675.field_16237:class_3675.class_307.field_1672.method_1447(mouse));return true;
        }
        if(mouse==1&&!confirm)for(var row:rows){
            var p=row.pill();
            if(c.comp_4798()>=p.x()&&c.comp_4798()<p.right()&&c.comp_4799()>=p.y()&&c.comp_4799()<p.bottom()){
                assign(row.index(),class_3675.field_16237);return true;
            }
        }
        return super.method_25402(c,twice);
    }
    @Override public boolean method_25401(double x,double y,double dx,double dy){
        if(confirm||listen>=0||dy==0)return true;
        int d=dy<0?1:-1;
        if(categories)categoryFirst+=d;
        else if(d<0||(!rows.isEmpty()&&rows.getLast().index()!=matches.getLast()))first=Math.max(0,first+d);
        dirty=true;return true;
    }
    private void text(class_332 g,String s,int x,int y,int width,int color){
        g.method_25303(field_22793,PlayButton.fit(s,width),x,y,color);
    }
    @Override public void method_25394(class_332 g,int mx,int my,float dt){
        if(dirty)build();
        int w=field_22789,b=bottom(),ink=Scene.light()?0xff19182a:0xfff1eeff;
        if(confirm){
            text(g,"Reset all "+keys.size()+" key binds to defaults?",w/2-107,field_22790/2-14,214,ink);
            super.method_25394(g,mx,my,dt);return;
        }
        String counter=PlayButton.fit(count,96);
        text(g,counter,w-4-field_22793.method_1727(counter),7,96,ink);
        text(g,listen>=0?"Esc cancels · Right-click clears":"Changes save immediately",89,b+10,w-158,ink);
        int hover=-1;
        g.method_44379(0,TOP,w,b);
        try{
            if(matches.isEmpty()&&!categories)text(g,"No matching binds",w/2-49,(TOP+b)/2-15,111,ink);
            for(var line:headers)text(g,index.get(line.index()).category(),5,line.y()+3,w-10,Scene.light()?0xff442d82:0xffc6baff);
            for(var row:rows){
                int i=row.index(),y=row.y(),end=row.pill().x()-4;
                boolean conflict=!index.conflicts(i).isEmpty();
                Paint.round(g,2,y,w-4,23,listen==i?0x604f68dd:Scene.light()?0x55ffffff:0x24aba7da);
                text(g,index.get(i).name(),8,y+7,end-(conflict?26:10),ink);
                if(conflict)text(g,"⚠",end-15,y+7,15,Scene.light()?0xff853700:0xffffbf62);
                if(my>=y&&my<y+23&&mx>=3&&mx<end)hover=i;
            }
        }finally{g.method_44380();}
        super.method_25394(g,mx,my,dt);
        if(hover>=0&&!index.conflicts(hover).isEmpty()){
            var list=index.conflicts(hover);
            int lines=Math.min(list.size(),Math.max(1,(b-TOP-26)/12));
            int h=lines*12+24,top=Math.clamp(my+10,TOP,b-h);
            Paint.round(g,4,top,w-8,h,0xfa161625);
            text(g,"Also bound to "+index.get(hover).label()+(list.size()>lines?" · "+(list.size()-lines)+" more":""),11,top+6,w-22,0xffffc166);
            for(int j=0;j<lines;j++){
                var other=index.get(list.get(j));
                text(g,other.category()+" · "+other.name(),11,top+19+j*12,w-22,0xfff7f5ff);
            }
        }
    }
}
