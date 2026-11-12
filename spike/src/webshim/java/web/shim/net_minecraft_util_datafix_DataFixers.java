package web.shim;

import com.mojang.datafixers.DSL;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * No eager DataFixer optimisation. Vanilla {@code Main} calls {@code DataFixers.optimize(TYPES_FOR_LEVEL_LIST)} at boot so old
 * level.dat files in the world list upgrade faster. Here (single-thread executor = inline) it cost ~4.8 s of boot and left
 * DFU's static rewrite cache holding ~20M objects (~600 MB of the ~1.36 GB page heap at the title screen: Everywhere/Func/
 * RewriteCacheKey/OrElse/All/RewriteResult/... x ~1.38M each), which every major GC then has to mark. Without it DFU builds
 * rules lazily, only for data that actually needs upgrading; current-version data skips the fixer entirely.
 */
public final class net_minecraft_util_datafix_DataFixers {
    private net_minecraft_util_datafix_DataFixers() {}

    public static CompletableFuture<?> override_optimize(Set<DSL.TypeReference> types) {
        return CompletableFuture.completedFuture(null);
    }
}
