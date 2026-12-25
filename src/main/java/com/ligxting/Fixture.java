package com.ligxting;

import net.minecraft.util.DyeColor;

/** Every light in the mod. Box values are the model bounds when pointing up. */
public enum Fixture {
    // Concert
    MOVING_HEAD("moving_head", Beam.SPOT, DyeColor.LIGHT_BLUE, 12, 1, 3, 0, 3, 13, 16, 13),
    WASH_HEAD("wash_head", Beam.WASH, DyeColor.MAGENTA, 13, 1, 2, 0, 2, 14, 15, 14),
    BEAM_BAR("beam_bar", Beam.BAR, DyeColor.PURPLE, 12, 1, 0, 0, 5, 16, 6, 11),
    LASER_PROJECTOR("laser_projector", Beam.LASER, DyeColor.LIME, 7, 1, 2, 0, 3, 14, 8, 13),
    PAR_CAN("par_can", Beam.WASH, DyeColor.RED, 13, 0, 4, 0, 4, 12, 12, 12),
    STROBE("strobe", Beam.STROBE, DyeColor.WHITE, 15, 0, 1, 0, 4, 15, 6, 12),
    BLINDER("blinder", Beam.NONE, DyeColor.ORANGE, 15, 0, 0, 0, 4, 16, 7, 12),
    LED_BAR("led_bar", Beam.NONE, DyeColor.CYAN, 12, 0, 0, 0, 6, 16, 3, 10),
    // Theatre
    FRESNEL("fresnel", Beam.WASH, DyeColor.YELLOW, 14, 0, 3, 0, 3, 13, 13, 13),
    PROFILE_SPOT("profile_spot", Beam.SPOT, DyeColor.WHITE, 13, 0, 5, 0, 5, 11, 16, 11),
    FOLLOWSPOT("followspot", Beam.SPOT, DyeColor.WHITE, 13, 0, 4, 0, 4, 12, 16, 12),
    FOOTLIGHT("footlight", Beam.NONE, DyeColor.YELLOW, 11, 0, 1, 0, 5, 15, 5, 11),
    CYC_LIGHT("cyc_light", Beam.WASH, DyeColor.BLUE, 13, 0, 1, 0, 3, 15, 7, 13),
    // Backstage
    WORK_LIGHT("work_light", Beam.NONE, DyeColor.WHITE, 15, 0, 2, 0, 4, 14, 8, 12),
    CAGE_LIGHT("cage_light", Beam.NONE, DyeColor.ORANGE, 14, 0, 4, 0, 4, 12, 9, 12),
    VANITY_LIGHT("vanity_light", Beam.NONE, DyeColor.WHITE, 13, 0, 0, 0, 6, 16, 4, 10),
    EXIT_SIGN("exit_sign", Beam.NONE, DyeColor.LIME, 7, 0, 0, 0, 4, 16, 2, 12),
    // Studio
    SOFTBOX("softbox", Beam.NONE, DyeColor.WHITE, 15, 0, 0, 0, 0, 16, 7, 16),
    LED_PANEL("led_panel", Beam.NONE, DyeColor.WHITE, 14, 0, 1, 0, 2, 15, 3, 14),
    RING_LIGHT("ring_light", Beam.NONE, DyeColor.WHITE, 14, 0, 1, 0, 1, 15, 3, 15),
    ON_AIR_SIGN("on_air_sign", Beam.NONE, DyeColor.RED, 8, 0, 0, 0, 4, 16, 3, 12);

    public enum Beam { NONE, SPOT, WASH, BAR, LASER, STROBE }

    public final String id;
    public final Beam beam;
    public final DyeColor color;
    public final int luminance;
    public final int defaultMode;
    public final int[] box;

    Fixture(String id, Beam beam, DyeColor color, int luminance, int defaultMode, int... box) {
        this.id = id;
        this.beam = beam;
        this.color = color;
        this.luminance = luminance;
        this.defaultMode = defaultMode;
        this.box = box;
    }
}
