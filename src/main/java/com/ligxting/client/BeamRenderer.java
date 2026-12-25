package com.ligxting.client;

import com.ligxting.Fixture;
import com.ligxting.LightBlock;
import com.ligxting.LightBlockEntity;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public class BeamRenderer implements BlockEntityRenderer<LightBlockEntity> {
    private static final int SIDES = 8;

    @Override
    public void render(LightBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider consumers, int light, int overlay) {
        BlockState state = entity.getCachedState();
        World world = entity.getWorld();
        if (world == null || !(state.getBlock() instanceof LightBlock block) || !state.get(LightBlock.LIT)) return;

        float time = (world.getTime() % 24000L) + tickDelta;
        float phase = (entity.getPos().getX() + entity.getPos().getZ()) * 0.6f;
        int mode = state.get(LightBlock.MODE);
        int color = mode == 3
                ? MathHelper.hsvToRgb(MathHelper.fractionalPart(Math.abs(time * 0.01f + phase * 0.1f)), 1f, 1f)
                : entity.customColor >= 0 ? entity.customColor : LigxtingClient.rgb(state.get(LightBlock.COLOR));

        matrices.push();
        matrices.translate(0.5, 0.5, 0.5);
        matrices.multiply(state.get(LightBlock.FACING).getRotationQuaternion());

        // The aim set from the desk; effects move around it.
        Quaternionf aim = new Quaternionf()
                .mul(RotationAxis.POSITIVE_Y.rotationDegrees(entity.panAt(time(world, tickDelta))))
                .mul(RotationAxis.POSITIVE_Z.rotationDegrees(entity.tiltAt(time(world, tickDelta))));
        Quaternionf move = new Quaternionf(aim);
        if (mode == 1 || mode == 3) {
            move.mul(RotationAxis.POSITIVE_Z.rotationDegrees(35f * MathHelper.sin(time * 0.05f + phase)));
        } else if (mode == 2) {
            move.mul(RotationAxis.POSITIVE_Y.rotationDegrees((time * 4f + phase * 40f) % 360f));
            move.mul(RotationAxis.POSITIVE_Z.rotationDegrees(30f));
        }

        VertexConsumer out = consumers.getBuffer(RenderLayer.getLightning());
        Fixture.Beam type = block.fixture.beam;
        switch (type) {
            case SPOT -> beam(entity, matrices, out, color, move, 0f, 24f, 0.14f, 0.45f, 0.40f);
            case WASH -> beam(entity, matrices, out, color, move, 0f, 9f, 0.25f, 2.2f, 0.18f);
            case BAR -> {
                for (int i = 0; i < 4; i++) {
                    Quaternionf q = new Quaternionf(move)
                            .mul(RotationAxis.POSITIVE_Z.rotationDegrees((i - 1.5f) * -8f));
                    beam(entity, matrices, out, color, q, (i - 1.5f) * 0.25f, 16f, 0.06f, 0.18f, 0.40f);
                }
            }
            case LASER -> {
                for (int i = -3; i <= 3; i++) {
                    Quaternionf q = new Quaternionf(move)
                            .mul(RotationAxis.POSITIVE_Z.rotationDegrees(i * 12f));
                    beam(entity, matrices, out, color, q, 0f, 32f, 0.015f, 0.015f, 0.85f);
                }
            }
            case STROBE -> {
                // Two flashes a second, kept slow on purpose.
                if (world.getTime() % 10 < 2) {
                    beam(entity, matrices, out, color, aim, 0f, 5f, 0.45f, 2.5f, 0.45f);
                }
            }
            default -> { }
        }
        matrices.pop();
    }

    private static float time(World world, float tickDelta) {
        return world.getTime() + tickDelta;
    }

    /** Draws one tapered beam that stops at the first block it hits. */
    private void beam(LightBlockEntity entity, MatrixStack matrices, VertexConsumer out, int color,
                      Quaternionf rotation, float offsetX, float length, float startRadius,
                      float endRadius, float alpha) {
        matrices.push();
        matrices.translate(offsetX, 0, 0);
        matrices.multiply(rotation);

        // Size and length set from the desk.
        startRadius *= entity.size;
        endRadius *= entity.size;
        if (entity.length > 0) length = entity.length;

        float clipped = clip(entity, rotation, offsetX, length);
        float radius = startRadius + (endRadius - startRadius) * (clipped / length);
        float endAlpha = alpha * (1f - clipped / length);

        float r = ((color >> 16) & 255) / 255f;
        float g = ((color >> 8) & 255) / 255f;
        float b = (color & 255) / 255f;
        Matrix4f m = matrices.peek().getPositionMatrix();
        float y0 = 0.3f;
        float y1 = Math.max(y0, clipped);

        for (int i = 0; i < SIDES; i++) {
            float a = MathHelper.TAU * i / SIDES;
            float c = MathHelper.TAU * (i + 1) / SIDES;
            float ax = MathHelper.cos(a), az = MathHelper.sin(a);
            float cx = MathHelper.cos(c), cz = MathHelper.sin(c);
            // Both windings so the beam shows from inside and outside.
            vertex(out, m, ax * startRadius, y0, az * startRadius, r, g, b, alpha);
            vertex(out, m, cx * startRadius, y0, cz * startRadius, r, g, b, alpha);
            vertex(out, m, cx * radius, y1, cz * radius, r, g, b, endAlpha);
            vertex(out, m, ax * radius, y1, az * radius, r, g, b, endAlpha);

            vertex(out, m, ax * radius, y1, az * radius, r, g, b, endAlpha);
            vertex(out, m, cx * radius, y1, cz * radius, r, g, b, endAlpha);
            vertex(out, m, cx * startRadius, y0, cz * startRadius, r, g, b, alpha);
            vertex(out, m, ax * startRadius, y0, az * startRadius, r, g, b, alpha);
        }
        matrices.pop();
    }

    private float clip(LightBlockEntity entity, Quaternionf rotation, float offsetX, float length) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || entity.getWorld() == null) return length;
        Quaternionf facing = entity.getCachedState().get(LightBlock.FACING).getRotationQuaternion();
        Vector3f dir = new Quaternionf(facing).mul(rotation).transform(new Vector3f(0, 1, 0));
        Vector3f shift = new Quaternionf(facing).transform(new Vector3f(offsetX, 0, 0));
        Vec3d center = Vec3d.ofCenter(entity.getPos()).add(shift.x, shift.y, shift.z);
        Vec3d start = center.add(dir.x * 0.9, dir.y * 0.9, dir.z * 0.9);
        Vec3d end = center.add(dir.x * length, dir.y * length, dir.z * length);
        HitResult hit = entity.getWorld().raycast(new RaycastContext(start, end,
                RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, client.player));
        return hit.getType() == HitResult.Type.MISS ? length : (float) hit.getPos().distanceTo(center);
    }

    private static void vertex(VertexConsumer out, Matrix4f m, float x, float y, float z,
                               float r, float g, float b, float a) {
        out.vertex(m, x, y, z).color(r, g, b, a).next();
    }

    @Override
    public boolean rendersOutsideBoundingBox(LightBlockEntity entity) {
        return true;
    }

    @Override
    public int getRenderDistance() {
        return 128;
    }
}
