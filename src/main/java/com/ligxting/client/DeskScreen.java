package com.ligxting.client;

import com.ligxting.ControlDeskBlock;
import com.ligxting.DeskBlockEntity;
import com.ligxting.Script;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.EditBoxWidget;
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
        }).dimensions(x, height - 68, w - 2, 20).build());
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

        double seconds() {
            if (waitLine == null) return 0;
            String[] w = words(waitLine);
            try {
                return Double.parseDouble(w[1]);
            } catch (RuntimeException e) {
                return 0;
            }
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
        return !t.isEmpty() && !t.startsWith("#");
    }

    // ---- code <-> timeline ----

    private void read() {
        List<String> current = new ArrayList<>();
        for (String line : source.split("\n", -1)) {
            String[] w = words(line);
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
        if (loop && !cues.isEmpty()) out.add("loop");
        return String.join("\n", out);
    }

    private String target() {
        return light == 0 ? "all" : String.valueOf(light);
    }

    private static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value);
    }

    private List<String> commands(double moveSeconds) {
        String t = target();
        List<String> list = new ArrayList<>();
        if (aimSet) {
            list.add(t + " move " + number(moveSeconds));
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
                        case "move" -> fade = Double.parseDouble(w[2]);
                        case "colour", "color" -> colour = w[2];
                        case "on", "off" -> power = w[1];
                        default -> { }
                    }
                } catch (RuntimeException ignored) {
                    // A half typed line in the code editor: skip it.
                }
            }
        }
        if (selected < cues.size() && cues.get(selected).seconds() > 0) wait = cues.get(selected).seconds();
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
        if (write().length() > Script.MAX_LENGTH - 300) {
            status = "The show is full";
            return;
        }
        int at = cues.isEmpty() ? 0 : selected + 1;
        if (at > 0 && cues.get(at - 1).waitLine == null) cues.get(at - 1).waitLine = "wait 1";
        cues.add(at, new Cue(new ArrayList<>(commands(fade)), "wait " + number(wait)));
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
        cue.lines.addAll(commands(fade));
        cue.waitLine = "wait " + number(wait);
        commit("Updated step " + (selected + 1));
    }

    private void deleteStep() {
        if (cues.isEmpty()) return;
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
        selected = MathHelper.clamp(index, 0, cues.size() - 1);
        load();
        List<String> scene = new ArrayList<>();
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

        button("<", left, top, 14, () -> select(selected - 1));
        button(">", left + panel - 14, top, 14, () -> select(selected + 1));

        button("-", x, top + 26, 18, () -> changeLight(-1));
        button(light == 0 ? "All lights" : "Light " + light, x + 20, top + 26, w - 40, () -> changeLight(1));
        button("+", x + w - 18, top + 26, 18, () -> changeLight(1));

        button(colour == null ? "Colour: keep" : colour.replace('_', ' '), x, top + 46, half - 1, () -> {
            int i = Arrays.asList(COLOURS).indexOf(colour);
            colour = COLOURS[(i + 1) % COLOURS.length];
            previewDue = true;
            clearAndInit();
        });
        button("Power: " + (power == null ? "keep" : power), x + half, top + 46, half, () -> {
            power = power == null ? "on" : power.equals("on") ? "off" : null;
            previewDue = true;
            clearAndInit();
        });
        button("Wait " + number(wait) + "s", x, top + 66, half - 1, () -> {
            wait = cycle(WAITS, wait);
            clearAndInit();
        });
        button("Fade " + number(fade) + "s", x + half, top + 66, half, () -> {
            fade = cycle(FADES, fade);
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
            String error = DeskBlockEntity.check(source).error();
            previewDue = false;
            if (error == null) send(ControlDeskBlock.RUN, source);
            status = error == null ? "Playing" : error;
        });
        button("Stop", left + fifth, top + 114, fifth - 1, () -> {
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
            previewDue = true;
        });
        button("Code", left + 4 * fifth, top + 114, fifth,
                () -> client.setScreen(new DeskScreen(pos, source, lights)));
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
                context.drawCenteredTextWithShadow(textRenderer,
                        number(Math.round(time * 10) / 10.0) + "s", bx + 17, top + 12, 0xBBBBBB);
            }
            time += cues.get(i).seconds();
        }
        if (cues.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, "Empty timeline: press Add", width / 2, top + 7, 0xBBBBBB);
        }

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
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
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
        // At most ten previews a second while a stick is being dragged.
        if (++ticks % 2 == 0 && previewDue) {
            previewDue = false;
            send(ControlDeskBlock.PREVIEW, String.join("\n", commands(0.1)));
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
