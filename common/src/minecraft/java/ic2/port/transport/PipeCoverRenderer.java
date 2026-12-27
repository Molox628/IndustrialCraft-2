package ic2.port.transport;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.architectury.registry.client.rendering.BlockEntityRendererRegistry;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** PipeModel's 0.1-block cover plates. Only a six-bit mask crosses the network. */
final class PipeCoverRenderer implements BlockEntityRenderer<TransportEntity, PipeCoverRenderer.State> {
    private static final Identifier TEXTURE = Identifier.parse("ic2:textures/block/pipe_side.png");
    static final class State extends BlockEntityRenderState {
        int mask, tint;
    }

    static void register() {
        TransportContent.type.listen(type -> BlockEntityRendererRegistry.<TransportEntity,State>register(
                type, ctx -> new PipeCoverRenderer()));
    }
    @Override public State createRenderState() { return new State(); }
    @Override public boolean shouldRender(TransportEntity tile, Vec3 camera) {
        return tile.coverMask() != 0 && BlockEntityRenderer.super.shouldRender(tile, camera);
    }
    @Override public void extractRenderState(TransportEntity tile, State state, float partial, Vec3 camera,
                                             ModelFeatureRenderer.CrumblingOverlay cracks) {
        BlockEntityRenderer.super.extractRenderState(tile, state, partial, camera, cracks);
        state.mask = tile.coverMask();
        state.tint = tile.getBlockState().getBlock() instanceof TransportContent.Pipe pipe ? pipe.tint : -1;
    }

    @Override public void submit(State state, PoseStack pose, SubmitNodeCollector output, CameraRenderState camera) {
        int light = state.lightCoords, tint = state.tint;
        for (Direction side : Direction.values()) {
            if ((state.mask & 1 << side.ordinal()) == 0) continue;
            output.submitCustomGeometry(pose, RenderTypes.entitySolid(TEXTURE),
                    (matrix, vertices) -> plate(matrix, vertices, light, tint, side));
        }
    }

    private static void plate(PoseStack.Pose pose, VertexConsumer out, int light, int tint, Direction side) {
        int dx = side.getStepX(), dy = side.getStepY(), dz = side.getStepZ();
        for (Direction face : Direction.values()) {
            int x = face.getStepX(), y = face.getStepY(), z = face.getStepZ();
            float plane = x + y + z > 0 ? 1 : 0;
            for (int i = 0; i < 4; i++) {
                float u = i == 1 || i == 2 ? 1 : 0;
                float v = i < 2 ? 0 : 1;
                if (z - x - y < 0) u = 1 - u;
                float px = coordinate(x == 0 ? u : plane, dx);
                float py = coordinate(y == 0 ? v : plane, dy);
                float pz = coordinate(z != 0 ? plane : x != 0 ? u : v, dz);
                // Keep the small depth offset out of the texture coordinates.
                out.addVertex(pose, px + .0001f * dx, py + .0001f * dy, pz + .0001f * dz)
                        .setColor(tint).setUv(x == 0 ? px : pz, y == 0 ? py : pz)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,x,y,z);
            }
        }
    }

    private static float coordinate(float value, int side) {
        return side == 0 ? value : (side > 0 ? .9f : 0f) + value * .1f;
    }
}
