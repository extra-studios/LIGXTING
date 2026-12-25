package com.ligxting;

import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DyeItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Controls every Ligxting light within 16 blocks (8 up and down). */
public class ControlDeskBlock extends Block {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;

    public ControlDeskBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                              Hand hand, BlockHitResult hit) {
        if (hand != Hand.MAIN_HAND) return ActionResult.PASS;
        ItemStack stack = player.getStackInHand(hand);
        if (!stack.isEmpty() && !(stack.getItem() instanceof DyeItem)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;

        List<BlockPos> lights = BlockPos.stream(pos.add(-16, -8, -16), pos.add(16, 8, 16))
                .filter(p -> world.getBlockState(p).getBlock() instanceof LightBlock)
                .map(BlockPos::toImmutable)
                .toList();
        boolean anyLit = lights.stream().anyMatch(p -> world.getBlockState(p).get(LightBlock.LIT));
        int mode = lights.isEmpty() ? 0 : (world.getBlockState(lights.get(0)).get(LightBlock.MODE) + 1) % 4;

        for (BlockPos p : lights) {
            BlockState light = world.getBlockState(p);
            if (stack.getItem() instanceof DyeItem dye) {
                light = light.with(LightBlock.COLOR, dye.getColor());
            } else if (player.isSneaking()) {
                light = light.with(LightBlock.MODE, mode);
            } else {
                light = light.with(LightBlock.LIT, !anyLit);
            }
            world.setBlockState(p, light, Block.NOTIFY_LISTENERS);
        }
        world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.5f, 0.8f);
        player.sendMessage(Text.literal("Desk updated " + lights.size() + " lights"), true);
        return ActionResult.SUCCESS;
    }

    @Override
    public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
        return List.of(new ItemStack(this));
    }
}
