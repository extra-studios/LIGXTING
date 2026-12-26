package com.ligxting;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Right click a desk to pair, then right click anywhere else to start or stop its show. */
public class ShowRemoteItem extends Item {
    public ShowRemoteItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        World world = context.getWorld();
        BlockPos pos = context.getBlockPos();
        if (!(world.getBlockState(pos).getBlock() instanceof ControlDeskBlock)) return ActionResult.PASS;
        if (!world.isClient) {
            NbtCompound nbt = context.getStack().getOrCreateNbt();
            nbt.putLong("desk", pos.asLong());
            nbt.putString("dimension", world.getRegistryKey().getValue().toString());
            if (context.getPlayer() != null) {
                context.getPlayer().sendMessage(Text.literal("Remote paired with this desk"), true);
            }
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        if (!world.isClient) {
            NbtCompound nbt = stack.getNbt();
            String message;
            if (nbt == null || !nbt.contains("desk")) {
                message = "Right click a control desk to pair the remote";
            } else {
                BlockPos pos = BlockPos.fromLong(nbt.getLong("desk"));
                if (!nbt.getString("dimension").equals(world.getRegistryKey().getValue().toString())) {
                    message = "The desk is in another dimension";
                } else if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                    message = "Too far: the desk's area is not loaded";
                } else if (world.getBlockEntity(pos) instanceof DeskBlockEntity desk) {
                    message = desk.toggleShow();
                } else {
                    message = "That desk is gone";
                }
            }
            player.sendMessage(Text.literal(message), true);
        }
        return TypedActionResult.success(stack, world.isClient);
    }
}
