package com.ligxting;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DyeItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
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
import net.minecraft.util.math.GlobalPos;
import net.minecraft.world.World;

/** Controls the lights that players have linked to it with a stick. */
public class ControlDeskBlock extends Block implements BlockEntityProvider {
    public static final Identifier OPEN_PACKET = new Identifier(Ligxting.ID, "open_desk");
    public static final Identifier ACTION_PACKET = new Identifier(Ligxting.ID, "desk_action");
    public static final int SAVE = 0, RUN = 1, STOP = 2, TOGGLE = 3, PREVIEW = 4, REMOVE_SONG = 5, SPEAKER_RANGE = 6;
    private static final int LINK_RANGE = 128;
    /** Which desk each player is currently linking to. */
    private static final Map<UUID, GlobalPos> SELECTED = new HashMap<>();
    /** The desk each player last opened, so they can walk away with its screen still up. */
    private static final Map<UUID, GlobalPos> OPENED = new HashMap<>();

    /** Next to any desk, or within 128 blocks of the one whose screen they opened. */
    static boolean mayUse(PlayerEntity player, BlockPos pos) {
        if (player.isSpectator()) return false;
        double distance = player.squaredDistanceTo(pos.toCenterPos());
        return distance <= 64 || (distance <= 128 * 128
                && GlobalPos.create(player.getWorld().getRegistryKey(), pos).equals(OPENED.get(player.getUuid())));
    }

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
        if (stack.isOf(Items.STICK)) {
            if (!world.isClient && world.getBlockEntity(pos) instanceof DeskBlockEntity desk) {
                SELECTED.put(player.getUuid(), GlobalPos.create(world.getRegistryKey(), pos.toImmutable()));
                player.sendMessage(Text.literal("Desk selected (" + desk.prune()
                        + " linked). Now click lights with the stick."), true);
            }
            return ActionResult.success(world.isClient);
        }
        if (!stack.isEmpty() && !(stack.getItem() instanceof DyeItem)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        if (!(world.getBlockEntity(pos) instanceof DeskBlockEntity desk)) return ActionResult.PASS;

        // Empty hand opens the programming screen.
        if (stack.isEmpty() && !player.isSneaking()) {
            OPENED.put(player.getUuid(), GlobalPos.create(world.getRegistryKey(), pos.toImmutable()));
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeBlockPos(pos);
            buf.writeString(desk.getSource(), Script.MAX_LENGTH);
            buf.writeVarInt(desk.prune());
            ServerPlayNetworking.send((ServerPlayerEntity) player, OPEN_PACKET, buf);
            return ActionResult.SUCCESS;
        }

        List<BlockPos> lights = desk.findLights();
        int mode = lights.isEmpty() ? 0 : (world.getBlockState(lights.get(0)).get(LightBlock.MODE) + 1) % 4;
        for (BlockPos p : lights) {
            BlockState light = world.getBlockState(p);
            if (stack.getItem() instanceof DyeItem dye) {
                light = light.with(LightBlock.COLOR, dye.getColor());
                if (world.getBlockEntity(p) instanceof LightBlockEntity entity) {
                    entity.customColor = -1;
                    entity.sync();
                }
            } else {
                light = light.with(LightBlock.MODE, mode);
            }
            world.setBlockState(p, light, Block.NOTIFY_LISTENERS);
        }
        world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.5f, 0.8f);
        player.sendMessage(Text.literal("Desk updated " + lights.size() + " lights"), true);
        return ActionResult.SUCCESS;
    }

    /** A player clicked a light with a stick: link it to, or unlink it from, their desk. */
    static void link(World world, BlockPos light, PlayerEntity player) {
        GlobalPos selected = SELECTED.get(player.getUuid());
        if (selected == null || !selected.getDimension().equals(world.getRegistryKey())
                || !(world.getBlockEntity(selected.getPos()) instanceof DeskBlockEntity desk)) {
            player.sendMessage(Text.literal("Click a control desk with the stick first"), true);
            return;
        }
        if (!selected.getPos().isWithinDistance(light, LINK_RANGE)) {
            player.sendMessage(Text.literal("Too far from the desk (max " + LINK_RANGE + " blocks)"), true);
            return;
        }
        boolean speaker = world.getBlockState(light).getBlock() instanceof SpeakerBlock;
        int number = speaker ? desk.toggleSpeaker(light) : desk.toggleLink(light);
        String message = number > 0 ? "Linked as " + (speaker ? "speaker " : "light ") + number
                : number == 0 ? "Unlinked (later numbers move down)" : "This desk is full";
        world.playSound(null, light, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.3f, 1.6f);
        player.sendMessage(Text.literal(message), true);
    }

    /** Handles the buttons of the programming screen. Called once at start-up. */
    public static void registerPackets() {
        ServerPlayNetworking.registerGlobalReceiver(ACTION_PACKET, (server, player, handler, buf, sender) -> {
            BlockPos pos = buf.readBlockPos();
            int action = buf.readByte();
            String source = buf.readString(Script.MAX_LENGTH);
            server.execute(() -> {
                World world = player.getWorld();
                // Only accept changes from a player standing at a real desk.
                if (!mayUse(player, pos) || !(world.getBlockEntity(pos) instanceof DeskBlockEntity desk)) {
                    return;
                }
                // Joystick previews move the lights without changing the saved program.
                if (action == PREVIEW) {
                    desk.preview(source);
                    return;
                }
                if (action == SPEAKER_RANGE) {
                    String[] parts = source.split(" ");
                    try {
                        desk.setRange(BlockPos.fromLong(Long.parseLong(parts[0])), Integer.parseInt(parts[1]));
                    } catch (RuntimeException ignored) {
                        // A malformed packet: ignore it.
                    }
                    return;
                }
                if (action == REMOVE_SONG) {
                    desk.setSong("", "", 0);
                    return;
                }
                desk.setSource(source);
                if (action == RUN) {
                    String error = desk.run();
                    if (error != null) player.sendMessage(Text.literal(error), false);
                } else if (action == STOP) {
                    desk.stop();
                } else if (action == TOGGLE) {
                    desk.stop();
                    List<BlockPos> lights = desk.findLights();
                    boolean anyLit = lights.stream()
                            .anyMatch(p -> world.getBlockState(p).get(LightBlock.LIT));
                    for (BlockPos p : lights) {
                        world.setBlockState(p, world.getBlockState(p).with(LightBlock.LIT, !anyLit),
                                Block.NOTIFY_LISTENERS);
                    }
                }
            });
        });
    }

    @Override
    public void neighborUpdate(BlockState state, World world, BlockPos pos, Block source,
                               BlockPos sourcePos, boolean notify) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof DeskBlockEntity desk) {
            desk.redstone(world.isReceivingRedstonePower(pos));
        }
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new DeskBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (world.isClient || type != Ligxting.DESK_ENTITY) return null;
        return (w, p, s, entity) -> ((DeskBlockEntity) entity).tick();
    }

    @Override
    public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
        return List.of(new ItemStack(this));
    }
}
