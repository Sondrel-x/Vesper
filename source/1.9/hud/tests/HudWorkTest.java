import vesper.hud.HudWork;
import java.util.*;

class HudWorkTest {
    record Entry(int score,String name,boolean hidden,int index){}
    public static void main(String[] args){
        assert HudWork.enabled("on","on");
        assert !HudWork.enabled("off","on")&&!HudWork.enabled(null,"on")&&!HudWork.enabled("on","off");
        var work=new HudWork();
        var random=new Random(777);
        var cmp=Comparator.comparingInt(Entry::score).reversed().thenComparing(Entry::name,String.CASE_INSENSITIVE_ORDER);
        for(int n=0;n<2000;n++){
            var rows=new ArrayList<Entry>();
            for(int j=0;j<n%300;j++)rows.add(new Entry(random.nextInt(8),
                (random.nextBoolean()?"A":"a")+random.nextInt(4),random.nextInt(5)==0,j));
            var expected=rows.stream().filter(e->!e.hidden()).sorted(cmp).limit(15).toList();
            assert expected.equals(work.select(rows,e->!e.hidden(),cmp,true).toList());
        }
        assert work.summary().endsWith("fallbacks=0");
        var broken=new HudWork();
        var once=new Comparator<Integer>(){
            boolean first=true;
            public int compare(Integer a,Integer b){
                if(first){first=false;throw new IllegalStateException();}
                return a.compareTo(b);
            }
        };
        for(int i=0;i<2;i++)assert broken.select(List.of(2,1),x->true,once,true).toList().equals(List.of(1,2));
        assert broken.summary().endsWith("boards=2 visible=4 selected=0 fallbacks=1");
        var labels=new HudWork();
        for(double x:new double[]{0,-0.0,3.15,2.75,9.99,10,Double.NaN,Double.POSITIVE_INFINITY}){
            String expected=String.format(Locale.ROOT,"%.1f blocks/s",x);
            for(int i=0;i<50;i++)assert expected.equals(labels.speed(x,true));
        }
        assert labels.summary().startsWith("formatted=8 reused=392 moving=200 ");
        System.out.println("2000 score comparisons, fallback, master gate and 400 labels passed.");
    }
}
