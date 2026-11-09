package web.shim;

import com.mojang.datafixers.DataFixer;
import java.util.concurrent.Executor;
import java.util.concurrent.WebBackgroundExecutor;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.entity.ChunkStatusUpdateListener;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * ChunkMap runs world generation (its "worldgen" ConsecutiveExecutor and ChunkTaskDispatcher), lighting and chunk ticket updates
 * on the executor it is given: the server's background pool, which is inline here, so all generation ran on the server thread
 * inside waitUntilNextTick (~1-2 TPS while chunks generate). It gets a real background fiber instead, as on the JVM; results
 * reach the server thread through its BlockableEventLoop as before.
 */
public final class net_minecraft_server_level_ChunkMap {
    private net_minecraft_server_level_ChunkMap() {}

    public static ChunkMap override__new(ServerLevel level, LevelStorageSource.LevelStorageAccess storage, DataFixer fixerUpper,
            StructureTemplateManager structureManager, Executor executor, BlockableEventLoop<Runnable> mainThreadExecutor,
            LightChunkGetter chunkGetter, ChunkGenerator generator, ChunkStatusUpdateListener chunkStatusListener,
            TicketStorage ticketStorage, int serverViewDistance, boolean syncWrites) {
        return new ChunkMap(level, storage, fixerUpper, structureManager, WebBackgroundExecutor.worldgen(), mainThreadExecutor,
            chunkGetter, generator, chunkStatusListener, ticketStorage, serverViewDistance, syncWrites);
    }
}
