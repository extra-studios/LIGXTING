package com.ligxting.client;

import com.ligxting.ControlDeskBlock;
import com.ligxting.DeskBlockEntity;
import com.ligxting.Script;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.EditBoxWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** The programming screen of the control desk. */
public class DeskScreen extends Screen {
    private final BlockPos pos;
    private String source;
    private String status = "";
    private EditBoxWidget editor;

    public DeskScreen(BlockPos pos, String source) {
        super(Text.literal("Lighting Control Desk"));
        this.pos = pos;
        this.source = source;
    }

    @Override
    protected void init() {
        int w = Math.min(320, width - 20);
        int x = (width - w) / 2;
        editor = new EditBoxWidget(textRenderer, x, 24, w, height - 90,
                Text.literal("all on"), Text.literal("Program"));
        editor.setMaxLength(Script.MAX_LENGTH);
        editor.setText(source);
        editor.setChangeListener(text -> source = text);
        addDrawableChild(editor);
        setInitialFocus(editor);

        String[] labels = {"Run", "Stop", "Save", "All on/off"};
        int[] actions = {ControlDeskBlock.RUN, ControlDeskBlock.STOP,
                ControlDeskBlock.SAVE, ControlDeskBlock.TOGGLE};
        int bw = w / 4;
        for (int i = 0; i < 4; i++) {
            int action = actions[i];
            addDrawableChild(ButtonWidget.builder(Text.literal(labels[i]), b -> send(action))
                    .dimensions(x + i * bw, height - 46, bw - 2, 20).build());
        }
    }

    private void send(int action) {
        String error = action == ControlDeskBlock.RUN ? DeskBlockEntity.check(source).error() : null;
        if (error != null) {
            status = error;
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBlockPos(pos);
        buf.writeByte(action);
        buf.writeString(source, Script.MAX_LENGTH);
        ClientPlayNetworking.send(ControlDeskBlock.ACTION_PACKET, buf);
        status = switch (action) {
            case ControlDeskBlock.RUN -> "Running";
            case ControlDeskBlock.STOP -> "Stopped";
            case ControlDeskBlock.SAVE -> "Saved";
            default -> "Lights switched";
        };
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, height - 18, 0xFFE62B);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
