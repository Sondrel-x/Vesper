package vesper.engine;

/**
 * One ordered, immutable source list per pass. Runs borrow ranges of that list, so even
 * singleton fallbacks retain the original transforms, offsets and uploader arguments.
 * The consumer must finish before source mutation or reload. No command copies or queue.
 */
final class TerrainBatch {
    interface Sink { void range(int first, int length); }
    static final int LIMIT = 256;
    long groups, rejected, potential, opaque, invalid;
    private int start, size, slot;
    private Object pipeline, vertices, indices, type, uniform;
    private boolean valid;

    // uniform is an immutable binding identity (including slice and transform), never
    // a callback. null means unknown. Identity comparisons deliberately fail closed.
    void add(Sink sink, boolean solid, Object pipe, int binding, Object vb, Object ib,
             Object format, int baseVertex, int firstIndex, int count, Object section) {
        boolean ok = solid && pipe != null && binding >= 0 && vb != null && ib != null
                && format != null && baseVertex >= 0 && firstIndex >= 0 && count > 0
                && firstIndex <= Integer.MAX_VALUE - count && section != null;
        if (section == null) opaque++;
        if (!ok) invalid++;
        if (size != 0 && (!valid || !ok || pipeline != pipe || slot != binding || vertices != vb
                || indices != ib || type != format || uniform != section || size == LIMIT)) {
            rejected++;
            flush(sink);
        }
        valid = ok;
        pipeline = pipe;
        slot = binding;
        vertices = vb;
        indices = ib;
        type = format;
        uniform = section;
        size++;
    }

    private void flush(Sink sink) {
        if (size > 1) {
            groups++;
            potential += size - 1;
        }
        if (size != 0) sink.range(start, size);
        start += size;
        size = 0;
    }

    void finish(Sink sink) {
        try { flush(sink); }
        finally { reset(); }
    }

    void reset() {
        start = size = 0;
        pipeline = vertices = indices = type = uniform = null;
        valid = false;
    }
}
