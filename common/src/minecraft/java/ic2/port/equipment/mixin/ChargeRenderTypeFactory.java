package ic2.port.equipment.mixin;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(RenderType.class)
public interface ChargeRenderTypeFactory {
    @Invoker("create")
    static RenderType ic2$chargeType(String name, RenderSetup setup) {
        throw new AssertionError();
    }
}
