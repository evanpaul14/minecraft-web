package web.shim;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Yield point for section meshing: one call per block of a section compile, so the mesher fiber can hand the CPU back to the
 * render loop in the middle of a section (see net_minecraft_TracingExecutor). Other callers (main thread) pass straight through.
 */
public final class net_minecraft_client_renderer_block_ModelBlockRenderer {
    private net_minecraft_client_renderer_block_ModelBlockRenderer() {}

    public static void override_tesselateBlock(ModelBlockRenderer self, BlockQuadOutput output, float x, float y, float z,
            BlockAndTintGetter level, BlockPos pos, BlockState state, BlockStateModel model, long seed) {
        net_minecraft_TracingExecutor.meshYield();
        self.tesselateBlock(output, x, y, z, level, pos, state, model, seed);
    }
}
