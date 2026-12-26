package com.ligxting.client;

import com.ligxting.ControlDeskBlock;
import com.ligxting.DeskBlockEntity;
import com.ligxting.Script;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.EditBoxWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/** The programming screen of the control desk. */
public class DeskScreen extends Screen {
    private final BlockPos pos;
    private final int lights;
    private String source;
    private String status = "";
    private EditBoxWidget editor;

    public DeskScreen(BlockPos pos, String source, int lights) {
        super(Text.literal("Lighting Control Desk"));
        this.pos = pos;
        this.source = source;
        this.lights = lights;
    }

    @Override
    protected void init() {
        int w = Math.min(320, width - 20);
        int x = (width - w) / 2;
        editor = new EditBoxWidget(textRenderer, x, 24, w, height - 96,
                Text.literal("all on"), Text.literal("Program"));
        editor.setMaxLength(Script.MAX_LENGTH);
        editor.setText(source);
        editor.setChangeListener(text -> source = text);
        addDrawableChild(editor);
        setInitialFocus(editor);

        addDrawableChild(ButtonWidget.builder(Text.literal("No music"), b -> {
            send(ControlDeskBlock.REMOVE_SONG);
            MusicClient.forget(pos);
        }).dimensions(x + w - 60, 2, 60, 18).build());

        String[] labels = {"Run", "Stop", "Save", "All on/off"};
        int[] actions = {ControlDeskBlock.RUN, ControlDeskBlock.STOP,
                ControlDeskBlock.SAVE, ControlDeskBlock.TOGGLE};
        addDrawableChild(ButtonWidget.builder(Text.literal("Joysticks and timeline"), b -> {
            send(ControlDeskBlock.SAVE);
            client.setScreen(new JoystickScreen(pos, source, lights));
        }).dimensions(x, height - 68, w / 2 - 2, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Speaker range"), b -> {
            send(ControlDeskBlock.SAVE);
            client.setScreen(new SpeakerScreen(this, pos));
        }).dimensions(x + w / 2, height - 68, w / 2 - 2, 20).build());
        int bw = w / 4;
        for (int i = 0; i < 4; i++) {
            int action = actions[i];
            addDrawableChild(ButtonWidget.builder(Text.literal(labels[i]), b -> send(action))
                    .dimensions(x + i * bw, height - 46, bw - 2, 20).build());
        }
    }

    private void send(int action) {
        String error = action == ControlDeskBlock.RUN ? DeskBlockEntity.check(source).error() : null;
        if (error != null) {
            status = error;
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(pos);
        buf.writeByte(action);
        buf.writeString(source, Script.MAX_LENGTH);
        ClientPlayNetworking.send(ControlDeskBlock.ACTION_PACKET, buf);
        status = switch (action) {
            case ControlDeskBlock.RUN -> "Running";
            case ControlDeskBlock.STOP -> "Stopped";
            case ControlDeskBlock.SAVE -> "Saved";
            case ControlDeskBlock.REMOVE_SONG -> "Music removed";
            default -> "Lights switched";
        };
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 3, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, MusicClient.describe(pos), width / 2, 13, 0x7FE0FF);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, height - 18, 0xFFE62B);
    }

    @Override
    public void filesDragged(List<Path> paths) {
        if (!paths.isEmpty()) MusicClient.upload(pos, paths.get(0));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}

