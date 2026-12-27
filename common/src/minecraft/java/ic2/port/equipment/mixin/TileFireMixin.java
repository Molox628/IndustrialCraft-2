package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;

/** Legacy BlockTileEntity supplied a face for adjacent fire without giving the block
 * any chance to spread or be consumed. The placed dynamite link is new in this port. */
@Mixin(FireBlock.class)
abstract class TileFireMixin {
    @Unique
    private static boolean ic2$supportsFire(BlockState state) {
        if (!state.hasBlockEntity() || state.getValueOrElse(BlockStateProperties.WATERLOGGED, false)) return false;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("ic2") && !id.getPath().equals("dynamite");
    }

    @Group(name = "ic2$fireFaces", min = 4, max = 4)
    @WrapOperation(method = {
            "getStateForPlacement(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            "isValidFireLocation", "tick"}, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/FireBlock;canBurn(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean ic2$fireFace(FireBlock fire, BlockState state, Operation<Boolean> original) {
        return original.call(fire,state) || ic2$supportsFire(state);
    }

    // NeoForge checks the adjacent block through the context-sensitive overload.
    @Group(name = "ic2$fireFaces", min = 4, max = 4)
    @WrapOperation(method = {
            "getStateForPlacement(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            "isValidFireLocation", "tick"}, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/FireBlock;canBurn(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
    private boolean ic2$fireFaceAt(FireBlock fire, BlockGetter level, BlockPos pos, Direction face,
                                   Operation<Boolean> original) {
        return original.call(fire,level,pos,face) || ic2$supportsFire(level.getBlockState(pos));
    }
}
