package com.toolkit.mineralindustry.recipe;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.toolkit.mineralindustry.MineralRecipes;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;

/** 冲压机配方：{ fluid, metal, water, mold, result, ticks, eu_per_tick }。 */
public class PressingRecipe implements Recipe<SingleRecipeInput> {
    private final Fluid fluid;
    private final int metal;
    private final int water;
    private final Item mold;
    private final ItemStack result;
    private final int ticks;
    private final int euPerTick;

    public PressingRecipe(Fluid fluid, int metal, int water, Item mold, ItemStack result, int ticks, int euPerTick) {
        this.fluid = fluid;
        this.metal = metal;
        this.water = water;
        this.mold = mold;
        this.result = result;
        this.ticks = ticks;
        this.euPerTick = euPerTick;
    }

    public Fluid fluid() {
        return fluid;
    }

    public int metal() {
        return metal;
    }

    public int water() {
        return water;
    }

    public Item mold() {
        return mold;
    }

    public int ticks() {
        return ticks;
    }

    public int euPerTick() {
        return euPerTick;
    }

    @Override
    public boolean matches(SingleRecipeInput input, Level level) {
        return input.item().is(mold);
    }

    @Override
    public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) {
        return result.copy();
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<? extends Recipe<SingleRecipeInput>> getSerializer() {
        return MineralRecipes.PRESSING_SERIALIZER.get();
    }

    @Override
    public RecipeType<? extends Recipe<SingleRecipeInput>> getType() {
        return MineralRecipes.PRESSING.get();
    }

    @Override
    public PlacementInfo placementInfo() {
        return PlacementInfo.NOT_PLACEABLE;
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return RecipeBookCategories.CRAFTING_MISC;
    }

    public static class Serializer implements RecipeSerializer<PressingRecipe> {
        public static final MapCodec<PressingRecipe> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
                BuiltInRegistries.FLUID.byNameCodec().fieldOf("fluid").forGetter(PressingRecipe::fluid),
                Codec.INT.fieldOf("metal").forGetter(PressingRecipe::metal),
                Codec.INT.fieldOf("water").forGetter(PressingRecipe::water),
                BuiltInRegistries.ITEM.byNameCodec().fieldOf("mold").forGetter(PressingRecipe::mold),
                ItemStack.CODEC.fieldOf("result").forGetter(PressingRecipe::resultForCodec),
                Codec.INT.fieldOf("ticks").forGetter(PressingRecipe::ticks),
                Codec.INT.fieldOf("eu_per_tick").forGetter(PressingRecipe::euPerTick)
        ).apply(inst, PressingRecipe::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, PressingRecipe> STREAM_CODEC = StreamCodec.of(
                (buf, recipe) -> {
                    ByteBufCodecs.registry(Registries.FLUID).encode(buf, recipe.fluid);
                    buf.writeVarInt(recipe.metal);
                    buf.writeVarInt(recipe.water);
                    ByteBufCodecs.registry(Registries.ITEM).encode(buf, recipe.mold);
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, recipe.result);
                    buf.writeVarInt(recipe.ticks);
                    buf.writeVarInt(recipe.euPerTick);
                },
                buf -> new PressingRecipe(
                        ByteBufCodecs.registry(Registries.FLUID).decode(buf),
                        buf.readVarInt(), buf.readVarInt(),
                        ByteBufCodecs.registry(Registries.ITEM).decode(buf),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                        buf.readVarInt(), buf.readVarInt()));

        @Override
        public MapCodec<PressingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, PressingRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }

    private ItemStack resultForCodec() {
        return result;
    }

    public ItemStack result() {
        return result.copy();
    }
}
