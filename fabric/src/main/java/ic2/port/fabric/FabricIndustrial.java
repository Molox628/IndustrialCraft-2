package ic2.port.fabric;

import ic2.port.IndustrialContent;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

public final class FabricIndustrial implements ModInitializer {
    @Override public void onInitialize() {
        IndustrialContent.register();
        var fire = FlammableBlockRegistry.getDefaultInstance();
        fire.add(BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:rubber_wood")).orElseThrow(), 4, 20);
        fire.add(BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:rubber_leaves")).orElseThrow(), 30, 20);
        fire.add(BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:wood_scaffold")).orElseThrow(), 8, 20);
        fire.add(BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:reinforced_wood_scaffold")).orElseThrow(), 8, 20);
        ic2.port.fabric.items.FabricItems.register();
        ic2.port.fabric.fluids.FabricCells.register();
        ic2.port.fabric.mining.FabricMining.register();
    }
}
