package com.ligxting.client;

import com.ligxting.Ligxting;
import com.ligxting.MusicNet;
import com.ligxting.SpeakerBlock;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;

/** Client side of the music: uploading, downloading, decoding and playing it from the speakers. */
public final class MusicClient {
    private static final int DEFAULT_RANGE = 48;

    public record Speaker(BlockPos pos, int range) { }

    private record Pcm(short[] samples, int rate) {
        double seconds() {
            return samples.length / (double) rate;
        }
    }

    private record Song(int buffer, double seconds) { }

    private static final class Desk {
        String id;
        String name;
        int elapsed;
        long seen;
        boolean fresh;
        List<Speaker> speakers = List.of();
    }

    private static final class Playing {
        String id;
        boolean headphones;
        int[] sources;
    }

    private static final Map<BlockPos, Desk> DESKS = new HashMap<>();
    private static final Map<BlockPos, Playing> PLAYING = new HashMap<>();
    private static final Map<String, Song> SONGS = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static long now;

    private static String requested;
    private static long requestedAt;
    private static byte[] incoming;
    private static int received;

    private static byte[] outgoing;
    private static int sent;
    private static BlockPos outgoingPos;
    private static String outgoingName;
    private static int outgoingTicks;
    private static String notice = "";

    private MusicClient() { }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(MusicNet.SYNC, (client, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            String id = buf.readString();
            String name = buf.readString();
            int elapsed = buf.readVarInt() - 1;
            int count = buf.readVarInt();
            List<Speaker> speakers = new ArrayList<>();
            for (int i = 0; i < count; i++) speakers.add(new Speaker(buf.readBlockPos(), buf.readVarInt()));
            client.execute(() -> {
                Desk desk = DESKS.computeIfAbsent(pos, p -> new Desk());
                desk.id = id;
                desk.name = name;
                desk.elapsed = elapsed;
                desk.speakers = speakers;
                desk.seen = now;
                desk.fresh = true;
                request(pos, id);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(MusicNet.CHUNK, (client, handler, buf, sender) -> {
            String id = buf.readString();
            int total = buf.readVarInt();
            int offset = buf.readVarInt();
            byte[] part = buf.readByteArray(MusicNet.CHUNK_SIZE);
            client.execute(() -> receive(client, id, total, offset, part));
        });
        ClientTickEvents.END_CLIENT_TICK.register(MusicClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(MusicClient::reset));
    }

    /** One line for the desk screens. */
    public static String describe(BlockPos pos) {
        if (outgoing != null) return "Uploading " + (100 * sent / outgoing.length) + "% (stay by the desk)";
        if (!notice.isEmpty()) return notice;
        Desk desk = DESKS.get(pos);
        if (desk == null || desk.id.isEmpty()) return "Drop an MP3, OGG or WAV here";
        if (FAILED.contains(desk.id)) return "Could not play " + desk.name;
        return (SONGS.containsKey(desk.id) ? "Music: " : "Loading: ") + desk.name;
    }

    /** The speakers linked to a desk, as last reported by the server. */
    public static List<Speaker> speakers(BlockPos pos) {
        Desk desk = DESKS.get(pos);
        return desk == null ? List.of() : desk.speakers;
    }

    public static void setRange(BlockPos pos, int index, int range) {
        Desk desk = DESKS.get(pos);
        if (desk == null || index >= desk.speakers.size()) return;
        List<Speaker> changed = new ArrayList<>(desk.speakers);
        changed.set(index, new Speaker(changed.get(index).pos(), range));
        desk.speakers = changed;
    }

    public static void forget(BlockPos pos) {
        DESKS.remove(pos);
        notice = "";
    }

    // ---- uploading ----

    public static void upload(BlockPos pos, Path path) {
        if (outgoing != null) return;
        notice = "Reading file...";
        MinecraftClient client = MinecraftClient.getInstance();
        CompletableFuture.runAsync(() -> {
            try {
                if (Files.size(path) > MusicNet.MAX_BYTES) throw new IOException("File is over 10 MB");
                byte[] data = Files.readAllBytes(path);
                Pcm pcm = decode(data);
                String name = path.getFileName().toString();
                client.execute(() -> {
                    store(MusicNet.hash(data), pcm);
                    outgoing = data;
                    sent = 0;
                    outgoingPos = pos;
                    outgoingName = name.length() > 60 ? name.substring(0, 60) : name;
                    outgoingTicks = (int) Math.ceil(pcm.seconds() * 20);
                    notice = "";
                });
            } catch (Exception e) {
                client.execute(() -> notice = e instanceof IOException ? e.getMessage() : "That is not a usable MP3, OGG or WAV");
            }
        });
    }

    private static void sendChunk() {
        int length = Math.min(MusicNet.CHUNK_SIZE, outgoing.length - sent);
        byte[] part = new byte[length];
        System.arraycopy(outgoing, sent, part, 0, length);
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(outgoingPos);
        buf.writeString(outgoingName, 64);
        buf.writeVarInt(outgoing.length);
        buf.writeVarInt(outgoingTicks);
        buf.writeVarInt(sent);
        buf.writeByteArray(part);
        ClientPlayNetworking.send(MusicNet.UPLOAD, buf);
        sent += length;
        if (sent >= outgoing.length) outgoing = null;
    }

    // ---- downloading ----

    private static void request(BlockPos pos, String id) {
        if (id.isEmpty() || SONGS.containsKey(id) || FAILED.contains(id) || outgoing != null) return;
        if (requested != null && now - requestedAt < 200) return;
        requested = id;
        requestedAt = now;
        incoming = null;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(pos);
        ClientPlayNetworking.send(MusicNet.REQUEST, buf);
    }

    private static void receive(MinecraftClient client, String id, int total, int offset, byte[] part) {
        if (total <= 0 || total > MusicNet.MAX_BYTES) return;
        if (offset == 0) {
            incoming = new byte[total];
            received = 0;
            requested = id;
        }
        if (incoming == null || !id.equals(requested) || offset != received || offset + part.length > incoming.length) return;
        System.arraycopy(part, 0, incoming, offset, part.length);
        received += part.length;
        requestedAt = now;
        if (received < incoming.length) return;

        byte[] data = incoming;
        incoming = null;
        CompletableFuture.runAsync(() -> {
            try {
                if (!MusicNet.hash(data).equals(id)) throw new IOException("Damaged download");
                Pcm pcm = decode(data);
                client.execute(() -> {
                    store(id, pcm);
                    requested = null;
                });
            } catch (Exception e) {
                client.execute(() -> {
                    FAILED.add(id);
                    requested = null;
                });
            }
        });
    }

    // ---- decoding (everything becomes mono so that it can come from a point in the world) ----

    private static Pcm decode(byte[] data) throws Exception {
        if (data.length < 4) throw new IOException("Empty file");
        String magic = new String(data, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
        Pcm pcm = magic.equals("OggS") ? ogg(data) : magic.equals("RIFF") ? wav(data) : mp3(data);
        if (pcm.samples().length == 0 || pcm.seconds() > 900) throw new IOException("Songs must be under 15 minutes");
        return pcm;
    }

    private static Pcm ogg(byte[] data) throws IOException {
        ByteBuffer memory = MemoryUtil.memAlloc(data.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            memory.put(data).flip();
            IntBuffer channels = stack.mallocInt(1);
            IntBuffer rate = stack.mallocInt(1);
            ShortBuffer decoded = STBVorbis.stb_vorbis_decode_memory(memory, channels, rate);
            if (decoded == null) throw new IOException("Only OGG Vorbis is supported");
            short[] all = new short[decoded.remaining()];
            decoded.get(all).rewind();
            LibCStdlib.free(decoded);
            return new Pcm(mono(all, all.length, channels.get(0)), rate.get(0));
        } finally {
            MemoryUtil.memFree(memory);
        }
    }

    private static Pcm wav(byte[] data) throws Exception {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            AudioFormat source = in.getFormat();
            AudioFormat target = new AudioFormat(source.getSampleRate(), 16, source.getChannels(), true, false);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(target, in)) {
                byte[] bytes = converted.readAllBytes();
                short[] all = new short[bytes.length / 2];
                for (int i = 0; i < all.length; i++) {
                    all[i] = (short) ((bytes[2 * i] & 255) | (bytes[2 * i + 1] << 8));
                }
                return new Pcm(mono(all, all.length, source.getChannels()), (int) source.getSampleRate());
            }
        }
    }

    private static Pcm mp3(byte[] data) throws Exception {
        Bitstream stream = new Bitstream(new ByteArrayInputStream(data));
        Decoder decoder = new Decoder();
        short[] result = new short[1 << 20];
        int size = 0;
        int rate = 44100;
        Header header;
        while ((header = stream.readFrame()) != null && size < 44_000_000) {
            SampleBuffer frame = (SampleBuffer) decoder.decodeFrame(header, stream);
            rate = frame.getSampleFrequency();
            short[] part = mono(frame.getBuffer(), frame.getBufferLength(), frame.getChannelCount());
            if (size + part.length > result.length) {
                result = java.util.Arrays.copyOf(result, Math.max(result.length * 2, size + part.length));
            }
            System.arraycopy(part, 0, result, size, part.length);
            size += part.length;
            stream.closeFrame();
        }
        return new Pcm(java.util.Arrays.copyOf(result, size), rate);
    }

    private static short[] mono(short[] all, int length, int channels) {
        short[] out = new short[length / channels];
        for (int i = 0; i < out.length; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) sum += all[i * channels + c];
            out[i] = (short) (sum / channels);
        }
        return out;
    }

    private static void store(String id, Pcm pcm) {
        if (SONGS.containsKey(id)) return;
        ShortBuffer memory = MemoryUtil.memAllocShort(pcm.samples().length);
        memory.put(pcm.samples()).flip();
        int buffer = AL10.alGenBuffers();
        AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, memory, pcm.rate());
        MemoryUtil.memFree(memory);
        SONGS.put(id, new Song(buffer, pcm.seconds()));
        FAILED.remove(id);
    }

