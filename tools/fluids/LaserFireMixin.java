package ic2test.cells.mixin;

import ic2test.cells.LaserFireRoll;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Test mod only. Intercept exactly one call site, never Level.getRandom() itself. */
@Mixin(targets="ic2.port.mining.LaserImpact",remap=false)
abstract class LaserFireMixin {
    @Redirect(method="breakBlock",require=1,allow=1,
            at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I"))
    private static int ic2test$fireRoll(RandomSource source,int bound) {
        return LaserFireRoll.nextInt(source,bound);
    }
}
