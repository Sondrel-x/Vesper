package vesper.play;

import java.util.*;

final class ServerIndex {
    // Session-only history of connection attempts. Keep duplicates independently editable.
    private static final LinkedHashSet<String> history=new LinkedHashSet<>();
    static String key(String address){return address==null?"":address.toLowerCase(Locale.ROOT);}
    static void remember(String address){
        String k=key(address);
        if(k.isBlank())return;
        history.remove(k);
        history.addFirst(k);
        if(history.size()>32)history.removeLast();
    }
    static List<String> recent(){return List.copyOf(history);}
    static boolean matches(String name,String address,String query){
        String q=key(query).strip();
        return key(name).contains(q)||key(address).contains(q);
    }
    static int columns(int width,boolean compact){
        return compact?1:Math.clamp((width-120)/176,1,3);
    }
    static int move(int index,int delta,int count){
        return count==0?-1:Math.clamp(index+delta,0,count-1);
    }
    static String describe(String state,long ageNs){
        if(!state.startsWith("Status "))return state;
        return ageNs>=15_000_000_000L?"Cached "+state.substring(7):state;
    }
    static boolean accepts(String state,long elapsed){
        return "Pending".equals(state)&&elapsed>=0&&elapsed<15_000_000_000L;
    }
    static final class Cache<T> {
        private final Map<String,T> entries=new HashMap<>();
        T find(String address){return entries.get(key(address));}
        T get(String address,java.util.function.Supplier<T> create){
            return entries.computeIfAbsent(key(address),ignored->create.get());
        }
        boolean current(String address,T result){return result!=null&&entries.get(key(address))==result;}
        Collection<T> values(){return entries.values();}
        void clear(){entries.clear();}
    }
}

