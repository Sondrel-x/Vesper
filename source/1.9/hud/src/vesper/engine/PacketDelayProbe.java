package vesper.engine;

/** Restrict correlation to synchronous enqueue within decoded packet dispatch.
 * Entry-local timestamps survive deferral and repeated packet instances. */
public final class PacketDelayProbe {
    private static final ThreadLocal<PacketDelayProbe> READ=ThreadLocal.withInitial(PacketDelayProbe::new);
    private Object packet;
    private long arrival;

    public static void dispatch(Object packet,Object listener,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original){
        arrive(packet);
        try{original.call(packet,listener);}
        finally{end();}
    }
    static void arrive(Object packet){
        PacketDelayProbe read=READ.get();
        read.arrival=System.nanoTime();
        read.packet=packet;
    }
    public static void end(){READ.get().packet=null;}
    public static long take(Object packet){
        PacketDelayProbe read=READ.get();
        if(packet==null||read.packet!=packet)return 0;
        read.packet=null;
        return read.arrival;
    }
}
