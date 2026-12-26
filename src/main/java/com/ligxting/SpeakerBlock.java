package com.ligxting;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.state.property.IntProperty;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Plays the music of the desk it is linked to. */
public class SpeakerBlock extends Block {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;

    /** Volume in steps of 10%. */
    public static final IntProperty VOLUME = IntProperty.of("volume", 0, 10);
    public static final Identifier OPEN_DIAL = new Identifier(Ligxting.ID, "open_dial");
    public static final Identifier SET_VOLUME = new Identifier(Ligxting.ID, "set_volume");

    public SpeakerBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(VOLUME, 10));
    }

    public static void registerPackets() {
        ServerPlayNetworking.registerGlobalReceiver(SET_VOLUME, (server, player, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            int volume = buf.readVarInt();
            server.execute(() -> {
                World world = player.getWorld();
                if (player.isSpectator() || player.squaredDistanceTo(pos.toCenterPos()) > 64) return;
                BlockState state = world.getBlockState(pos);
                if (state.getBlock() instanceof SpeakerBlock && volume >= 0 && volume <= 10) {
                    world.setBlockState(pos, state.with(VOLUME, volume), Block.NOTIFY_LISTENERS);
                }
            });
        });
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, VOLUME);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                              Hand hand, BlockHitResult hit) {
        ItemStack stack = player.getStackInHand(hand);
        if (hand != Hand.MAIN_HAND || !(stack.isEmpty() || stack.isOf(Items.STICK))) return ActionResult.PASS;
        if (!world.isClient) {
            if (stack.isOf(Items.STICK)) {
                ControlDeskBlock.link(world, pos, player);
            } else {
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeBlockPos(pos);
                buf.writeVarInt(state.get(VOLUME));
                ServerPlayNetworking.send((ServerPlayerEntity) player, OPEN_DIAL, buf);
            }
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
        return List.of(new ItemStack(this));
    }
}
