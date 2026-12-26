package com.ligxting.client;

import com.ligxting.ControlDeskBlock;
import com.ligxting.Script;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** One slider per linked speaker, setting how far away it can be heard. */
public class SpeakerScreen extends Screen {
    private final Screen parent;
    private final BlockPos pos;
    private int shown;

    public SpeakerScreen(Screen parent, BlockPos pos) {
        super(Text.literal("Speaker Range"));
        this.parent = parent;
        this.pos = pos;
    }

    @Override
    protected void init() {
        List<MusicClient.Speaker> speakers = MusicClient.speakers(pos);
        shown = speakers.size();
        int w = Math.min(300, width - 20);
        int x = (width - w) / 2;
        for (int i = 0; i < speakers.size(); i++) {
            addDrawableChild(new RangeSlider(x, 30 + i * 22, w, i, speakers.get(i)));
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Back"), b -> client.setScreen(parent))
                .dimensions(width / 2 - 50, height - 28, 100, 20).build());
    }

    private final class RangeSlider extends SliderWidget {
        private final int index;
        private final BlockPos speaker;
        private int range;

        RangeSlider(int x, int y, int w, int index, MusicClient.Speaker info) {
            super(x, y, w, 20, Text.empty(), (info.range() - 4) / 92.0);
            this.index = index;
            this.speaker = info.pos();
            this.range = info.range();
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (speaker == null) return;
            setMessage(Text.literal("Speaker " + (index + 1) + " (" + speaker.toShortString() + "): "
                    + range + " blocks"));
        }

        @Override
        protected void applyValue() {
            int next = 4 + (int) Math.round(value * 92);
            if (next == range) return;
            range = next;
            MusicClient.setRange(pos, index, range);
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeBlockPos(pos);
            buf.writeByte(ControlDeskBlock.SPEAKER_RANGE);
            buf.writeString(speaker.asLong() + " " + range, Script.MAX_LENGTH);
            ClientPlayNetworking.send(ControlDeskBlock.ACTION_PACKET, buf);
        }
    }

    @Override
    public void tick() {
        // The list arrives from the server a moment after the desk is opened.
        if (MusicClient.speakers(pos).size() != shown) clearAndInit();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFF);
        if (shown == 0) {
            context.drawCenteredTextWithShadow(textRenderer, "No speakers linked yet.", width / 2, 50, 0xBBBBBB);
            context.drawCenteredTextWithShadow(textRenderer, "Click the desk with a stick, then each speaker.",
                    width / 2, 64, 0xBBBBBB);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