    // ---- playing ----

    private static void tick(MinecraftClient client) {
        if (client.world == null) return;
        if (client.isPaused()) {
            PLAYING.values().forEach(p -> {
                for (int source : p.sources) AL10.alSourcePause(source);
            });
            return;
        }
        now++;
        for (int i = 0; i < 2 && outgoing != null; i++) sendChunk();

        DESKS.entrySet().removeIf(entry -> {
            if (now - entry.getValue().seen <= 30) return false;
            stop(entry.getKey());
            return true;
        });
        boolean wearing = client.player != null
                && client.player.getEquippedStack(EquipmentSlot.HEAD).isOf(Ligxting.HEADPHONES);
        if (!wearing) {
            DESKS.forEach((pos, desk) -> play(client, pos, desk, false));
            return;
        }
        // With headphones on you hear only the nearest show that is playing, at full volume.
        BlockPos nearest = null;
        for (Map.Entry<BlockPos, Desk> entry : DESKS.entrySet()) {
            Desk desk = entry.getValue();
            if (desk.elapsed >= 0 && SONGS.containsKey(desk.id) && (nearest == null
                    || client.player.squaredDistanceTo(entry.getKey().toCenterPos())
                    < client.player.squaredDistanceTo(nearest.toCenterPos()))) {
                nearest = entry.getKey();
            }
        }
        for (Map.Entry<BlockPos, Desk> entry : DESKS.entrySet()) {
            if (entry.getKey().equals(nearest)) play(client, nearest, entry.getValue(), true);
            else stop(entry.getKey());
        }
    }