/** Aim lights with two joysticks and save each look as a step on the timeline. */
class JoystickScreen extends Screen {
    private static final String[] COLOURS = {null, "white", "orange", "magenta", "light_blue", "yellow",
            "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final double[] WAITS = {0.5, 1, 2, 3, 5, 10};
    private static final double[] FADES = {0, 0.25, 0.5, 1, 2, 4, 8};
    private static final double[] BEAT_WAITS = {0.5, 1, 2, 4, 8, 16};
    private static final double[] BEAT_FADES = {0, 0.5, 1, 2, 4, 8};
    private static final int STICK = 64;
    private static final int BOX = 36;

    /** One timeline step: some commands followed by a wait. It is just lines of the desk's code. */
    private static final class Cue {
        final List<String> lines;
        String waitLine;

        Cue(List<String> lines, String waitLine) {
            this.lines = lines;
            this.waitLine = waitLine;
        }

        /** The number on the wait line, in whichever unit it was written. */
        double amount() {
            return waitLine == null ? 0 : JoystickScreen.amount(words(waitLine));
        }

        boolean inBeats() {
            return waitLine != null && waitLine.trim().toLowerCase(Locale.ROOT).endsWith("b");
        }
    }

    private final BlockPos pos;
    private final int lights;
    private final List<Cue> cues = new ArrayList<>();
    private final List<String> tail = new ArrayList<>();
    private boolean loop;
    private String source;

    private int selected;
    private int light; // 0 means all
    private int pan;
    private int tilt;
    private int length;
    private double size = 1;
    private boolean aimSet;
    private boolean beamSet;
    private String colour;
    private String power;
    private double wait = 1;
    private double fade = 1;
    private boolean beats; // the script has a bpm line
    private double bpm = 120;
    private final List<Long> taps = new ArrayList<>();
    private TextFieldWidget tempo;
    private static final Path AUTOSAVE_FILE =
            FabricLoader.getInstance().getConfigDir().resolve("ligxting-autosave.txt");
    private static boolean autosave = Files.exists(AUTOSAVE_FILE); // off until you switch it on
    private boolean saveDue;
    private boolean walking;

    private int dragging;
    private boolean previewDue;
    private int ticks;
    private String status;
    private int left;
    private int top;
    private int panel;

    JoystickScreen(BlockPos pos, String source, int lights) {
        super(Text.literal("Joysticks and Timeline"));
        this.pos = pos;
        this.source = source;
        this.lights = lights;
        this.status = lights == 0 ? "No lights linked. Click the desk with a stick, then each light." : "";
        read();
        selected = Math.max(0, cues.size() - 1);
        load();
    }

    private static String[] words(String line) {
        return line.trim().toLowerCase(Locale.ROOT).split("\\s+");
    }

    private static boolean isCommand(String line) {
        String t = line.trim();
        return !t.isEmpty() && !t.startsWith("#") && !isBpm(line);
    }

    private static boolean isBpm(String line) {
        String[] w = words(line);
        return w.length == 2 && w[0].equals("bpm");
    }

    /** The last number of a "wait 4b" or "all move 2" line, without its unit. */
    private static double amount(String[] w) {
        try {
            String word = w[w.length - 1];
            return Double.parseDouble(word.endsWith("b") ? word.substring(0, word.length() - 1) : word);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** A cue's wait in the units the timeline is showing. */
    private double shown(Cue cue) {
        if (cue.inBeats() == beats) return cue.amount();
        return beats ? cue.amount() * bpm / 60 : cue.amount() * 60 / bpm;
    }

    private String unit() {
        return beats ? "b" : "";
    }

    // ---- code <-> timeline ----

    private void read() {
        List<String> current = new ArrayList<>();
        for (String line : source.split("\n", -1)) {
            String[] w = words(line);
            if (!beats && isBpm(line) && amount(w) >= 20 && amount(w) <= 300) {
                beats = true;
                bpm = amount(w);
                wait = 4;
            }
            if (w[0].equals("wait")) {
                cues.add(new Cue(current, line));
                current = new ArrayList<>();
            } else if (w[0].equals("loop") && w.length == 1) {
                loop = true;
            } else {
                current.add(line);
            }
        }
        if (current.stream().anyMatch(JoystickScreen::isCommand)) {
            cues.add(new Cue(current, null));
        } else {
            current.stream().filter(line -> !line.isBlank()).forEach(tail::add);
        }
    }

    private String write() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < cues.size(); i++) {
            Cue cue = cues.get(i);
            out.addAll(cue.lines);
            if (cue.waitLine == null && (loop || i < cues.size() - 1)) cue.waitLine = "wait 1";
            if (cue.waitLine != null) out.add(cue.waitLine);
        }
        out.addAll(tail);
        if (beats) {
            // The tempo has to come before the first beat that uses it.
            for (int i = 0; i < out.size(); i++) {
                if (isBpm(out.get(i))) {
                    out.remove(i);
                    break;
                }
            }
            out.add(0, "bpm " + number(bpm));
        }
        if (loop && !cues.isEmpty()) out.add("loop");
        return String.join("\n", out);
    }

    private String target() {
        return light == 0 ? "all" : String.valueOf(light);
    }

    private static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value);
    }

    private List<String> commands(String move) {
        String t = target();
        List<String> list = new ArrayList<>();
        if (aimSet) {
            list.add(t + " move " + move);
            list.add(t + " aim " + pan + " " + tilt);
        }
        if (beamSet) {
            list.add(t + " size " + String.format(Locale.ROOT, "%.2f", size));
            if (length > 0) list.add(t + " length " + length);
        }
        if (colour != null) list.add(t + " colour " + colour);
        if (power != null) list.add(t + " " + power);
        return list;
    }

    /** Reads the controls back from the code, up to the selected step. */
    private void load() {
        pan = 0;
        tilt = 0;
        size = 1;
        length = 0;
        aimSet = false;
        beamSet = false;
        colour = null;
        power = null;
        for (int i = 0; i <= selected && i < cues.size(); i++) {
            for (String line : cues.get(i).lines) {
                String[] w = words(line);
                if (w.length < 2 || !(w[0].equals("all") || w[0].equals(target()))) continue;
                try {
                    switch (w[1]) {
                        case "aim" -> {
                            pan = Integer.parseInt(w[2]);
                            tilt = Integer.parseInt(w[3]);
                            aimSet = true;
                        }
                        case "pan" -> {
                            pan = Integer.parseInt(w[2]);
                            aimSet = true;
                        }
                        case "tilt" -> {
                            tilt = Integer.parseInt(w[2]);
                            aimSet = true;
                        }
                        case "size" -> {
                            size = Double.parseDouble(w[2]);
                            beamSet = true;
                        }
                        case "length" -> {
                            length = Integer.parseInt(w[2]);
                            beamSet = true;
                        }
                        case "move" -> fade = amount(w);
                        case "colour", "color" -> colour = w[2];
                        case "on", "off" -> power = w[1];
                        default -> { }
                    }
                } catch (RuntimeException ignored) {
                    // A half typed line in the code editor: skip it.
                }
            }
        }
        if (selected < cues.size() && shown(cues.get(selected)) > 0) wait = shown(cues.get(selected));
    }

    // ---- editing ----

    private void commit(String message) {
        String next = write();
        if (next.length() > Script.MAX_LENGTH) {
            status = "The show is too long to save";
            return;
        }
        source = next;
        send(ControlDeskBlock.SAVE, source);
        String error = DeskBlockEntity.check(source).error();
        status = error != null ? error : message;
    }

    private void addStep() {
        saveDue = false;
        if (write().length() > Script.MAX_LENGTH - 300) {
            status = "The show is full";
            return;
        }
        int at = cues.isEmpty() ? 0 : selected + 1;
        if (at > 0 && cues.get(at - 1).waitLine == null) cues.get(at - 1).waitLine = "wait 1";
        cues.add(at, new Cue(new ArrayList<>(commands(number(fade) + unit())), "wait " + number(wait) + unit()));
        selected = at;
        commit("Added step " + (at + 1));
    }

    private void updateStep() {
        if (cues.isEmpty()) {
            addStep();
            return;
        }
        Cue cue = cues.get(selected);
        cue.lines.removeIf(line -> {
            String[] w = words(line);
            return w.length > 1 && w[0].equals(target())
                    && w[1].matches("aim|pan|tilt|move|size|length|colour|color|on|off");
        });
        cue.lines.addAll(commands(number(fade) + unit()));
        cue.waitLine = "wait " + number(wait) + unit();
        commit("Updated step " + (selected + 1));
    }

    private void deleteStep() {
        if (cues.isEmpty()) return;
        saveDue = false;
        Cue removed = cues.remove(selected);
        List<String> comments = removed.lines.stream().filter(line -> line.trim().startsWith("#")).toList();
        if (selected < cues.size()) cues.get(selected).lines.addAll(0, comments);
        else tail.addAll(comments);
        selected = Math.max(0, Math.min(selected, cues.size() - 1));
        load();
        commit("Step deleted");
        clearAndInit();
    }

    /** Shows the whole look of the selected step on the real lights. */
    private void select(int index) {
        if (cues.isEmpty()) return;
        flush();
        selected = MathHelper.clamp(index, 0, cues.size() - 1);
        load();
        List<String> scene = new ArrayList<>();
        if (beats) scene.add("bpm " + number(bpm));
        for (int i = 0; i <= selected; i++) {
            cues.get(i).lines.stream().filter(JoystickScreen::isCommand).forEach(scene::add);
        }
        send(ControlDeskBlock.PREVIEW, String.join("\n", scene));
        previewDue = false;
        clearAndInit();
    }

    private void send(int action, String text) {
        if (text.length() > Script.MAX_LENGTH) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(pos);
        buf.writeByte(action);
        buf.writeString(text, Script.MAX_LENGTH);
        ClientPlayNetworking.send(ControlDeskBlock.ACTION_PACKET, buf);
    }

    // ---- tempo ----

    private static double convert(double value, double factor, boolean toBeats) {
        double result = value * factor;
        return toBeats ? Math.max(0.25, Math.round(result * 4) / 4.0) : Math.max(0.1, Math.round(result * 100) / 100.0);
    }

    /** Rewrites every wait and fade into the other unit. Beats are rounded to quarter beats. */
    private void switchUnits() {
        flush();
        boolean toBeats = !beats;
        double factor = toBeats ? bpm / 60 : 60 / bpm;
        for (Cue cue : cues) {
            if (cue.waitLine != null && cue.inBeats() != toBeats) {
                cue.waitLine = "wait " + number(convert(cue.amount(), factor, toBeats)) + (toBeats ? "b" : "");
            }
            for (int i = 0; i < cue.lines.size(); i++) {
                String[] w = words(cue.lines.get(i));
                if (w.length == 3 && w[1].equals("move") && w[2].endsWith("b") != toBeats && amount(w) > 0) {
                    cue.lines.set(i, w[0] + " move " + number(convert(amount(w), factor, toBeats))
                            + (toBeats ? "b" : ""));
                }
            }
            if (!toBeats) cue.lines.removeIf(JoystickScreen::isBpm);
        }
        if (!toBeats) tail.removeIf(JoystickScreen::isBpm);
        beats = toBeats;
        wait = beats ? 4 : 1;
        fade = 1;
        load();
        commit(beats ? "Timing in beats at " + number(bpm) + " BPM" : "Timing in seconds");
        clearAndInit();
    }

    private void setTempo(String text) {
        double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return;
        }
        if (value < 20 || value > 300) return;
        bpm = Math.round(value * 100) / 100.0;
        if (beats) commit("Tempo " + number(bpm) + " BPM");
    }

    /** Press in time with the song: the tempo is worked out from the fourth press on. */
    private void tap() {
        long now = System.currentTimeMillis();
        if (!taps.isEmpty() && now - taps.get(taps.size() - 1) > 2500) taps.clear();
        taps.add(now);
        if (taps.size() > 9) taps.remove(0);
        if (taps.size() < 4) {
            status = "Keep tapping...";
            return;
        }
        long span = now - taps.get(0);
        tempo.setText(number(Math.round(60000.0 * (taps.size() - 1) / Math.max(1, span))));
    }

    // ---- walking around with the screen open ----

    private KeyBinding[] movementKeys() {
        GameOptions o = client.options;
        return new KeyBinding[] {o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.jumpKey, o.sneakKey, o.sprintKey};
    }

    private boolean moveKey(int keyCode, int scanCode, boolean down) {
        if (!walking) return false;
        for (KeyBinding key : movementKeys()) {
            if (key.matchesKey(keyCode, scanCode)) {
                key.setPressed(down);
                return true; // so that space does not also press a button
            }
        }
        return false;
    }

    private void releaseKeys() {
        for (KeyBinding key : movementKeys()) key.setPressed(false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return moveKey(keyCode, scanCode, true) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return moveKey(keyCode, scanCode, false) || super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        // While walking, only numbers can be typed, so WASD stays out of the BPM box.
        if (walking && !Character.isDigit(chr) && chr != '.') return true;
        return super.charTyped(chr, modifiers);
    }

    // ---- autosave ----

    /** Call after anything that edits the look of the selected step. */
    private void edited() {
        if (autosave) saveDue = true;
    }

    private void flush() {
        if (!saveDue) return;
        saveDue = false;
        updateStep();
    }

    private void toggleAutosave() {
        autosave = !autosave;
        saveDue = false;
        try {
            if (autosave) Files.writeString(AUTOSAVE_FILE, "on");
            else Files.deleteIfExists(AUTOSAVE_FILE);
        } catch (IOException ignored) {
            // The choice still applies until the game is closed.
        }
        status = autosave ? "Autosave on: edits change the selected step" : "Autosave off: press Update to save";
        clearAndInit();
    }

    @Override
    public void removed() {
        flush();
        releaseKeys();
    }

    // ---- screen ----

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 18).build());
    }

    private static double cycle(double[] values, double now) {
        for (double value : values) {
            if (value > now) return value;
        }
        return values[0];
    }

    private void changeLight(int by) {
        flush();
        light = Math.floorMod(light + by, lights + 1);
        load();
        clearAndInit();
    }

    @Override
    protected void init() {
        panel = Math.min(320, width - 8);
        left = (width - panel) / 2;
        top = height - 134;
        int x = left + STICK + 6;
        int w = panel - 2 * STICK - 12;
        int half = w / 2;
        int third = w / 3;

        int mid = width / 2;
        button(beats ? "Timing: BPM" : "Timing: Seconds", mid - 130, 42, 104, this::switchUnits);
        tempo = new TextFieldWidget(textRenderer, mid - 2, 42, 54, 18, Text.literal("BPM"));
        tempo.setMaxLength(6);
        tempo.setText(number(bpm));
        tempo.setChangedListener(this::setTempo);
        addDrawableChild(tempo);
        button("Tap", mid + 58, 42, 40, this::tap);

        button(autosave ? "Autosave: on" : "Autosave: off", mid - 130, 62, 128, this::toggleAutosave);
        button(walking ? "Walk: on" : "Walk: off", mid + 2, 62, 128, () -> {
            walking = !walking;
            releaseKeys();
            status = walking ? "Move as normal. Hold right click and drag to look. Esc closes." : "";
            clearAndInit();
        });

        button("<", left, top, 14, () -> select(selected - 1));
        button(">", left + panel - 14, top, 14, () -> select(selected + 1));

        button("-", x, top + 26, 18, () -> changeLight(-1));
        button(light == 0 ? "All lights" : "Light " + light, x + 20, top + 26, w - 40, () -> changeLight(1));
        button("+", x + w - 18, top + 26, 18, () -> changeLight(1));

        button(colour == null ? "Colour: keep" : colour.replace('_', ' '), x, top + 46, half - 1, () -> {
            int i = Arrays.asList(COLOURS).indexOf(colour);
            colour = COLOURS[(i + 1) % COLOURS.length];
            edited();
            previewDue = true;
            clearAndInit();
        });
        button("Power: " + (power == null ? "keep" : power), x + half, top + 46, half, () -> {
            power = power == null ? "on" : power.equals("on") ? "off" : null;
            edited();
            previewDue = true;
            clearAndInit();
        });
        button("Wait " + number(wait) + (beats ? " beats" : "s"), x, top + 66, half - 1, () -> {
            wait = cycle(beats ? BEAT_WAITS : WAITS, wait);
            edited();
            clearAndInit();
        });
        button("Fade " + number(fade) + (beats ? " beats" : "s"), x + half, top + 66, half, () -> {
            fade = cycle(beats ? BEAT_FADES : FADES, fade);
            edited();
            clearAndInit();
        });
        button("Add", x, top + 86, third - 1, () -> {
            addStep();
            clearAndInit();
        });
        button("Update", x + third, top + 86, third - 1, () -> {
            updateStep();
            clearAndInit();
        });
        button("Delete", x + 2 * third, top + 86, third, this::deleteStep);

        int fifth = panel / 5;
        button("Play", left, top + 114, fifth - 1, () -> {
            flush();
            String error = DeskBlockEntity.check(source).error();
            previewDue = false;
            if (error == null) send(ControlDeskBlock.RUN, source);
            status = error == null ? "Playing" : error;
        });
        button("Stop", left + fifth, top + 114, fifth - 1, () -> {
            flush();
            send(ControlDeskBlock.STOP, source);
            status = "Stopped";
        });
        button(loop ? "Loop: on" : "Loop: off", left + 2 * fifth, top + 114, fifth - 1, () -> {
            loop = !loop;
            commit(loop ? "Loop on" : "Loop off");
            clearAndInit();
        });
        button("Centre", left + 3 * fifth, top + 114, fifth - 1, () -> {
            pan = 0;
            tilt = 0;
            aimSet = true;
            edited();
            previewDue = true;
        });
        button("Code", left + 4 * fifth, top + 114, fifth,
                () -> {
                    flush();
                    client.setScreen(new DeskScreen(pos, source, lights));
                });
    }

    /** No dimming, so you can watch the lights move behind the controls. */
    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(left - 4, top - 4, left + panel + 4, height, 0xC0101018);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 6, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, 18, 0xFFE62B);
        context.drawCenteredTextWithShadow(textRenderer, MusicClient.describe(pos), width / 2, 30, 0x7FE0FF);

        int visible = visibleBoxes();
        int first = firstBox();
        double time = 0;
        for (int i = 0; i < cues.size(); i++) {
            if (i >= first && i < first + visible) {
                int bx = left + 16 + (i - first) * BOX;
                context.fill(bx, top, bx + BOX - 2, top + 22, i == selected ? 0xFF9B30FF : 0xFF3A3A48);
                context.drawCenteredTextWithShadow(textRenderer, String.valueOf(i + 1), bx + 17, top + 2, 0xFFFFFF);
                // Beats are shown as bar.beat, counting four beats to the bar.
                String at = beats
                        ? (int) (time / 4) + 1 + "." + number(Math.round((time % 4 + 1) * 100) / 100.0)
                        : number(Math.round(time * 10) / 10.0) + "s";
                context.drawCenteredTextWithShadow(textRenderer, at, bx + 17, top + 12, 0xBBBBBB);
            }
            time += shown(cues.get(i));
        }
        if (cues.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, "Empty timeline: press Add", width / 2, top + 7, 0xBBBBBB);
        }

        context.drawTextWithShadow(textRenderer, "BPM", width / 2 - 23, 47, 0xFFFFFF);
        int sy = top + 26;
        int right = left + panel - STICK;
        stick(context, left, sy, pan / 180.0, tilt / 135.0);
        stick(context, right, sy, (size - 0.25) / 4.75 * 2 - 1, ((length == 0 ? 16 : length) - 1) / 63.0 * 2 - 1);
        label(context, "Pan " + pan, left, sy + 67);
        label(context, "Tilt " + tilt, left, sy + 77);
        label(context, "Width " + String.format(Locale.ROOT, "%.1f", size), right, sy + 67);
        label(context, length == 0 ? "Length auto" : "Length " + length, right, sy + 77);
    }

    private void label(DrawContext context, String text, int x, int y) {
        context.drawCenteredTextWithShadow(textRenderer, text, x + STICK / 2, y, 0xDDDDDD);
    }

    private void stick(DrawContext context, int x, int y, double dx, double dy) {
        context.fill(x, y, x + STICK, y + STICK, 0xFF22222C);
        context.drawBorder(x, y, STICK, STICK, 0xFF8888A0);
        context.fill(x + STICK / 2, y + 4, x + STICK / 2 + 1, y + STICK - 4, 0xFF55556A);
        context.fill(x + 4, y + STICK / 2, x + STICK - 4, y + STICK / 2 + 1, 0xFF55556A);
        int kx = x + STICK / 2 + (int) (MathHelper.clamp(dx, -1, 1) * (STICK / 2 - 6));
        int ky = y + STICK / 2 - (int) (MathHelper.clamp(dy, -1, 1) * (STICK / 2 - 6));
        context.fill(kx - 5, ky - 5, kx + 5, ky + 5, 0xFFFFFFFF);
        context.fill(kx - 3, ky - 3, kx + 3, ky + 3, 0xFF9B30FF);
    }

    private int visibleBoxes() {
        return Math.max(1, (panel - 32) / BOX);
    }

    private int firstBox() {
        return Math.max(0, selected - visibleBoxes() + 1);
    }

    private void drag(double mouseX, double mouseY) {
        int x = dragging == 1 ? left : left + panel - STICK;
        double dx = MathHelper.clamp((mouseX - x - STICK / 2.0) / (STICK / 2.0 - 6), -1, 1);
        double dy = MathHelper.clamp((top + 26 + STICK / 2.0 - mouseY) / (STICK / 2.0 - 6), -1, 1);
        if (dragging == 1) {
            pan = (int) Math.round(dx * 180);
            tilt = (int) Math.round(dy * 135);
            aimSet = true;
        } else {
            size = Math.round((0.25 + (dx + 1) / 2 * 4.75) * 20) / 20.0;
            length = (int) Math.round(1 + (dy + 1) / 2 * 63);
            beamSet = true;
        }
        previewDue = true;
        edited();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (walking && button == 1) return true; // the start of a look-around drag
        if (button == 0 && mouseY >= top + 26 && mouseY < top + 26 + STICK) {
            if (mouseX >= left && mouseX < left + STICK) dragging = 1;
            else if (mouseX >= left + panel - STICK && mouseX < left + panel) dragging = 2;
            if (dragging != 0) {
                drag(mouseX, mouseY);
                return true;
            }
        }
        if (button == 0 && mouseY >= top && mouseY < top + 22 && mouseX >= left + 16
                && mouseX < left + 16 + visibleBoxes() * BOX) {
            int index = firstBox() + (int) (mouseX - left - 16) / BOX;
            if (index < cues.size()) {
                select(index);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (walking && button == 1 && client.player != null) {
            client.player.changeLookDirection(deltaX * 8, deltaY * 8);
            return true;
        }
        if (dragging != 0) {
            drag(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = 0;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void tick() {
        // Wait for the stick to be let go before saving.
        if (dragging == 0) flush();
        // At most ten previews a second while a stick is being dragged.
        if (++ticks % 2 == 0 && previewDue) {
            previewDue = false;
            send(ControlDeskBlock.PREVIEW, String.join("\n", commands("0.1")));
        }
    }

    @Override
    public void filesDragged(List<Path> paths) {
        if (!paths.isEmpty()) MusicClient.upload(pos, paths.get(0));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
