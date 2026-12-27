package ic2.port.neoforge;

import ic2.port.IndustrialContent;
import ic2.port.RubberContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.fml.common.Mod;

@Mod("ic2")
public final class NeoIndustrial {
    public NeoIndustrial(net.neoforged.bus.api.IEventBus bus) {
        IndustrialContent.register();
        RubberContent.setSaplingEvent(NeoIndustrial::selectTree);
        ic2.port.neoforge.items.NeoItems.register();
        ic2.port.explosion.Explosions.setHooks(new NeoExplosionHooks());
        ic2.port.neoforge.fluids.NeoCells.register(bus);
        ic2.port.neoforge.mining.NeoMining.register();
    }

    static Holder<Feature> selectTree(ServerLevel level, RandomSource random, BlockPos pos, Holder<Feature> original) {
        var event = EventHooks.fireBlockGrowFeature(level,random,pos,original);
        return event.isCanceled() ? null : event.getFeature();
    }
}
