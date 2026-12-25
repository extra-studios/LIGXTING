package com.ligxting;

import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DyeItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

public class LightBlock extends Block implements BlockEntityProvider {
    public static final DirectionProperty FACING = Properties.FACING;
    public static final BooleanProperty LIT = Properties.LIT;
    public static final BooleanProperty POWERED = Properties.POWERED;
    public static final EnumProperty<DyeColor> COLOR = EnumProperty.of("color", DyeColor.class);
    public static final IntProperty MODE = IntProperty.of("mode", 0, 3);
    public static final String[] MODE_NAMES = {"Static", "Sweep", "Circle", "Rainbow"};

    public final Fixture fixture;

    public LightBlock(Fixture fixture, Settings settings) {
        super(settings);
        this.fixture = fixture;
        setDefaultState(getStateManager().getDefaultState()
                .with(FACING, Direction.UP)
                .with(LIT, true)
                .with(POWERED, false)
                .with(COLOR, fixture.color)
                .with(MODE, fixture.defaultMode));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, POWERED, COLOR, MODE);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState()
                .with(FACING, ctx.getSide())
                .with(POWERED, ctx.getWorld().isReceivingRedstonePower(ctx.getBlockPos()));
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
                              Hand hand, BlockHitResult hit) {
        if (hand != Hand.MAIN_HAND) return ActionResult.PASS;
        ItemStack stack = player.getStackInHand(hand);
        BlockState next;
        String message;
        // A stick links this light to the desk you clicked with it.
        if (stack.isOf(Items.STICK)) {
            if (!world.isClient) ControlDeskBlock.link(world, pos, player);
            return ActionResult.success(world.isClient);
        }
        if (stack.getItem() instanceof DyeItem dye) {
            if (!world.isClient && world.getBlockEntity(pos) instanceof LightBlockEntity light) {
                light.customColor = -1;
                light.sync();
            }
            next = state.with(COLOR, dye.getColor());
            message = "Colour: " + dye.getColor().getName().replace('_', ' ');
        } else if (!stack.isEmpty()) {
            return ActionResult.PASS;
        } else if (player.isSneaking()) {
            if (fixture.beam == Fixture.Beam.NONE || fixture.beam == Fixture.Beam.STROBE) {
                return ActionResult.PASS;
            }
            next = state.cycle(MODE);
            message = "Effect: " + MODE_NAMES[next.get(MODE)];
        } else {
            next = state.cycle(LIT);
            message = next.get(LIT) ? "Light on" : "Light off";
        }
        if (!world.isClient) {
            world.setBlockState(pos, next, Block.NOTIFY_ALL);
            world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.3f, 1.2f);
            player.sendMessage(Text.literal(message), true);
        }
        return ActionResult.success(world.isClient);
    }

    /** Redstone: the light follows the signal whenever the signal changes. */
    @Override
    public void neighborUpdate(BlockState state, World world, BlockPos pos, Block source,
                               BlockPos sourcePos, boolean notify) {
        if (world.isClient) return;
        boolean powered = world.isReceivingRedstonePower(pos);
        if (powered != state.get(POWERED)) {
            world.setBlockState(pos, state.with(POWERED, powered).with(LIT, powered), Block.NOTIFY_LISTENERS);
        }
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        int[] b = fixture.box;
        int x1 = b[0], y1 = b[1], z1 = b[2], x2 = b[3], y2 = b[4], z2 = b[5];
        return switch (state.get(FACING)) {
            case UP -> createCuboidShape(x1, y1, z1, x2, y2, z2);
            case DOWN -> createCuboidShape(x1, 16 - y2, 16 - z2, x2, 16 - y1, 16 - z1);
            case NORTH -> createCuboidShape(x1, z1, 16 - y2, x2, z2, 16 - y1);
            case SOUTH -> createCuboidShape(16 - x2, z1, y1, 16 - x1, z2, y2);
            case EAST -> createCuboidShape(y1, z1, x1, y2, z2, x2);
            case WEST -> createCuboidShape(16 - y2, z1, 16 - x2, 16 - y1, z2, 16 - x1);
        };
    }

    @Override
    public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
        return List.of(new ItemStack(this));
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new LightBlockEntity(pos, state);
    }
}
