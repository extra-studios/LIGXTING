package com.ligxting.client;

import com.ligxting.SpeakerBlock;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/** A volume knob for one speaker. Drag it round, or use the mouse wheel. */
public class DialScreen extends Screen {
    private static final int RADIUS = 36;
    private final BlockPos pos;
    private int volume;
    private boolean turning;

    public DialScreen(BlockPos pos, int volume) {
        super(Text.literal("Speaker Volume"));
        this.pos = pos;
        this.volume = volume;
    }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width / 2 - 50, height / 2 + 62, 100, 20).build());
    }

    private void set(int next) {
        next = MathHelper.clamp(next, 0, 10);
        if (next == volume) return;
        volume = next;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(pos);
        buf.writeVarInt(volume);
        ClientPlayNetworking.send(SpeakerBlock.SET_VOLUME, buf);
    }

    /** The dial sweeps from 7 o'clock (silent) round to 5 o'clock (full). */
    private void turn(double mouseX, double mouseY) {
        double degrees = Math.toDegrees(Math.atan2(mouseX - width / 2.0, height / 2.0 - mouseY));
        set((int) Math.round((MathHelper.clamp(degrees, -135, 135) + 135) / 27));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && Math.hypot(mouseX - width / 2.0, mouseY - height / 2.0) <= RADIUS + 12) {
            turning = true;
            turn(mouseX, mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (turning) {
            turn(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        turning = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        set(volume + (int) Math.signum(vertical));
        return true;
    }

    private void disc(DrawContext context, int cx, int cy, int r, int colour) {
        for (int y = -r; y <= r; y++) {
            int x = (int) Math.sqrt(r * r - y * y);
            context.fill(cx - x, cy + y, cx + x + 1, cy + y + 1, colour);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int cx = width / 2;
        int cy = height / 2;
        context.drawCenteredTextWithShadow(textRenderer, title, cx, cy - 66, 0xFFFFFF);
        for (int i = 0; i <= 10; i++) {
            double a = Math.toRadians(-135 + i * 27);
            disc(context, cx + (int) Math.round(Math.sin(a) * (RADIUS + 8)),
                    cy - (int) Math.round(Math.cos(a) * (RADIUS + 8)), 2, i <= volume ? 0xFF9B30FF : 0xFF55556A);
        }
        disc(context, cx, cy, RADIUS, 0xFF8888A0);
        disc(context, cx, cy, RADIUS - 2, 0xFF2A2A36);
        double a = Math.toRadians(-135 + volume * 27);
        for (int i = 12; i <= RADIUS - 6; i += 2) {
            disc(context, cx + (int) Math.round(Math.sin(a) * i), cy - (int) Math.round(Math.cos(a) * i), 2, 0xFFFFFFFF);
        }
        context.drawCenteredTextWithShadow(textRenderer, volume * 10 + "%", cx, cy + 46, 0x7FE0FF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
