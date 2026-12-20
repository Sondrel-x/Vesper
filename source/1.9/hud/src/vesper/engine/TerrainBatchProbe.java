package vesper.engine;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import java.util.RandomAccess;

public final class TerrainBatchProbe {
    private static final TerrainBatch PLAN = new TerrainBatch();
    private static final TerrainBatch.Sink DISCARD = (first, length) -> {};
    private static long lists, unsupported;

    // 1.21.11 class_10860.method_68355 binds per-command overrides or the call defaults,
    // invokes comp_3810, then draws with base vertex zero. class_761's callback selects
    // ChunkSection from GpuBufferSlice[] by captured section index. It cannot be replayed
    // safely for observation. Even identical callbacks cannot prove binding equality.
    public static synchronized void observe(List<?> draws, GpuBuffer fallback, VertexFormat.class_5595 format) {
        if (!(draws instanceof RandomAccess)) { unsupported++; return; }
        try {
            lists++;
            for (int i = 0, n = draws.size(); i < n; i++) {
                var d = (RenderPass.class_10884<?>) draws.get(i);
                // A single invocation has a fixed pipeline and inherited pass state.
                PLAN.add(DISCARD, true, draws, d.comp_3804(), d.comp_3805(),
                        d.comp_3806() == null ? fallback : d.comp_3806(),
                        d.comp_3807() == null ? format : d.comp_3807(),
                        0, d.comp_3808(), d.comp_3809(), d.comp_3810() == null ? draws : null);
            }
            PLAN.finish(DISCARD);
        } catch (RuntimeException | LinkageError ignored) {
            PLAN.reset();
            unsupported++;
        }
    }

    static synchronized void report(JsonObject entry) {
        entry.addProperty("solidLists", lists);
        entry.addProperty("eligibleGroups", PLAN.groups);
        entry.addProperty("rejectedBoundaries", PLAN.rejected);
        entry.addProperty("potentialSubmissionsSaved", PLAN.potential);
        entry.addProperty("opaqueUniformDraws", PLAN.opaque);
        entry.addProperty("unsupportedLists", unsupported);
    }
}
