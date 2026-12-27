package ic2.port.fabric;

import com.mojang.blaze3d.vertex.PoseStack;
import ic2.port.devices.ChargeRenderer;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.client.renderer.v1.render.FabricOrderedSubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;

/** Fabric's BlockModelRenderState submits a snapshot of the mesh instead of calling setupModel. */
final class FabricChargeFlash extends ChargeRenderer.FlashCollector implements FabricOrderedSubmitNodeCollector {
    @Override public void submitBlockModel(PoseStack pose, Function<ChunkSectionLayer,RenderType> types,
            boolean translucent, List<BlockStateModelPart> parts, Mesh mesh, int[] tints, int light, int overlay, int outline) {
        flash(pose, parts, mesh == null || mesh.size() == 0 ? null : (matrix, vertices) ->
                mesh.forEach(quad -> {
                    for (int i = 0; i < BakedQuad.VERTEX_COUNT; i++)
                        vertices.addVertex(matrix, quad.x(i), quad.y(i), quad.z(i)).setColor(0xffffffff);
                }));
    }
}
