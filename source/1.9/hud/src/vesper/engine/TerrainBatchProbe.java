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
    private static long lists, unsupported, totalDraws, uploaderDraws, groups, potential, boundaries;

    // 1.21.11 class_10860.method_68355 binds per-command overrides or the call defaults,
    // invokes comp_3810, then draws with base vertex zero. class_761's callback selects
    // ChunkSection from GpuBufferSlice[] by captured section index. It cannot be replayed
    // safely for observation. Even identical callbacks cannot prove binding equality.
    public static synchronized void observe(List<?> draws, GpuBuffer fallback, VertexFormat.class_5595 format) {
        if (!(draws instanceof RandomAccess)) { unsupported++; return; }
        try {
            int n = draws.size(), uploaders = 0;
            for (int i = 0; i < n; i++) {
                var d = (RenderPass.class_10884<?>) draws.get(i);
                // A single invocation has a fixed pipeline and inherited pass state.
                if (d.comp_3810() != null) uploaders++;
                // Model only buffer compatibility. The list token coalesces all section
                // bindings for this upper bound. Never submit these ranges to the GPU.
                PLAN.add(DISCARD, true, draws, d.comp_3804(), d.comp_3805(),
                        d.comp_3806() == null ? fallback : d.comp_3806(),
                        d.comp_3807() == null ? format : d.comp_3807(),
                        0, d.comp_3808(), d.comp_3809(), draws);
            }
            PLAN.finish(DISCARD);
            lists++;
            totalDraws += n;
            uploaderDraws += uploaders;
            groups += PLAN.groups;
            potential += PLAN.potential;
            boundaries += PLAN.rejected;
        } catch (RuntimeException | LinkageError ignored) {
            unsupported++;
        } finally {
            PLAN.reset();
            PLAN.groups = PLAN.potential = PLAN.rejected = PLAN.invalid = PLAN.opaque = 0;
        }
    }

    static synchronized Modules.State report(JsonObject entry, Modules.State state) {
        entry.addProperty("solidLists", lists);
        entry.addProperty("totalDraws", totalDraws);
        entry.addProperty("bufferCompatibleGroups", groups);
        entry.addProperty("bufferRunBoundaries", boundaries);
        entry.addProperty("submissionSavingsUpperBound", potential);
        entry.addProperty("opaqueUniformDraws", uploaderDraws);
        entry.addProperty("unsupportedLists", unsupported);
        if (lists == 0) return new Modules.State(false, unsupported == 0
                ? "awaiting solid terrain hook" : "no supported solid terrain lists");
        return state;
    }
}
