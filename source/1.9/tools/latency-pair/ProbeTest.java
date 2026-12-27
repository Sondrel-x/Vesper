package vesper.engine;
public class ProbeTest {
 public static void main(String[] args){
 Object outer=new Object(),inner=new Object(),listener=new Object();
 int[] calls={0};
 PacketDelayProbe.dispatch(outer,listener,a->{
  assert a[0]==outer && a[1]==listener; calls[0]++;
  try{
   PacketDelayProbe.dispatch(inner,listener,b->{
    calls[0]++;assert b[0]==inner && b[1]==listener;
    assert PacketDelayProbe.take(outer)==0;
    assert PacketDelayProbe.take(inner)!=0;
    throw new IllegalStateException("expected");
   });
   throw new AssertionError();
  }catch(IllegalStateException expected){}
  assert PacketDelayProbe.take(outer)!=0:"lost outer timestamp";
  assert PacketDelayProbe.take(outer)==0;
  return null;
 });
 assert calls[0]==2 && PacketDelayProbe.take(outer)==0;
 System.out.println("dispatch count, arguments, nested exception and timestamp restoration passed");
 }
}
