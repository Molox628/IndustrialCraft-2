package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ic2.port.audio.MachineAudioClient;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SoundOptionsScreen.class)
abstract class SoundOptionsMixin {
    @ModifyReturnValue(method = "getAllSoundOptionsExceptMaster", at = @At("RETURN"))
    private OptionInstance<?>[] ic2$volume(OptionInstance<?>[] options) {
        var slider = MachineAudioClient.volumeOption();
        if (slider == null) return options;
        var entries = new ArrayList<OptionInstance<?>>(Arrays.asList(options));
        var voice = Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.VOICE);
        int index = entries.indexOf(voice);
        entries.add(index < 0 ? entries.size() : index + 1, slider);
        return entries.toArray(OptionInstance<?>[]::new);
    }
}
