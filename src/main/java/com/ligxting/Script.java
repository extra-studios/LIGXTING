package com.ligxting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Turns the text typed into the desk into steps. Plain Java, no Minecraft code. */
public final class Script {
    public static final int MAX_LENGTH = 12000;

    public enum Action { POWER, COLOR, RGB, EFFECT, PAN, TILT, MOVE, SIZE, LENGTH, WAIT, LOOP }

    public record Step(Action action, String target, int value) { }

    /** If error is not null the script is broken and steps is empty. */
    public record Result(List<Step> steps, String error) { }

    /** Same order as Minecraft's DyeColor. */
    private static final List<String> COLORS = List.of(
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    private static final List<String> EFFECTS = List.of("static", "sweep", "circle", "rainbow");

    private Script() { }

    public static Result parse(String source, Set<String> lights) {
        List<Step> steps = new ArrayList<>();
        String[] lines = source.split("\n", -1);
        boolean waits = false;
        boolean looped = false;
        double bpm = 0; // 0 until the script sets a tempo

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim().toLowerCase(Locale.ROOT);
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] w = line.split("\\s+");
            if (looped) return fail(i, "loop must be the last line");

            if (w[0].equals("loop") && w.length == 1) {
                if (!waits) return fail(i, "add a wait before loop");
                steps.add(new Step(Action.LOOP, "", 0));
                looped = true;
            } else if (w[0].equals("bpm") && w.length == 2) {
                bpm = w[1].matches("\\d{2,3}(\\.\\d{1,2})?") ? Double.parseDouble(w[1]) : 0;
                if (bpm < 20 || bpm > 300) return fail(i, "bpm is 20 to 300");
            } else if (w[0].equals("wait") && w.length == 2) {
                if (w[1].endsWith("b") && bpm == 0) return fail(i, "add a bpm line before using beats");
                double seconds = seconds(w[1], bpm);
                if (!(seconds >= 0.05 && seconds <= 3600)) return fail(i, "wait must be 0.05 to 3600 seconds");
                // Kept in milliseconds so that beats do not drift over a long song.
                steps.add(new Step(Action.WAIT, "", (int) Math.round(seconds * 1000)));
                waits = true;
            } else {
                String target = w[0];
                if (!target.equals("all") && !lights.contains(target)
                        && !target.matches("\\d{1,3}(-\\d{1,3})?")) {
                    return fail(i, "unknown light or command '" + target + "'");
                }
                if (w.length == 2 && (w[1].equals("on") || w[1].equals("off"))) {
                    steps.add(new Step(Action.POWER, target, w[1].equals("on") ? 1 : 0));
                } else if (w.length == 3 && (w[1].equals("color") || w[1].equals("colour"))) {
                    int color = COLORS.indexOf(w[2]);
                    if (w[2].matches("#[0-9a-f]{6}")) {
                        steps.add(new Step(Action.RGB, target, Integer.parseInt(w[2].substring(1), 16)));
                    } else if (color >= 0) {
                        steps.add(new Step(Action.COLOR, target, color));
                    } else {
                        return fail(i, "use a dye name or #rrggbb, not '" + w[2] + "'");
                    }
                } else if (w.length == 3 && (w[1].equals("pan") || w[1].equals("tilt"))) {
                    boolean pan = w[1].equals("pan");
                    Integer angle = angle(w[2], pan ? 360 : 135);
                    if (angle == null) return fail(i, pan ? "pan is -360 to 360" : "tilt is -135 to 135");
                    steps.add(new Step(pan ? Action.PAN : Action.TILT, target, angle));
                } else if (w.length == 4 && w[1].equals("aim")) {
                    Integer pan = angle(w[2], 360);
                    Integer tilt = angle(w[3], 135);
                    if (pan == null || tilt == null) return fail(i, "use aim PAN TILT, e.g. aim 90 45");
                    steps.add(new Step(Action.PAN, target, pan));
                    steps.add(new Step(Action.TILT, target, tilt));
                } else if (w.length == 3 && w[1].equals("size")) {
                    if (!w[2].matches("\\d(\\.\\d{1,2})?")) return fail(i, "size is 0.25 to 5");
                    double size = Double.parseDouble(w[2]);
                    if (size < 0.25 || size > 5) return fail(i, "size is 0.25 to 5");
                    steps.add(new Step(Action.SIZE, target, (int) Math.round(size * 100)));
                } else if (w.length == 3 && w[1].equals("length")) {
                    int blocks = w[2].matches("\\d{1,2}") ? Integer.parseInt(w[2]) : 0;
                    if (blocks < 1 || blocks > 64) return fail(i, "length is 1 to 64 blocks");
                    steps.add(new Step(Action.LENGTH, target, blocks));
                } else if (w.length == 3 && w[1].equals("move")) {
                    if (w[2].endsWith("b") && bpm == 0) return fail(i, "add a bpm line before using beats");
                    double seconds = seconds(w[2], bpm);
                    if (!(seconds >= 0 && seconds <= 60)) return fail(i, "move must be 0 to 60");
                    steps.add(new Step(Action.MOVE, target, (int) Math.round(seconds * 20)));
                } else if (w.length == 3 && w[1].equals("effect")) {
                    int effect = EFFECTS.indexOf(w[2]);
                    if (effect < 0) return fail(i, "effect is static, sweep, circle or rainbow");
                    steps.add(new Step(Action.EFFECT, target, effect));
                } else {
                    return fail(i, "use on, off, colour, effect, pan, tilt, aim, move, size or length");
                }
            }
        }
        return new Result(steps, null);
    }

    /** "1.5" is seconds, "2b" is beats. Returns NaN if it is not a number. */
    private static double seconds(String word, double bpm) {
        boolean beats = word.endsWith("b");
        try {
            double value = Double.parseDouble(beats ? word.substring(0, word.length() - 1) : word);
            return beats ? value * 60 / bpm : value;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** A whole number of degrees from -limit to limit, or null. */
    private static Integer angle(String word, int limit) {
        if (!word.matches("-?\\d{1,3}")) return null;
        int value = Integer.parseInt(word);
        return Math.abs(value) <= limit ? value : null;
    }

    private static Result fail(int index, String why) {
        return new Result(List.of(), "Line " + (index + 1) + ": " + why);
    }
}
