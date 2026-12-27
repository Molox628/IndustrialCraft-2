package ic2.port.equipment.mixin;

import ic2.port.boats.IndustrialBoat;
import net.minecraft.core.Holder;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keep AbstractBoat's three surface tests in agreement. Only the predicate changes,
 * so vanilla still samples the true fluid's height, source state and current.
 */
@Mixin(AbstractBoat.class)
abstract class BoatFluidMixin {
    @Group(name = "ic2$boatFluid", min = 3, max = 3)
    @Redirect(method = {"getWaterLevelAbove", "checkInWater", "isUnderwater"}, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean ic2$canFloat(FluidState fluid, TagKey<Fluid> tag) {
        return fluid.is(tag) || tag == FluidTags.WATER && (Object)this instanceof IndustrialBoat boat
                && boat.additionalSurface(fluid.typeHolder());
    }

    // NeoForge replaces FluidState.is(WATER) with its supportsBoating hook.
    @Group(name = "ic2$boatFluid", min = 3, max = 3)
    @ModifyArg(method = {"getWaterLevelAbove", "checkInWater", "isUnderwater"}, require = 0, index = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/boat/AbstractBoat;canBoatInFluid(Lnet/minecraft/core/Holder;)Z"))
    private Holder<Fluid> ic2$boatFluid(Holder<Fluid> fluid) {
        return (Object)this instanceof IndustrialBoat boat && boat.additionalSurface(fluid)
                ? Fluids.WATER.builtInRegistryHolder() : fluid;
    }

    // Limit this to the paddle loop. The two steering packet queries above it must see the real inputs.
    @WrapOperation(method = "tick", require = 1, allow = 1,
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/vehicle/boat/AbstractBoat;tickBubbleColumn()V")),
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/vehicle/boat/AbstractBoat;getPaddleState(I)Z"))
    private boolean ic2$paddle(AbstractBoat hull, int side, Operation<Boolean> original) {
        boolean moving = original.call(hull, side);
        if (!(hull instanceof IndustrialBoat boat)) return moving;
        boat.row(side, moving);
        return false; // Skip the separate vanilla splash and its .3926991 radian advance.
    }
}
