package dev.oculifelis.gtspartan;

import com.gregtechceu.gtceu.api.material.material.stack.MaterialEntry;
import com.gregtechceu.gtceu.data.recipe.VanillaRecipeHelper;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import static com.gregtechceu.gtceu.api.tag.TagPrefix.*;

public final class WeaponRecipes {
    /** Puts each weapon recipe into a recipe JSON map unless that id is already there. */
    public static void addMissing(java.util.Map<net.minecraft.resources.ResourceLocation, com.google.gson.JsonElement> recipes) {
        collect(new RecipeOutput() {
            @Override public net.minecraft.advancements.Advancement.Builder advancement() {
                return net.minecraft.advancements.Advancement.Builder.recipeAdvancement();
            }
            @Override public void accept(net.minecraft.resources.ResourceLocation id, net.minecraft.world.item.crafting.Recipe<?> recipe,
                                         @org.jetbrains.annotations.Nullable net.minecraft.advancements.AdvancementHolder advancement,
                                         net.neoforged.neoforge.common.conditions.ICondition... conditions) {
                if (recipes.containsKey(id)) return;
                net.minecraft.world.item.crafting.Recipe.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, recipe)
                        .resultOrPartial(e -> com.mojang.logging.LogUtils.getLogger().warn("GT Spartan could not write recipe {}: {}", id, e))
                        .ifPresent(json -> recipes.put(id, json));
            }
        });
    }

    public static void collect(RecipeOutput provider) {
        GTSpartan.weapons().forEach((id, weapon) -> {
            var recipe = new ArrayList<Object>();
            recipe.add(weapon.kind().recipe());
            recipe.add('P'); recipe.add(new MaterialEntry(plate, weapon.material()));
            recipe.add('R'); recipe.add(new MaterialEntry(rod, weapon.material()));
            if (String.join("", weapon.kind().recipe()).contains("S")) {
                recipe.add('S'); recipe.add(Items.STRING);
            }
            VanillaRecipeHelper.addShapedRecipe(provider, GTSpartan.recipeId(weapon), new ItemStack(weapon.item()), recipe.toArray());
        });
    }
}
