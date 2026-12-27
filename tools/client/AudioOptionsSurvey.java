package ic2probe;

import com.mojang.blaze3d.platform.InputConstants;
import ic2.port.audio.AudioContent;
import ic2.port.config.ExperimentalConfig;
import java.util.ArrayList;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.regex.Pattern;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/** Run only via UXProbe in a disposable IC2Review profile containing an explicit [audio] volume. */
final class AudioOptionsSurvey {
    private final EnumMap<SoundSource, Double> initial = new EnumMap<>(SoundSource.class);
    private final boolean enabled = ExperimentalConfig.flag("audio/enabled", true)
            && (int)ExperimentalConfig.number("audio/maxSourceCount", 32) > 6;
    private final float start = (float)ExperimentalConfig.number("audio/volume", 1);
    private final Path file;
    private final String before, after;
    private final int valueOffset;
    private SoundOptionsScreen screen;
    private OptionsList options;
    private AbstractSliderButton slider;
    private int tick;

    AudioOptionsSurvey(Minecraft mc) throws Exception {
        Path home = mc.gameDirectory.toPath().toRealPath();
        file = home.resolve("config/IC2.ini");
        check(Files.isRegularFile(home.resolve("ic2-local-probe")) && file.toRealPath().equals(file),
                "disposable local profile required");
        before = Files.readString(file);
        // Keep a byte-for-byte oracle for every character except the changed setting.
        var section = Pattern.compile("(?m)^\\h*\\[audio]\\h*$").matcher(before);
        check(section.find(), "missing [audio] fixture");
        var next = Pattern.compile("(?m)^\\h*\\[").matcher(before);
        var value = Pattern.compile("(?m)^\\h*volume\\h*=\\h*([0-9.]+)").matcher(before)
                .region(section.end(), next.find(section.end()) ? next.start() : before.length());
        check(value.find() && Float.parseFloat(value.group(1)) == start, "initial audio/volume");
        valueOffset = value.start(1);
        after = before.substring(0, value.start(1)) + "0.50" + before.substring(value.end(1));
        for (var source : SoundSource.values())
            initial.put(source, mc.options.getSoundSourceOptionInstance(source).get());
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Audio options: " + what);
    }

    private void open(Minecraft mc) {
        screen = new SoundOptionsScreen(null, mc.options);
        mc.gui.setScreen(screen);
    }

    private void locate(Minecraft mc) {
        options = screen.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow();
        slider = null;
        for (ContainerObjectSelectionList.Entry<?> row : options.children()) {
            for (var child : row.children()) {
                if (child instanceof AbstractWidget button && button.getMessage().getString().startsWith("IC2: ")) {
                    check(slider == null && button instanceof AbstractSliderButton, "duplicate or invalid IC2 control");
                    slider = (AbstractSliderButton)button;
                    // Rows place their children at rendering time. Scroll first, then wait for a frame.
                    options.setScrollAmount(options.scrollAmount() + row.getContentY()
                            - options.getY() - (options.getHeight() - slider.getHeight()) / 2.0);
                }
            }
        }
        check((slider != null) == enabled, "slider visibility, enabled=" + enabled + ", volume=" + start);
        for (var source : SoundSource.values())
            check(options.findOption(mc.options.getSoundSourceOptionInstance(source)) != null, "lost " + source);
    }

    private void layout(Minecraft mc) {
        var voice = options.findOption(mc.options.getSoundSourceOptionInstance(SoundSource.VOICE));
        var ui = options.findOption(mc.options.getSoundSourceOptionInstance(SoundSource.UI));
        check(slider.isVisible() && slider.isActive() && slider.getWidth() == 150 && slider.getHeight() == 20,
                "size or availability");
        check(slider.getX() == screen.width / 2 + 5 && slider.getY() == voice.getY()
                && voice.getRight() < slider.getX() && ui.getY() >= slider.getBottom(), "voice / IC2 / UI grid");
        check(slider.getY() >= options.getY() && slider.getBottom() <= options.getBottom()
                && slider.getRight() <= screen.width, "clipped slider");
        System.out.println("IC2_AUDIO_GRID " + screen.width + "x" + screen.height
                + " " + slider.getX() + "," + slider.getY() + " 150x20");
    }

    private void label(float level) {
        String expected = "IC2: " + (level == 0 ? Component.translatable("options.off").getString()
                : (int)(level * 100f) + "%");
        String actual = slider.getMessage().getString();
        check(actual.equals(expected), "expected " + expected + ", got " + actual);
    }

    private MouseButtonEvent mouse(int dx) {
        return new MouseButtonEvent(slider.getX() + dx, slider.getY() + slider.getHeight() / 2.0,
                new MouseButtonInfo(1, 0));
    }

    private static void testCue(Minecraft mc, float expected) {
        var requests = new ArrayList<SoundInstance>();
        SoundEventListener capture = (instance, event, range, loaded) -> {
            if (instance.getIdentifier().toString().equals("ic2:treetap")) requests.add(instance);
        };
        mc.getSoundManager().addListener(capture);
        try {
            AudioContent.tapped(mc.player, AudioContent.sound("Tools/Treetap.ogg"));
        } finally {
            mc.getSoundManager().removeListener(capture);
        }
        check(requests.size() == (expected == 0 ? 0 : 1), "cue count " + requests.size());
        if (expected > 0) {
            var cue = requests.getFirst();
            check(cue.getSource() == SoundSource.MASTER && Math.abs(cue.getVolume() - expected) < 1e-6,
                    "IC2 cue source or gain " + cue.getSource() + " " + cue.getVolume());
        }
        System.out.println("IC2_OPTION_GAIN " + expected);
    }

