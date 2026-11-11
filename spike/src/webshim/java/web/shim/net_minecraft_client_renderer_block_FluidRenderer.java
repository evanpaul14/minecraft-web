package web.shim;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Yield point for section meshing, like net_minecraft_client_renderer_block_ModelBlockRenderer: water and lava blocks have
 * an invisible block model, so {@code SectionCompiler.compile} never calls {@code tesselateBlock} for them and a section of
 * ocean (up to 4096 fluid blocks) compiled without a single yield. Other callers (main thread) pass straight through.
 */
public final class net_minecraft_client_renderer_block_FluidRenderer {
    private net_minecraft_client_renderer_block_FluidRenderer() {}

    public static void override_tesselate(FluidRenderer self, BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output,
            BlockState blockState, FluidState fluidState) {
        net_minecraft_TracingExecutor.meshYield();
        self.tesselate(level, pos, output, blockState, fluidState);
    }
}
