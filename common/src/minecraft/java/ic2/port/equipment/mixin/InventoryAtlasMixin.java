package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import ic2.port.client.InventoryIcons;
import ic2.port.client.InventoryLight;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiItemAtlas.class)
abstract class InventoryAtlasMixin {
    @Unique private final EnumMap<InventoryLight, GpuBuffer> ic2$lights = new EnumMap<>(InventoryLight.class);

    @Inject(method = "drawToSlot", at = @At("HEAD"))
    private void ic2$prepare(int x, int y, boolean clear, ItemStackRenderState state, CallbackInfo callback) {
        var light = ic2$profile(state);
        if (light == null || ic2$lights.containsKey(light)) return;
        // Allocate before opening the pass. Each std140 vec3 starts on a 16-byte boundary.
        try (var stack = MemoryStack.stackPush()) {
            var data = stack.malloc(32);
            for (var v : List.of(light.first(), light.second()))
                data.putFloat(v.x()).putFloat(v.y()).putFloat(v.z()).putFloat(0);
            ic2$lights.put(light, RenderSystem.getDevice().createBuffer(
                    () -> "IC2 inventory lighting", GpuBuffer.USAGE_UNIFORM, data.flip()));
        }
    }

    @Unique private static InventoryLight ic2$profile(ItemStackRenderState state) {
        if (state instanceof TrackingItemStackRenderState tracked
                && tracked.getModelIdentity() instanceof List<?> key && !key.isEmpty()
                && key.getLast() instanceof InventoryLight light) return light;
        return null;
    }

    // Check ownership only on an atlas miss, never on every GUI frame.
    @Unique private static boolean ic2$original(ItemStackRenderState state) {
        var key = (List<?>) ((TrackingItemStackRenderState) state).getModelIdentity();
        return key.size() >= 2 && key.get(key.size()-2) instanceof Identifier id && InventoryIcons.owns(id);
    }

    // PreparedRenderType binds the game defaults again for each layer. Scope the
    // slice to this slot's draw, including all its layers, without editing the shared UBO.
    @WrapOperation(method = "drawToSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderAllFeatures("
                    + "Lcom/mojang/renderpearl/api/commands/RenderPass;"
                    + "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;)V"))
    private void ic2$draw(RenderPass pass, FeatureRenderDispatcher.PreparedFrame frame,
                          Operation<Void> render, int x, int y, boolean clear, ItemStackRenderState state) {
        var light = ic2$profile(state);
        if (light == null || !ic2$original(state)) {
            render.call(pass, frame);
            return;
        }
        var previous = RenderSystem.getShaderLights();
        try {
            var slice = ic2$lights.get(light).slice();
            RenderSystem.setShaderLights(slice);
            pass.setUniform("Lighting", slice);
            render.call(pass, frame);
        } finally {
            RenderSystem.setShaderLights(previous);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void ic2$close(CallbackInfo callback) {
        ic2$lights.values().forEach(GpuBuffer::close);
        ic2$lights.clear();
    }
}
