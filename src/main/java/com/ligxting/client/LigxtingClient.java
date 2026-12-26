package com.ligxting.client;

import com.ligxting.ControlDeskBlock;
import com.ligxting.LightBlock;
import com.ligxting.LightBlockEntity;
import com.ligxting.Script;
import com.ligxting.SpeakerBlock;
import com.ligxting.Ligxting;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.block.Block;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactories;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;

public class LigxtingClient implements ClientModInitializer {
    /** Bright stage colours, in DyeColor order. */
    private static final int[] COLORS = {
            0xFFFFFF, 0xFF8A14, 0xFF2BD6, 0x45B6FF, 0xFFE62B, 0x6CFF2B, 0xFF7AB0, 0x777777,
            0xC4C4C4, 0x14F0FF, 0x9B30FF, 0x2448FF, 0xA5622A, 0x14B83C, 0xFF1E1E, 0x3A2A55
    };

    public static int rgb(DyeColor color) {
        return COLORS[color.ordinal()];
    }

    private static int dim(int c) {
        return ((c >> 2) & 0x3F3F3F);
    }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(ControlDeskBlock.OPEN_PACKET, (client, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            String source = buf.readString(Script.MAX_LENGTH);
            int lights = buf.readVarInt();
            client.execute(() -> client.setScreen(new DeskScreen(pos, source, lights)));
        });
        MusicClient.register();
        ClientPlayNetworking.registerGlobalReceiver(SpeakerBlock.OPEN_DIAL, (client, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            int volume = buf.readVarInt();
            client.execute(() -> client.setScreen(new DialScreen(pos, volume)));
        });
        for (LightBlock block : Ligxting.LIGHTS) {
            ColorProviderRegistry.BLOCK.register((state, world, pos, tint) -> {
                int c = rgb(state.get(LightBlock.COLOR));
                if (world != null && pos != null && world.getBlockEntity(pos) instanceof LightBlockEntity light
                        && light.customColor >= 0) {
                    c = light.customColor;
                }
                return state.get(LightBlock.LIT) ? c : dim(c);
            }, block);
            ColorProviderRegistry.ITEM.register((stack, tint) -> rgb(block.fixture.color), block);
            BlockRenderLayerMap.INSTANCE.putBlock(block, RenderLayer.getCutout());
        }
        BlockRenderLayerMap.INSTANCE.putBlock((Block) Ligxting.TRUSS, RenderLayer.getCutout());
        BlockEntityRendererFactories.register(Ligxting.LIGHT_ENTITY, context -> new BeamRenderer());
    }
}
