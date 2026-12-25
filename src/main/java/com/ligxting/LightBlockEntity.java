package com.ligxting;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/** A light's custom colour and aim, sent to players so they can see it. */
public class LightBlockEntity extends BlockEntity {
    /** 0xRRGGBB, or -1 to use the dye colour. */
    public int customColor = -1;
    public float pan;
    public float tilt;
    public int moveTicks = 20;
    /** Beam width multiplier. */
    public float size = 1f;
    /** Beam length in blocks, or 0 for the light's normal length. */
    public int length;

    // Client only: where the current movement started.
    private float fromPan;
    private float fromTilt;
    private long moveStart;

    public LightBlockEntity(BlockPos pos, BlockState state) {
        super(Ligxting.LIGHT_ENTITY, pos, state);
    }

    public float panAt(float time) {
        return MathHelper.lerp(progress(time), fromPan, pan);
    }

    public float tiltAt(float time) {
        return MathHelper.lerp(progress(time), fromTilt, tilt);
    }

    private float progress(float time) {
        return moveTicks <= 0 ? 1f : MathHelper.clamp((time - moveStart) / moveTicks, 0f, 1f);
    }

    /** Saves and sends the new values. Server side. */
    public void sync() {
        markDirty();
        world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
    }

    @Override
    public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        boolean client = world != null && world.isClient;
        float oldPan = client ? panAt(world.getTime()) : 0;
        float oldTilt = client ? tiltAt(world.getTime()) : 0;
        int oldColor = customColor;
        float targetPan = pan;
        float targetTilt = tilt;

        customColor = nbt.contains("color") ? nbt.getInt("color") : -1;
        pan = nbt.getFloat("pan");
        tilt = nbt.getFloat("tilt");
        moveTicks = nbt.contains("move") ? nbt.getInt("move") : 20;

        size = nbt.contains("size") ? nbt.getFloat("size") : 1f;
        length = nbt.getInt("length");

        if (!client) return;
        if (pan != targetPan || tilt != targetTilt) {
            fromPan = oldPan;
            fromTilt = oldTilt;
            moveStart = world.getTime();
        }
        // Redraw the block so its lens picks up the new colour.
        if (customColor != oldColor) {
            world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        nbt.putInt("color", customColor);
        nbt.putFloat("pan", pan);
        nbt.putFloat("tilt", tilt);
        nbt.putInt("move", moveTicks);
        nbt.putFloat("size", size);
        nbt.putInt("length", length);
    }

    @Override
    public Packet<ClientPlayPacketListener> toUpdatePacket() {
        return BlockEntityUpdateS2CPacket.create(this);
    }

    @Override
    public NbtCompound toInitialChunkDataNbt() {
        return createNbt();
    }
}
