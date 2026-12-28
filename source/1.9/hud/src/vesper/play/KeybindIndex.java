package vesper.play;

import java.util.*;
import java.util.function.BiPredicate;

/** Rebuild only when a mapping changes. Search never re-reads the mod registry. */
final class KeybindIndex {
    enum Filter { ALL, BOUND, UNBOUND, CONFLICTS }
    record Entry(String name,String category,String label,String code,String aliases) {}
    private final List<Entry> entries;
    private final String[] search;
    private final List<List<Integer>> collisions=new ArrayList<>();
    final List<String> groups;
    KeybindIndex(List<Entry> entries,BiPredicate<Integer,Integer> same){
        this.entries=List.copyOf(entries);
        search=new String[entries.size()];
        Map<String,List<Integer>> keys=new HashMap<>();
        Set<String> cats=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(int i=0;i<entries.size();i++){
            Entry e=entries.get(i);cats.add(e.category());
            search[i]=normalize(String.join(" ",e.name(),e.category(),e.label(),e.code(),e.aliases(),e.code().isEmpty()?"unbound not bound":""));
            collisions.add(new ArrayList<>());
            if(e.code().isEmpty())continue;
            var bucket=keys.computeIfAbsent(e.code(),k->new ArrayList<>());
            for(int j:bucket)if(same.test(i,j)&&same.test(j,i)){
                collisions.get(i).add(j);collisions.get(j).add(i);
            }
            bucket.add(i);
        }
        groups=List.copyOf(cats);
    }
    static String normalize(String s){
        return s.toLowerCase(Locale.ROOT).replace("_","").replace(" ","").replace("-","").replace(".","");
    }
    int size(){return entries.size();}
    Entry get(int i){return entries.get(i);}
    List<Integer> conflicts(int i){return collisions.get(i);}
    List<Integer> filter(String query,Filter filter,String category){
        String q=normalize(query);
        List<Integer> found=new ArrayList<>();
        for(int i=0;i<size();i++){
            Entry e=get(i);
            if(category!=null&&!category.equalsIgnoreCase(e.category()))continue;
            boolean bound=!e.code().isEmpty();
            if(switch(filter){
                case ALL->true;case BOUND->bound;case UNBOUND->!bound;case CONFLICTS->!conflicts(i).isEmpty();
            })if(search[i].contains(q))found.add(i);
        }
        return found;
    }
    record Line(int index,int y,boolean header){}
    List<Line> lines(List<Integer> found,int first,int top,int bottom){
        List<Line> result=new ArrayList<>();
        String group=null;int y=top;
        for(int pos=first;pos<found.size();pos++){
            int index=found.get(pos);String category=get(index).category();
            boolean header=!category.equals(group);
            if(y+(header?16:0)+24>bottom)break;
            if(header){result.add(new Line(index,y,true));group=category;y+=16;}
            result.add(new Line(index,y,false));y+=25;
        }
        return result;
    }
}