    private static void play(MinecraftClient client, BlockPos pos, Desk desk, boolean headphones) {
        Song song = SONGS.get(desk.id);
        double expected = (desk.elapsed + (now - desk.seen)) / 20.0;
        if (desk.elapsed < 0 || song == null || expected >= song.seconds()) {
            stop(pos);
            return;
        }
        Playing playing = PLAYING.get(pos);
        // With no speakers linked the music comes out of the desk itself.
        List<Speaker> outputs = headphones || desk.speakers.isEmpty()
                ? List.of(new Speaker(pos, DEFAULT_RANGE)) : desk.speakers;
        boolean restart = playing == null || !playing.id.equals(desk.id) || playing.sources.length != outputs.size() || playing.headphones != headphones;
        if (restart) {
            stop(pos);
            playing = new Playing();
            playing.id = desk.id;
            playing.headphones = headphones;
            playing.sources = new int[outputs.size()];
            for (int i = 0; i < playing.sources.length; i++) {
                int source = AL10.alGenSources();
                AL10.alSourcei(source, AL10.AL_BUFFER, song.buffer());
                // Volume by distance is worked out below, so switch OpenAL's own fading off.
                AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0f);
                // Headphone sound stays with your head instead of sitting at a point in the world.
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, headphones ? AL10.AL_TRUE : AL10.AL_FALSE);
                playing.sources[i] = source;
            }
            PLAYING.put(pos, playing);
        }

        Vec3d ear = client.gameRenderer.getCamera().getPos();
        float volume = client.options.getSoundVolume(SoundCategory.MASTER)
                * client.options.getSoundVolume(SoundCategory.RECORDS);
        if (headphones) {
            AL10.alSource3f(playing.sources[0], AL10.AL_POSITION, 0f, 0f, 0f);
            AL10.alSourcef(playing.sources[0], AL10.AL_GAIN, volume);
        } else {
            float[] gains = new float[playing.sources.length];
            float total = 0;
            for (int i = 0; i < gains.length; i++) {
                Speaker speaker = outputs.get(i);
                Vec3d at = speaker.pos().toCenterPos();
                BlockState block = client.world.getBlockState(speaker.pos());
                float dial = block.getBlock() instanceof SpeakerBlock ? block.get(SpeakerBlock.VOLUME) / 10f : 1f;
                float near = (float) MathHelper.clamp(1 - ear.distanceTo(at) / speaker.range(), 0, 1);
                gains[i] = near * dial;
                total += near;
                AL10.alSource3f(playing.sources[i], AL10.AL_POSITION, (float) at.x, (float) at.y, (float) at.z);
            }
            for (int i = 0; i < gains.length; i++) {
                AL10.alSourcef(playing.sources[i], AL10.AL_GAIN, volume * gains[i] / Math.max(1f, total));
            }
        }

        int first = playing.sources[0];
        int state = AL10.alGetSourcei(first, AL10.AL_SOURCE_STATE);
        boolean drifted = desk.fresh
                && Math.abs(AL10.alGetSourcef(first, AL11.AL_SEC_OFFSET) - expected) > 0.3;
        desk.fresh = false;
        if (restart || drifted || state == AL10.AL_STOPPED) {
            for (int source : playing.sources) {
                AL10.alSourceStop(source);
                AL10.alSourcef(source, AL11.AL_SEC_OFFSET, (float) expected);
            }
            AL10.alSourcePlayv(playing.sources); // all speakers start on the same sample
        } else if (state == AL10.AL_PAUSED) {
            AL10.alSourcePlayv(playing.sources);
        }
    }

    private static void stop(BlockPos pos) {
        Playing playing = PLAYING.remove(pos);
        if (playing == null) return;
        for (int source : playing.sources) {
            AL10.alSourceStop(source);
            AL10.alDeleteSources(source);
        }
    }

    private static void reset() {
        new ArrayList<>(PLAYING.keySet()).forEach(MusicClient::stop);
        SONGS.values().forEach(song -> AL10.alDeleteBuffers(song.buffer()));
        SONGS.clear();
        FAILED.clear();
        DESKS.clear();
        requested = null;
        incoming = null;
        outgoing = null;
        notice = "";
    }
}
