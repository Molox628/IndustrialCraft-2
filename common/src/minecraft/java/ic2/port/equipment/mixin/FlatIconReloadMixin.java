package ic2.port.equipment.mixin;

import ic2.port.audio.MachineSprites;
import ic2.port.client.FlatIcons;
import ic2.port.transport.TankWater;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModelManager.class)
abstract class FlatIconReloadMixin {
    @Shadow private Map<Identifier, ItemModel> bakedItemStackModels;

    @Inject(method = "reload", at = @At("HEAD"))
    private void ic2$invalidate(CallbackInfoReturnable<?> ci) {
        FlatIcons.clear();
        TankWater.clear();
        MachineSprites.clear();
    }

    @Inject(method = "apply", at = @At("RETURN"))
    private void ic2$prepare(CallbackInfo ci) {
        var mc = Minecraft.getInstance();
        if (mc != null && mc.getModelManager() == (Object)this) {
            FlatIcons.prepare(mc.getResourceManager(), bakedItemStackModels);
            TankWater.prepare(mc.getResourceManager());
            MachineSprites.prepare(mc.getResourceManager());
        }
    }
}
