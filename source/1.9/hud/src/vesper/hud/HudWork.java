package vesper.hud;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Render-thread state. No references to game objects survive a call. */
public final class HudWork {
    private long bits;
    private String label;
    private long formatted,reused,moving,boards,visible,selected,fallbacks;
    private boolean failed;

    public static boolean enabled(String master,String mode){
        return "on".equals(master)&&"on".equals(mode);
    }

    static String format(double speed){
        return String.format(Locale.ROOT,"%.1f blocks/s",speed);
    }

    public String speed(double value,boolean cache){
        if(value>0&&Double.isFinite(value))moving++;
        long key=Double.doubleToLongBits(value);
        if(cache&&label!=null&&bits==key){
            reused++;
            return label;
        }
        formatted++;
        String result=format(value);
        if(cache){label=result;bits=key;}
        return result;
    }

    public <T> Stream<T> select(Collection<T> source,Predicate<T> include,Comparator<T> order,boolean fast){
        boards++;
        if(fast&&!failed){
            try{
                var rows=top15(source,include,order);
                selected+=rows.size();
                return rows.stream();
            }catch(RuntimeException unexpected){
                failed=true;
                fallbacks++;
            }
        }
        return source.stream().filter(include).peek(row->visible++).sorted(order).limit(15);
    }

    // Upper-bound insertion preserves encounter order even across ties at the cutoff.
    private <T> List<T> top15(Collection<T> source,Predicate<T> include,Comparator<T> order){
        var rows=new ArrayList<T>(15);
        long count=0;
        for(T candidate:source){
            if(!include.test(candidate))continue;
            count++;
            int lo=0,hi=rows.size();
            if(hi==15&&order.compare(candidate,rows.get(14))>=0)continue;
            while(lo<hi){
                int mid=(lo+hi)>>>1;
                if(order.compare(candidate,rows.get(mid))<0)hi=mid;
                else lo=mid+1;
            }
            if(rows.size()==15)rows.remove(14);
            rows.add(lo,candidate);
        }
        visible+=count;
        return rows;
    }

    public String summary(){
        return "formatted="+formatted+" reused="+reused+" moving="+moving+" boards="+boards
            +" visible="+visible+" selected="+selected+" fallbacks="+fallbacks;
    }
}
