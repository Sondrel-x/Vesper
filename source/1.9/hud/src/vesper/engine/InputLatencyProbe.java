package vesper.engine;

/** Render-thread ring. inputToEligibleSubmit runs from the GLFW poll callback to
 * the next eligible pre-swap hook. It cannot establish input consumption or visibility. Events after the renderer starts belong to a later frame. */
final class InputLatencyProbe {
    private final long[] events=new long[4096];
    private int head,size,eligible;
    long dropped,frames,renders;
    final LatencyProbe.Histogram delay=new LatencyProbe.Histogram();

    void event(long now){
        if(size==events.length){dropped++;return;}
        events[(head+size++)%events.length]=now;
    }
    void render(){renders++;eligible=size;}
    void submit(long now){
        frames++;
        while(eligible>0){
            delay.record(now-events[head]);
            head=(head+1)%events.length;
            size--;
            eligible--;
        }
    }
}
