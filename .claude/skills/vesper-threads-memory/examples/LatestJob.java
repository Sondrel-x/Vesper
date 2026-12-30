import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Background work for a render or UI thread: copy the input, compute on one daemon thread, apply on the owner thread.
 * Only the newest request matters: a waiting one is replaced, an outdated result is thrown away.
 * The owner thread calls request(), poll() and close(). The input must be an immutable copy, never a live game object.
 * Run: java -ea LatestJob.java
 */
public final class LatestJob<I, O> implements AutoCloseable {
    private record In<I>(long id, I value) {}
    private record Out<O>(long id, O value, Throwable error) {}
    private final AtomicReference<In<I>> next = new AtomicReference<>();
    private final AtomicReference<Out<O>> done = new AtomicReference<>();
    private final ExecutorService worker;
    private final Function<I, O> work;
    private long newest;

    public LatestJob(String name, Function<I, O> work) {
        this.work = work;
        worker = Executors.newSingleThreadExecutor(r -> { var t = new Thread(r, name); t.setDaemon(true); return t; });
    }

    public void request(I snapshot) {
        // A request already waiting is replaced; its queued run() then picks up this one instead.
        if (next.getAndSet(new In<>(++newest, snapshot)) == null) worker.execute(this::run);
    }

    private void run() {
        var in = next.getAndSet(null);
        if (in == null) return;
        try { done.set(new Out<>(in.id(), work.apply(in.value()), null)); }
        catch (Throwable t) { done.set(new Out<>(in.id(), null, t)); }
    }

    /** Once per frame. Never waits. */
    public void poll(Consumer<O> apply, Consumer<Throwable> failed) {
        var out = done.getAndSet(null);
        if (out == null || out.id() != newest) return;
        if (out.error() != null) failed.accept(out.error()); else apply.accept(out.value());
    }

    @Override public void close() { newest++; worker.shutdownNow(); }

    public static void main(String[] args) throws Exception {
        var gate = new Semaphore(0); var started = new Semaphore(0); var runs = new java.util.concurrent.atomic.AtomicInteger();
        var got = new java.util.ArrayList<Integer>(); var errors = new java.util.ArrayList<Throwable>();
        var job = new LatestJob<Integer, Integer>("example", n -> {
            runs.incrementAndGet(); started.release(); gate.acquireUninterruptibly();
            if (n < 0) throw new IllegalArgumentException("bad"); return n * n; });
        job.request(1); started.acquire();
        for (int i = 2; i <= 100; i++) job.request(i); // while 1 is running
        gate.release(); started.acquire();             // 1 is done, 100 is running
        job.poll(got::add, errors::add);
        assert got.isEmpty() : "an outdated result was applied";
        gate.release(); settle(job);
        job.poll(got::add, errors::add);
        assert got.equals(java.util.List.of(10000)) && runs.get() == 2 : got + " after " + runs + " runs";
        job.request(-1); gate.release(); settle(job);
        job.poll(got::add, errors::add);
        assert errors.size() == 1 && got.size() == 1 : "a failure must reach the owner thread";
        job.request(3); gate.release(); settle(job); job.close();
        job.poll(got::add, errors::add);
        assert got.size() == 1 : "nothing may be applied after close";
        System.out.println("LatestJob verified.");
    }
    private static void settle(LatestJob<?, ?> job) throws Exception { job.worker.submit(() -> {}).get(5, TimeUnit.SECONDS); }
}
