package com.ligxting;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

public class Ligxting implements ModInitializer {
    public static final String ID = "ligxting";
    public static final List<LightBlock> LIGHTS = new ArrayList<>();
    private static final List<Block> ALL = new ArrayList<>();
    public static Block TRUSS;
    public static Item HEADPHONES;
    public static BlockEntityType<LightBlockEntity> LIGHT_ENTITY;
    public static BlockEntityType<DeskBlockEntity> DESK_ENTITY;

    private static AbstractBlock.Settings settings() {
        return AbstractBlock.Settings.create().strength(1.0f).sounds(BlockSoundGroup.METAL).nonOpaque();
    }

    private static <T extends Block> T register(String name, T block) {
        Identifier id = new Identifier(ID, name);
        Registry.register(Registries.BLOCK, id, block);
        Registry.register(Registries.ITEM, id, new BlockItem(block, new Item.Settings()));
        ALL.add(block);
        return block;
    }

    @Override
    public void onInitialize() {
        for (Fixture f : Fixture.values()) {
            LIGHTS.add(register(f.id, new LightBlock(f,
                    settings().luminance(s -> s.get(LightBlock.LIT) ? f.luminance : 0))));
        }
        Block desk = register("control_desk", new ControlDeskBlock(settings()));
        DESK_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, new Identifier(ID, "desk"),
                FabricBlockEntityTypeBuilder.create(DeskBlockEntity::new, desk).build());
        ControlDeskBlock.registerPackets();
        MusicNet.register();
        SpeakerBlock.registerPackets();
        HEADPHONES = Registry.register(Registries.ITEM, new Identifier(ID, "headphones"),
                new HeadphonesItem(new Item.Settings().maxCount(1)));
        register("speaker", new SpeakerBlock(settings()));
        Item remote = Registry.register(Registries.ITEM, new Identifier(ID, "show_remote"),
                new ShowRemoteItem(new Item.Settings().maxCount(1)));
        TRUSS = register("truss", new Block(settings()) {
            @Override
            public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
                return List.of(new ItemStack(this));
            }
        });
        register("light_stand", new Block(settings()) {
            @Override
            public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                return createCuboidShape(5, 0, 5, 11, 16, 11);
            }

            @Override
            public List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder builder) {
                return List.of(new ItemStack(this));
            }
        });

        LIGHT_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, new Identifier(ID, "light"),
                FabricBlockEntityTypeBuilder.create(LightBlockEntity::new, LIGHTS.toArray(Block[]::new)).build());

        Registry.register(Registries.ITEM_GROUP, new Identifier(ID, "lights"), FabricItemGroup.builder()
                .displayName(Text.translatable("itemGroup.ligxting"))
                .icon(() -> new ItemStack(ALL.get(0)))
                .entries((context, entries) -> {
                    ALL.forEach(entries::add);
                    entries.add(remote);
                    entries.add(HEADPHONES);
                })
                .build());
    }
}
