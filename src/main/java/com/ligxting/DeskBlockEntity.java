package com.ligxting;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;

/** Saves the desk's program and plays it. */
public class DeskBlockEntity extends BlockEntity {
    private static final String EXAMPLE = """
            # My first show
            all on
            all colour red
            wait 1
            all colour blue
            moving_head effect sweep
            wait 1
            loop
            """;

    private String source = EXAMPLE;
    private boolean running;
    private List<Script.Step> steps = List.of();
    private List<BlockPos> lights;
    private int next;
    private int delay;

    public DeskBlockEntity(BlockPos pos, BlockState state) {
        super(Ligxting.DESK_ENTITY, pos, state);
    }

    public static Script.Result check(String source) {
        Set<String> names = Stream.of(Fixture.values()).map(f -> f.id).collect(Collectors.toSet());
        return Script.parse(source, names);
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        if (this.source.equals(source)) return; // saving unchanged text keeps the show going
        this.source = source;
        stop();
    }

    /** Starts from the top. Returns an error message, or null if it started. */
    public String run() {
        Script.Result result = check(source);
        if (result.error() != null) {
            stop();
            return result.error();
        }
        steps = result.steps();
        next = 0;
        delay = 0;
        lights = null;
        running = true;
        markDirty();
        return null;
    }

    public void stop() {
        running = false;
        markDirty();
    }

    /** All lights within 16 blocks (8 up and down). */
    public List<BlockPos> findLights() {
        return BlockPos.stream(pos.add(-16, -8, -16), pos.add(16, 8, 16))
                .filter(p -> world.getBlockState(p).getBlock() instanceof LightBlock)
                .map(BlockPos::toImmutable)
                .toList();
    }

    public void tick() {
        if (!running) return;
        // After a world reload the program starts again from the top.
        if (steps.isEmpty() && run() != null) return;
        if (delay > 0 && --delay > 0) return;
        if (lights == null) lights = findLights();

        while (next < steps.size()) {
            Script.Step step = steps.get(next++);
            switch (step.action()) {
                case WAIT -> {
                    delay = step.value();
                    return;
                }
                case LOOP -> {
                    next = 0;
                    lights = null; // picks up newly placed lights
                    return;
                }
                default -> apply(step);
            }
        }
        stop();
    }

    private void apply(Script.Step step) {
        for (BlockPos p : lights) {
            BlockState state = world.getBlockState(p);
            if (!(state.getBlock() instanceof LightBlock block)) continue;
            if (!step.target().equals("all") && !step.target().equals(block.fixture.id)) continue;
            BlockState changed = switch (step.action()) {
                case POWER -> state.with(LightBlock.LIT, step.value() == 1);
                case COLOR -> state.with(LightBlock.COLOR, DyeColor.values()[step.value()]);
                case EFFECT -> state.with(LightBlock.MODE, step.value());
                default -> state;
            };
            if (changed != state) world.setBlockState(p, changed, Block.NOTIFY_LISTENERS);
        }
    }

    @Override
    public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        if (nbt.contains("source")) source = nbt.getString("source");
        running = nbt.getBoolean("running");
        steps = List.of();
    }

    @Override
    protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        nbt.putString("source", source);
        nbt.putBoolean("running", running);
    }
}
