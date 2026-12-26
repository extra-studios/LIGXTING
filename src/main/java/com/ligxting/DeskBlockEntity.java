package com.ligxting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;

/** Saves the desk's program and plays it. */
public class DeskBlockEntity extends BlockEntity {
    private static final String EXAMPLE = """
            # My first show
            # Lights are numbered in the order you link them
            all on
            all colour red
            wait 1
            all colour blue
            1 aim 90 45
            wait 1
            loop
            """;

    private String source = EXAMPLE;
    private boolean running;
    private List<Script.Step> steps = List.of();
    private final List<BlockPos> links = new ArrayList<>();
    private int next;
    /** When the next step is due, in ticks since the start. Fractions are kept so beats stay in time. */
    private double due;
    private final Map<BlockPos, Integer> ranges = new HashMap<>();
    private final List<BlockPos> speakers = new ArrayList<>();
    private String songId = "";
    private String songName = "";
    private int songTicks;
    private int elapsed;
    private int age;
    private boolean powered;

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
        due = 0;
        elapsed = 0;
        running = true;
        markDirty();
        broadcast();
        return null;
    }

    /** Applies commands straight away, ignoring waits, so the joysticks can be seen working. */
    public void preview(String commands) {
        Script.Result result = check(commands);
        if (result.error() != null) return;
        stop();
        for (Script.Step step : result.steps()) {
            if (step.action() != Script.Action.WAIT && step.action() != Script.Action.LOOP) apply(step);
        }
    }

    public void stop() {
        boolean wasRunning = running;
        running = false;
        markDirty();
        if (wasRunning) broadcast();
    }

    /** Used by the remote and by redstone. Returns a message for the player. */
    public String toggleShow() {
        if (running) {
            stop();
            return "Show stopped";
        }
        String error = run();
        return error != null ? error : "Show started";
    }

    /** A new redstone pulse starts the show, or stops it if it is playing. */
    public void redstone(boolean now) {
        if (now == powered) return;
        powered = now;
        markDirty();
        if (now) toggleShow();
    }

    public String getSongId() {
        return songId;
    }

    public void setSong(String id, String name, int ticks) {
        stop();
        songId = id;
        songName = name;
        songTicks = ticks;
        markDirty();
        broadcast();
    }

    public int toggleSpeaker(BlockPos speaker) {
        markDirty();
        if (speakers.remove(speaker)) {
            ranges.remove(speaker);
            return 0;
        }
        if (speakers.size() >= 8) return -1;
        speakers.add(speaker.toImmutable());
        return speakers.size();
    }

    /** How far away a linked speaker can be heard, in blocks. */
    public void setRange(BlockPos speaker, int range) {
        if (!speakers.contains(speaker)) return;
        ranges.put(speaker.toImmutable(), Math.max(4, Math.min(96, range)));
        markDirty();
        broadcast();
    }

    /** Tells nearby players what should be playing, where, and how far in it is. */
    private void broadcast() {
        if (!(world instanceof ServerWorld server) || (songId.isEmpty() && speakers.isEmpty())) return;
        speakers.removeIf(p -> isLoaded(p) && !(world.getBlockState(p).getBlock() instanceof SpeakerBlock));
        for (ServerPlayerEntity player : PlayerLookup.around(server, pos.toCenterPos(), 240)) {
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeBlockPos(pos);
            buf.writeString(songId);
            buf.writeString(songName);
            buf.writeVarInt(running ? elapsed + 1 : 0); // 0 means not playing
            buf.writeVarInt(speakers.size());
            for (BlockPos speaker : speakers) {
                buf.writeBlockPos(speaker);
                buf.writeVarInt(ranges.getOrDefault(speaker, 48));
            }
            ServerPlayNetworking.send(player, MusicNet.SYNC, buf);
        }
    }

    /** Links the light, or unlinks it if already linked. Returns its number, 0 if unlinked, -1 if full. */
    public int toggleLink(BlockPos light) {
        markDirty();
        if (links.remove(light)) return 0;
        if (links.size() >= 256) return -1;
        links.add(light.toImmutable());
        return links.size();
    }

    /** Forgets lights that have been broken. Returns how many links are left. */
    public int prune() {
        links.removeIf(p -> isLoaded(p) && !(world.getBlockState(p).getBlock() instanceof LightBlock));
        markDirty();
        return links.size();
    }

    private boolean isLoaded(BlockPos p) {
        return world.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    /** Linked lights that exist and are loaded right now. */
    public List<BlockPos> findLights() {
        return links.stream()
                .filter(p -> isLoaded(p) && world.getBlockState(p).getBlock() instanceof LightBlock)
                .toList();
    }

    public void tick() {
        if (++age % 10 == 0) broadcast();
        if (!running) return;
        // After a world reload the program starts again from the top.
        if (steps.isEmpty() && run() != null) return;
        // With music the show lasts as long as the song does.
        if (!songId.isEmpty() && elapsed >= songTicks) {
            stop();
            return;
        }
        elapsed++;
        if (elapsed - 1 < due - 0.5) return;

        while (next < steps.size()) {
            Script.Step step = steps.get(next++);
            switch (step.action()) {
                case WAIT -> {
                    due += step.value() / 50.0;
                    return;
                }
                case LOOP -> {
                    next = 0; // carry straight on, so a loop adds no extra tick
                }
                default -> apply(step);
            }
        }
        if (songId.isEmpty()) stop();
    }

    private void apply(Script.Step step) {
        for (int i = 0; i < links.size(); i++) {
            BlockPos p = links.get(i);
            if (!isLoaded(p)) continue;
            BlockState state = world.getBlockState(p);
            if (!(state.getBlock() instanceof LightBlock block)) continue;
            if (!matches(step.target(), i + 1, block.fixture.id)) continue;
            if (!(world.getBlockEntity(p) instanceof LightBlockEntity light)) continue;

            BlockState changed = state;
            switch (step.action()) {
                case POWER -> changed = state.with(LightBlock.LIT, step.value() == 1);
                case COLOR -> {
                    changed = stopRainbow(state.with(LightBlock.COLOR, DyeColor.values()[step.value()]));
                    light.customColor = -1;
                }
                case RGB -> {
                    changed = stopRainbow(state);
                    light.customColor = step.value();
                }
                case EFFECT -> changed = state.with(LightBlock.MODE, step.value());
                // Aiming switches the effect off so the light points exactly where asked.
                case PAN -> {
                    light.pan = step.value();
                    changed = state.with(LightBlock.MODE, 0);
                }
                case TILT -> {
                    light.tilt = step.value();
                    changed = state.with(LightBlock.MODE, 0);
                }
                case MOVE -> light.moveTicks = step.value();
                case SIZE -> light.size = step.value() / 100f;
                case LENGTH -> light.length = step.value();
                default -> { }
            }
            if (changed != state) world.setBlockState(p, changed, Block.NOTIFY_LISTENERS);
            light.sync();
        }
    }

    private static BlockState stopRainbow(BlockState state) {
        return state.get(LightBlock.MODE) == 3 ? state.with(LightBlock.MODE, 0) : state;
    }

    /** A target is "all", a light type, a number such as "3" or a range such as "1-4". */
    private static boolean matches(String target, int number, String type) {
        if (target.equals("all") || target.equals(type)) return true;
        if (!Character.isDigit(target.charAt(0))) return false;
        String[] range = target.split("-");
        return number >= Integer.parseInt(range[0]) && number <= Integer.parseInt(range[range.length - 1]);
    }

    @Override
    public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        if (nbt.contains("source")) source = nbt.getString("source");
        running = nbt.getBoolean("running");
        steps = List.of();
        songId = nbt.getString("song");
        songName = nbt.getString("songName");
        songTicks = nbt.getInt("songTicks");
        powered = nbt.getBoolean("powered");
        speakers.clear();
        for (long speaker : nbt.getLongArray("speakers")) speakers.add(BlockPos.fromLong(speaker));
        ranges.clear();
        int[] saved = nbt.getIntArray("ranges");
        for (int i = 0; i < speakers.size() && i < saved.length; i++) ranges.put(speakers.get(i), saved[i]);
        links.clear();
        for (long link : nbt.getLongArray("links")) links.add(BlockPos.fromLong(link));
    }

    @Override
    protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        nbt.putString("source", source);
        nbt.putString("song", songId);
        nbt.putString("songName", songName);
        nbt.putInt("songTicks", songTicks);
        nbt.putBoolean("powered", powered);
        nbt.putIntArray("ranges", speakers.stream().mapToInt(p -> ranges.getOrDefault(p, 48)).toArray());
        nbt.putLongArray("speakers", speakers.stream().mapToLong(BlockPos::asLong).toArray());
        nbt.putBoolean("running", running);
        nbt.putLongArray("links", links.stream().mapToLong(BlockPos::asLong).toArray());
    }
}
