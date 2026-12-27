package ic2.port.audio;

import com.mojang.serialization.Codec;
import java.util.Optional;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Use the normal sound settings list, with the original integer mouse coordinates and float slider. */
final class VolumeSlider extends AbstractSliderButton {
    private final OptionInstance<Float> level;
    private final OptionInstance.ValueUpdateListener<? super Float> listener;

    private enum Range implements OptionInstance.ValueSet<Float> {
        INSTANCE;

        @Override public OptionInstance.ButtonFactory<Float> buttonFactory() {
            return (level, tooltip, options, x, y, width, listener) ->
                    new VolumeSlider(x, y, width, level, listener);
        }
        @Override public Optional<Float> validateValue(Float v) {
            return v >= 0 && v <= 1 ? Optional.of(v) : Optional.empty();
        }
        @Override public Codec<Float> codec() { return Codec.floatRange(0, 1); }
    }

    static OptionInstance<Float> create(float initial, OptionInstance.ValueUpdateListener<Float> changed) {
        return new OptionInstance<>("IC2", OptionInstance.noTooltip(), (caption, v) -> label(v),
                Range.INSTANCE, initial, changed);
    }

    private VolumeSlider(int x, int y, int width, OptionInstance<Float> level,
                         OptionInstance.ValueUpdateListener<? super Float> listener) {
        super(x, y, width, 20, label(level.get()), level.get());
        this.level = level;
        this.listener = listener;
    }

    private static Component label(float level) {
        return Component.literal("IC2: ").append(level == 0 ? Component.translatable("options.off")
                : Component.literal((int)(level * 100f) + "%"));
    }

    private static MouseButtonEvent atPixel(MouseButtonEvent e) {
        return new MouseButtonEvent(Math.floor(e.x()), e.y(), e.buttonInfo());
    }

    @Override public void onClick(MouseButtonEvent e, boolean doubleClick) {
        super.onClick(atPixel(e), doubleClick);
    }

    @Override protected void onDrag(MouseButtonEvent e, double dx, double dy) {
        super.onDrag(atPixel(e), dx, dy);
    }

    @Override protected void setValue(double value) { super.setValue((float)value); }

    @Override protected void updateMessage() { setMessage(label((float)value)); }

    @Override protected void applyValue() {
        level.set((float)value);
        listener.valueChanged(level.get());
    }

    @Override public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        // GuiButton multiplied as floats before truncating to a screen pixel.
        // The native renderer multiplies doubles, so retain that rounding here.
        double saved = value;
        int travel = getWidth() - HANDLE_WIDTH;
        try {
            if (travel > 0) value = Math.min(1, Math.nextUp((float)value * travel / (double)travel));
            super.extractWidgetRenderState(graphics);
        } finally {
            value = saved;
        }
    }
}
