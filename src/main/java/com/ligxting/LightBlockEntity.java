package com.ligxting;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;

/** Holds no data; it exists so the client can draw beams. */
public class LightBlockEntity extends BlockEntity {
    public LightBlockEntity(BlockPos pos, BlockState state) {
        super(Ligxting.LIGHT_ENTITY, pos, state);
    }
}