    /** Capture the actual sprite command in GUI coordinates, before framebuffer scaling. */
    private static final class HandleCapture extends GuiGraphicsExtractor {
        private final AbstractSliderButton slider;
        private int offset = -1;

        HandleCapture(Minecraft mc, AbstractSliderButton slider, int x) {
            super(mc, new GuiRenderState(), slider.getX() + x, slider.getY() + slider.getHeight() / 2);
            this.slider = slider;
        }

        @Override public void blitSprite(GuiPipeline pipeline, Identifier sprite, int x, int y,
                                         int width, int height, int color) {
            if (sprite.getPath().equals("widget/slider_handle")
                    || sprite.getPath().equals("widget/slider_handle_highlighted")) {
                check(offset == -1, "duplicate handle");
                check(width == 8 && height == slider.getHeight() && y == slider.getY()
                        && x >= slider.getX() && x + width <= slider.getRight(), "handle geometry");
                offset = x - slider.getX();
            }
            super.blitSprite(pipeline, sprite, x, y, width, height, color);
        }

        int read() {
            slider.extractWidgetRenderState(this);
            check(offset >= 0, "missing handle");
            return offset;
        }
    }

    private void measure(Minecraft mc) throws Exception {
        var field = AbstractSliderButton.class.getDeclaredField("value");
        field.setAccessible(true);
        var rows = new ArrayList<String>();
        rows.add("x\tvolume\ttext\tsaved\tknob");
        int prev = 1;
        for (int x = -2; x <= 152; x++) {
            check(screen.mouseDragged(mouse(x), x - prev, 0), "drag at " + x);
            double value = field.getDouble(slider);
            int knob = new HandleCapture(mc, slider, x).read();
            check(value == field.getDouble(slider), "render changed value at " + x);
            check(x != 5 || knob == 1, "legacy handle at x=5, got " + knob);
            float level = (float)value;
            label(level);
            String text = level == 0 ? "IC2: OFF" : slider.getMessage().getString();
            String saved = Files.readString(file).substring(valueOffset);
            rows.add(x + "\t" + level + "\t" + text + "\t" + saved.substring(0, 4)
                    + "\t" + knob);
            prev = x;
        }
        Files.write(Path.of("audio-slider.tsv"), rows);
        System.out.println("IC2_SLIDER_CAPTURE count=" + (rows.size() - 1) + " scale=" + mc.getWindow().getGuiScale());
    }

    private void exercise(Minecraft mc) throws Exception {
        mc.setLastInputType(InputType.MOUSE);
        int middle = slider.getWidth() / 2;
        check(screen.mouseClicked(mouse(1), false) && slider.isFocused(), "click left edge");
        label(0);
        testCue(mc, 0);
        if (Boolean.getBoolean("ic2.recordSlider")) measure(mc);
        check(screen.mouseDragged(mouse(middle), middle - 1, 0), "drag to middle");
        label(.5f);
        testCue(mc, .5f);
        check(screen.mouseDragged(mouse(slider.getWidth() + 8), middle + 8, 0), "drag beyond right");
        label(1);
        testCue(mc, 1);
        check(screen.mouseDragged(mouse(-8), -slider.getWidth() - 16, 0), "drag beyond left");
        label(0);
        check(screen.mouseDragged(mouse(middle), middle + 8, 0), "restore midpoint");
        check(screen.mouseReleased(mouse(middle)) && !screen.isDragging() && !options.isDragging(), "release");
        check(!screen.mouseDragged(mouse(1), 1 - middle, 0), "drag after release");
        label(.5f);
        mc.setLastInputType(InputType.KEYBOARD_ARROW);
        check(screen.keyPressed(new KeyEvent(InputConstants.KEY_LEFT, 0, 0, false)), "left arrow");
        label(.5f - 1f / (slider.getWidth() - 8));
        check(screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0, false)), "right arrow");
        label(.5f);
    }

    boolean tick(Minecraft mc) throws Exception {
        if (screen != null) check(mc.gui.screen() == screen, "unexpected screen transition");
        switch (tick++) {
            case 0 -> open(mc);
            case 5, 23 -> locate(mc);
            case 10 -> {
                if (enabled) {
                    layout(mc);
                    label(start);
                    exercise(mc);
                }
            }
            case 15 -> UXProbe.screenshot(mc, "audio-options");
            case 18 -> open(mc);
            case 28 -> {
                if (enabled) {
                    layout(mc);
                    label(.5f);
                    testCue(mc, .5f);
                }
                check(Files.readString(file).equals(enabled ? after : before), "unexpected IC2.ini contents");
                for (var source : initial.keySet())
                    check(initial.get(source).equals(mc.options.getSoundSourceOptionInstance(source).get()),
                            "changed Minecraft volume " + source);
                mc.gui.setScreen(null);
                System.out.println("IC2_AUDIO_OPTIONS_PASS enabled=" + enabled + " initial=" + start
                        + " final=" + (enabled ? .5f : start) + " vanilla=" + initial.size());
                return true;
            }
        }
        return false;
    }
}
