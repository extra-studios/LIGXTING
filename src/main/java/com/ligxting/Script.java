package com.ligxting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Turns the text typed into the desk into steps. Plain Java, no Minecraft code. */
public final class Script {
    public static final int MAX_LENGTH = 4000;

    public enum Action { POWER, COLOR, EFFECT, WAIT, LOOP }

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

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim().toLowerCase(Locale.ROOT);
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] w = line.split("\\s+");
            if (looped) return fail(i, "loop must be the last line");

            if (w[0].equals("loop") && w.length == 1) {
                if (!waits) return fail(i, "add a wait before loop");
                steps.add(new Step(Action.LOOP, "", 0));
                looped = true;
            } else if (w[0].equals("wait") && w.length == 2) {
                double seconds;
                try {
                    seconds = Double.parseDouble(w[1]);
                } catch (NumberFormatException e) {
                    return fail(i, "wait needs a number");
                }
                if (!(seconds >= 0.1 && seconds <= 3600)) return fail(i, "wait must be 0.1 to 3600");
                steps.add(new Step(Action.WAIT, "", (int) Math.round(seconds * 20)));
                waits = true;
            } else {
                String target = w[0];
                if (!target.equals("all") && !lights.contains(target)) {
                    return fail(i, "unknown light or command '" + target + "'");
                }
                if (w.length == 2 && (w[1].equals("on") || w[1].equals("off"))) {
                    steps.add(new Step(Action.POWER, target, w[1].equals("on") ? 1 : 0));
                } else if (w.length == 3 && (w[1].equals("color") || w[1].equals("colour"))) {
                    int color = COLORS.indexOf(w[2]);
                    if (color < 0) return fail(i, "unknown colour '" + w[2] + "'");
                    steps.add(new Step(Action.COLOR, target, color));
                } else if (w.length == 3 && w[1].equals("effect")) {
                    int effect = EFFECTS.indexOf(w[2]);
                    if (effect < 0) return fail(i, "effect is static, sweep, circle or rainbow");
                    steps.add(new Step(Action.EFFECT, target, effect));
                } else {
                    return fail(i, "use on, off, colour NAME or effect NAME");
                }
            }
        }
        return new Result(steps, null);
    }

    private static Result fail(int index, String why) {
        return new Result(List.of(), "Line " + (index + 1) + ": " + why);
    }
}
