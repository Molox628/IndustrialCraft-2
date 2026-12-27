package ic2.port.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ic2.port.RubberContent;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemStack.class)
abstract class TreetapMixin {
    @Unique private static final ResourceKey<Item> ic2$manualTap = ResourceKey.create(Registries.ITEM,Identifier.parse("ic2:treetap"));
    @Unique private static final ResourceKey<Item> ic2$electricTap = ResourceKey.create(Registries.ITEM,Identifier.parse("ic2:electric_treetap"));

    @Unique private static final ResourceKey<Item> ic2$hoe = ResourceKey.create(Registries.ITEM,Identifier.parse("ic2:electric_hoe"));

    // The returned result can be FAIL or PASS even when a dry hole disappears.
    @WrapOperation(method="useOn", at=@At(value="INVOKE",
            target="Lnet/neoforged/neoforge/common/CommonHooks;onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult ic2$finishTap(UseOnContext context, Operation<InteractionResult> original) {
        var tool=context.getItemInHand();
        if (!tool.is(ic2$manualTap) && !tool.is(ic2$electricTap) && !tool.is(ic2$hoe)) return original.call(context);
        var level=context.getLevel();
        if (level.captureBlockSnapshots || level.restoringBlockSnapshots || !level.capturedBlockSnapshots.isEmpty())
            return InteractionResult.FAIL;
        var before=tool.copy();
        var result=RubberContent.withTap(context,() -> original.call(context),
                (oldState,newState) -> ic2$publishTap(context,before,oldState,newState));
        if (result.consumesAction() && tool.isEmpty())
            EventHooks.onPlayerDestroyItem(context.getPlayer(),before,context.getHand());
        return result;
    }

    // CommonHooks only publishes snapshots for a consuming result. Validate and publish this
    // single block change first, including the no-resin case. Leave stats and adventure checks to Neo.
    @Unique
    private static boolean ic2$publishTap(UseOnContext context, ItemStack before, BlockState oldState, BlockState newState) {
        var level=context.getLevel();
        var pos=context.getClickedPos();
        var player=context.getPlayer();
        if (!level.captureBlockSnapshots || level.capturedBlockSnapshots.size()!=1) return false;
        var snapshot=level.capturedBlockSnapshots.getFirst();
        if (snapshot.getLevel()!=level || !snapshot.getPos().equals(pos) || snapshot.getState()!=oldState) return false;
        level.capturedBlockSnapshots.removeFirst();
        level.captureBlockSnapshots=false;
        boolean accepted=false;
        try {
            if (snapshot.getCurrentState()!=newState || EventHooks.onBlockPlace(player,snapshot,context.getClickedFace())
                    || snapshot.getCurrentState()!=newState || !player.isAlive()
                    || player.getItemInHand(context.getHand())!=context.getItemInHand()
                    || !ItemStack.matches(before,context.getItemInHand())) return false;
            newState.onPlace(level,pos,oldState,false);
            level.markAndNotifyBlock(pos,level.getChunkAt(pos),oldState,newState,snapshot.getFlags(),Block.UPDATE_LIMIT);
            accepted=snapshot.getCurrentState()==newState && player.isAlive()
                    && player.getItemInHand(context.getHand())==context.getItemInHand()
                    && ItemStack.matches(before,context.getItemInHand());
            return accepted;
        } finally {
            // A listener replacing the block owns its new state and any block entity.
            if (!accepted && snapshot.getCurrentState()==newState) {
                level.restoringBlockSnapshots=true;
                try { snapshot.restore(Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE); }
                finally { level.restoringBlockSnapshots=false; }
            }
        }
    }
}
