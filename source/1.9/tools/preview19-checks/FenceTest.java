package vesper.engine.vulkan;
public class FenceTest{
 public static void main(String[] args){
 var s=new PresentState(800,600);
 var v=new VkPresenter(0,0,0,null,s);
 v.fenceTimeout();v.fenceTimeout();
 try{v.fenceTimeout();throw new AssertionError();}
 catch(RuntimeException e){assert e.getMessage().contains("three fence timeouts");}
 assert s.acquireTimeouts.get()==3;
 s.stop.set(true);v.fenceTimeout();
 System.out.println("fence retry bound and stop passed");
 }
}
