import java.util.ArrayDeque;
import java.util.function.LongSupplier;

/**
 * Spreads work over frames: each frame runs jobs until its time is used up. Nothing is dropped, order is kept,
 * and a job that has waited too many frames runs even when the budget is spent. One thread only (the render thread).
 * Run: java -ea BudgetQueue.java
 */
public final class BudgetQueue {
    private record Job(Runnable run, long frame) {}
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private final LongSupplier clock;
    private final long budgetNanos;
    private final int maxWaitFrames;
    private long frame;
    /** Counters: a budget that never defers anything is not doing its job. Report them. */
    public long ran, deferredFrames, forced, worstFrameNanos;

    public BudgetQueue(LongSupplier clock, long budgetNanos, int maxWaitFrames) {
        this.clock = clock; this.budgetNanos = budgetNanos; this.maxWaitFrames = maxWaitFrames;
    }

    public void add(Runnable job) { jobs.add(new Job(job, frame)); }
    public int waiting() { return jobs.size(); }

    /** Call once per frame. */
    public void frame() {
        frame++;
        long start = clock.getAsLong(), used = 0;
        while (!jobs.isEmpty()) {
            boolean late = frame - jobs.peek().frame() > maxWaitFrames;
            if (used >= budgetNanos && !late) { deferredFrames++; break; }
            if (used >= budgetNanos) forced++;
            jobs.poll().run().run();
            ran++;
            used = clock.getAsLong() - start;
        }
        worstFrameNanos = Math.max(worstFrameNanos, used);
    }

    public static void main(String[] args) {
        long[] now = {0};
        var order = new StringBuilder();
        var q = new BudgetQueue(() -> now[0], 2_000_000, 3);
        for (int i = 0; i < 6; i++) { int n = i; q.add(() -> { now[0] += 1_000_000; order.append(n); }); }
        q.frame();
        assert order.toString().equals("01") && q.waiting() == 4 && q.deferredFrames == 1;
        q.frame(); q.frame(); q.frame();
        assert order.toString().equals("012345") && q.ran == 6 && q.worstFrameNanos == 2_000_000 : order;
        // One slow job alone goes over the budget: a budget cannot split a job, only stop the next one.
        q.add(() -> now[0] += 9_000_000); q.add(() -> order.append("x"));
        q.frame();
        assert q.worstFrameNanos == 9_000_000 && q.waiting() == 1;
        // Starvation guard: more work than budget, nothing waits longer than the limit allows.
        var late = new BudgetQueue(() -> now[0], 1_000_000, 3);
        for (int i = 0; i < 20; i++) late.add(() -> now[0] += 1_000_000);
        for (int i = 0; i < 4; i++) late.frame();
        assert late.waiting() == 0 && late.forced > 0;
        System.out.println("BudgetQueue verified.");
    }
}
