package ic2.port.equipment.mixin;

import dev.architectury.hooks.PackRepositoryHooks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.PackResources;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ic2.port.client.ClientAssets;
import ic2.port.client.InventoryIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Install the resource source before the first client scan. Never touch server data packs. */
@Mixin(PackRepository.class)
abstract class ClientPackRepositoryMixin {
    @Unique private boolean ic2$registered;

    @Inject(method = "reload()V", at = @At("HEAD"))
    private void ic2$registerResources(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || ic2$registered || mc.getResourcePackRepository() != (Object) this) return;
        ic2$registered = true;
        PackRepositoryHooks.addSource((PackRepository) (Object) this, ClientAssets::discover);
    }

    // Required bottom packs can appear below both vanilla resource layers on first launch
    // and after an in-menu import. Move our own overlays only, leaving user packs above them.
    @Inject(method = "openAllSelected()Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void ic2$placeOverlays(CallbackInfoReturnable<List<PackResources>> ci) {
        if (!ic2$registered) return;
        var packs = new ArrayList<>(ci.getReturnValue());
        ic2$above(packs, "ic2/classic", "vanilla", "vanilla");
        ic2$above(packs, "ic2/foliage", "ic2", "mod/ic2");
        InventoryIcons.install(packs);
        ci.setReturnValue(List.copyOf(packs));
    }

    @Unique
    private static void ic2$above(List<PackResources> packs, String overlay, String fabric, String neoForge) {
        int position = -1;
        int base = -1;
        for (int i = 0; i < packs.size(); i++) {
            String id = packs.get(i).packId();
            if (overlay.equals(id)) position = i;
            if (fabric.equals(id) || neoForge.equals(id)) base = i;
        }
        // Removing the earlier entry shifts the insertion point back by one.
        if (position >= 0 && position < base) packs.add(base, packs.remove(position));
    }
}
