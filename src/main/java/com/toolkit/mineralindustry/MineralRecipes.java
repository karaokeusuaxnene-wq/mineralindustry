package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.recipe.ArcSmeltingRecipe;
import com.toolkit.mineralindustry.recipe.PressingRecipe;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MineralRecipes {
    public static final DeferredRegister<RecipeType<?>> TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, MineralIndustryMod.MODID);
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, MineralIndustryMod.MODID);

    public static final DeferredHolder<RecipeType<?>, RecipeType<ArcSmeltingRecipe>> ARC_SMELTING =
            TYPES.register("arc_smelting", () -> new RecipeType<ArcSmeltingRecipe>() {
            });
    public static final DeferredHolder<RecipeType<?>, RecipeType<PressingRecipe>> PRESSING =
            TYPES.register("pressing", () -> new RecipeType<PressingRecipe>() {
            });

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<ArcSmeltingRecipe>> ARC_SMELTING_SERIALIZER =
            SERIALIZERS.register("arc_smelting", ArcSmeltingRecipe.Serializer::new);
    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<PressingRecipe>> PRESSING_SERIALIZER =
            SERIALIZERS.register("pressing", PressingRecipe.Serializer::new);

    private MineralRecipes() {
    }
}
