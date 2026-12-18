package vesper.engine;

/** Restrict correlation to synchronous enqueue within decoded channelRead0.
 * Entry-local timestamps survive deferral and repeated packet instances. */
public final class PacketDelayProbe {
    private static final ThreadLocal<PacketDelayProbe> READ=ThreadLocal.withInitial(PacketDelayProbe::new);
    private Object packet;
    private long arrival;

    public static void arrive(Object packet){
        PacketDelayProbe read=READ.get();
        read.arrival=System.nanoTime();
        read.packet=packet;
    }
    public static void end(){READ.get().packet=null;}
    public static long take(Object packet){
        PacketDelayProbe read=READ.get();
        if(read.packet!=packet)return 0;
        read.packet=null;
        return read.arrival;
    }
}
