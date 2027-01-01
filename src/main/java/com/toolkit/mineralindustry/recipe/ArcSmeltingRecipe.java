package com.toolkit.mineralindustry.recipe;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.toolkit.mineralindustry.MineralRecipes;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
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

/** 电弧冶炼炉配方：{ ingredient, fluid, amount, ticks, eu_per_tick }。 */
public class ArcSmeltingRecipe implements Recipe<SingleRecipeInput> {
    private final Ingredient ingredient;
    private final Fluid fluid;
    private final int amount;
    private final int ticks;
    private final int euPerTick;

    public ArcSmeltingRecipe(Ingredient ingredient, Fluid fluid, int amount, int ticks, int euPerTick) {
        this.ingredient = ingredient;
        this.fluid = fluid;
        this.amount = amount;
        this.ticks = ticks;
        this.euPerTick = euPerTick;
    }

    public Ingredient ingredient() {
        return ingredient;
    }

    public Fluid fluid() {
        return fluid;
    }

    public int amount() {
        return amount;
    }

    public int ticks() {
        return ticks;
    }

    public int euPerTick() {
        return euPerTick;
    }

    @Override
    public boolean matches(SingleRecipeInput input, Level level) {
        return ingredient.test(input.item());
    }

    @Override
    public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<? extends Recipe<SingleRecipeInput>> getSerializer() {
        return MineralRecipes.ARC_SMELTING_SERIALIZER.get();
    }

    @Override
    public RecipeType<? extends Recipe<SingleRecipeInput>> getType() {
        return MineralRecipes.ARC_SMELTING.get();
    }

    @Override
    public PlacementInfo placementInfo() {
        return PlacementInfo.NOT_PLACEABLE;
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return RecipeBookCategories.CRAFTING_MISC;
    }

    public static class Serializer implements RecipeSerializer<ArcSmeltingRecipe> {
        public static final MapCodec<ArcSmeltingRecipe> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
                Ingredient.CODEC.fieldOf("ingredient").forGetter(ArcSmeltingRecipe::ingredient),
                BuiltInRegistries.FLUID.byNameCodec().fieldOf("fluid").forGetter(ArcSmeltingRecipe::fluid),
                com.mojang.serialization.Codec.INT.fieldOf("amount").forGetter(ArcSmeltingRecipe::amount),
                com.mojang.serialization.Codec.INT.fieldOf("ticks").forGetter(ArcSmeltingRecipe::ticks),
                com.mojang.serialization.Codec.INT.fieldOf("eu_per_tick").forGetter(ArcSmeltingRecipe::euPerTick)
        ).apply(inst, ArcSmeltingRecipe::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, ArcSmeltingRecipe> STREAM_CODEC = StreamCodec.of(
                (buf, recipe) -> {
                    Ingredient.CONTENTS_STREAM_CODEC.encode(buf, recipe.ingredient);
                    ByteBufCodecs.registry(net.minecraft.core.registries.Registries.FLUID).encode(buf, recipe.fluid);
                    buf.writeVarInt(recipe.amount);
                    buf.writeVarInt(recipe.ticks);
                    buf.writeVarInt(recipe.euPerTick);
                },
                buf -> new ArcSmeltingRecipe(
                        Ingredient.CONTENTS_STREAM_CODEC.decode(buf),
                        ByteBufCodecs.registry(net.minecraft.core.registries.Registries.FLUID).decode(buf),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));

        @Override
        public MapCodec<ArcSmeltingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, ArcSmeltingRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
