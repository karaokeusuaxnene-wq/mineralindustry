package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;

public class BorerCasingBlock extends HorizontalFacingBlock {
    public BorerCasingBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(BorerCasingBlock::new);
    }
}
