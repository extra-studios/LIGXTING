package com.ligxting;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

/** Server side of the music: receives songs, stores them in the world folder and sends them out. */
public final class MusicNet {
    public static final Identifier UPLOAD = new Identifier(Ligxting.ID, "song_upload");
    public static final Identifier REQUEST = new Identifier(Ligxting.ID, "song_request");
    public static final Identifier CHUNK = new Identifier(Ligxting.ID, "song_chunk");
    public static final Identifier SYNC = new Identifier(Ligxting.ID, "music_sync");
    public static final int CHUNK_SIZE = 30000;
    public static final int MAX_BYTES = 10 * 1024 * 1024;

    private static final class Upload {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        BlockPos pos;
        String name;
        int total;
        int ticks;
    }

    private static final class Download {
        String id;
        byte[] data;
        int offset;
    }

    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<UUID, Download> DOWNLOADS = new HashMap<>();

    private MusicNet() { }

    public static String hash(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path file(MinecraftServer server, String id) {
        return server.getSavePath(WorldSavePath.ROOT).resolve("ligxting_music").resolve(id);
    }

    private static DeskBlockEntity deskNear(ServerPlayerEntity player, BlockPos pos) {
        if (player.isSpectator() || player.squaredDistanceTo(pos.toCenterPos()) > 64) return null;
        return player.getWorld().getBlockEntity(pos) instanceof DeskBlockEntity desk ? desk : null;
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(UPLOAD, (server, player, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            String name = buf.readString(64);
            int total = buf.readVarInt();
            int ticks = buf.readVarInt();
            int offset = buf.readVarInt();
            byte[] part = buf.readByteArray(CHUNK_SIZE);
            server.execute(() -> receive(server, player, pos, name, total, ticks, offset, part));
        });

        ServerPlayNetworking.registerGlobalReceiver(REQUEST, (server, player, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            server.execute(() -> {
                // Only ever send the song of a desk near the player, never a path chosen by the client.
                if (DOWNLOADS.containsKey(player.getUuid()) || player.squaredDistanceTo(pos.toCenterPos()) > 40000
                        || !(player.getWorld().getBlockEntity(pos) instanceof DeskBlockEntity desk)
                        || desk.getSongId().isEmpty()) {
                    return;
                }
                try {
                    Download download = new Download();
                    download.id = desk.getSongId();
                    download.data = Files.readAllBytes(file(server, download.id));
                    DOWNLOADS.put(player.getUuid(), download);
                } catch (IOException e) {
                    player.sendMessage(Text.literal("The song file is missing. Drop it in again."), false);
                }
            });
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> DOWNLOADS.entrySet().removeIf(entry -> {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null) return true;
            Download download = entry.getValue();
            for (int i = 0; i < 4 && download.offset < download.data.length; i++) {
                int length = Math.min(CHUNK_SIZE, download.data.length - download.offset);
                byte[] part = new byte[length];
                System.arraycopy(download.data, download.offset, part, 0, length);
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeString(download.id);
                buf.writeVarInt(download.data.length);
                buf.writeVarInt(download.offset);
                buf.writeByteArray(part);
                ServerPlayNetworking.send(player, CHUNK, buf);
                download.offset += length;
            }
            return download.offset >= download.data.length;
        }));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UPLOADS.remove(handler.player.getUuid());
            DOWNLOADS.remove(handler.player.getUuid());
        });
    }

    private static void receive(MinecraftServer server, ServerPlayerEntity player, BlockPos pos, String name,
                                int total, int ticks, int offset, byte[] part) {
        UUID id = player.getUuid();
        if (offset == 0) {
            if (total <= 0 || total > MAX_BYTES || deskNear(player, pos) == null) return;
            Upload upload = new Upload();
            upload.pos = pos;
            upload.name = name;
            upload.total = total;
            upload.ticks = ticks;
            UPLOADS.put(id, upload);
        }
        Upload upload = UPLOADS.get(id);
        if (upload == null) return;
        if (offset != upload.data.size() || offset + part.length > upload.total) {
            UPLOADS.remove(id);
            return;
        }
        upload.data.writeBytes(part);
        if (upload.data.size() < upload.total) return;

        UPLOADS.remove(id);
        DeskBlockEntity desk = deskNear(player, upload.pos);
        if (desk == null) {
            player.sendMessage(Text.literal("Upload cancelled: stay by the desk until it finishes."), false);
            return;
        }
        byte[] data = upload.data.toByteArray();
        String song = hash(data);
        try {
            Files.createDirectories(file(server, song).getParent());
            Files.write(file(server, song), data);
        } catch (IOException e) {
            player.sendMessage(Text.literal("The server could not save the song."), false);
            return;
        }
        desk.setSong(song, upload.name, Math.max(1, upload.ticks));
        player.sendMessage(Text.literal("Music added: " + upload.name), false);
    }
}
