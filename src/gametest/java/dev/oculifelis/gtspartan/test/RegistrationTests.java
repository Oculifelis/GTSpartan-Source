package dev.oculifelis.gtspartan.test;

import dev.oculifelis.gtspartan.GTSpartan;
import dev.oculifelis.gtspartan.WeaponKind;
import com.gregtechceu.gtceu.api.GTCEuAPI;
import com.gregtechceu.gtceu.api.item.IGTTool;
import com.gregtechceu.gtceu.api.material.material.properties.PropertyKey;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.ArrayList;

@Mod("gt_spartan_test")
@GameTestHolder("gt_spartan_test")
@PrefixGameTestTemplate(false)
public final class RegistrationTests {
    private static final String SPARTAN = "spartan_weaponry_unofficial";

    private static ResourceLocation gt(String path) { return ResourceLocation.fromNamespaceAndPath("gtceu", path); }

    @GameTest(template = "empty") public static void representativeMetals(GameTestHelper helper) {
        for (String material : new String[]{"iron", "steel", "titanium"}) {
            for (var kind : GTSpartan.enabledKinds()) {
                var id = gt(kind.path(material));
                var item = BuiltInRegistries.ITEM.get(id);
                helper.assertTrue(item != Items.AIR, "Missing " + id);
                helper.assertTrue(GTSpartan.weapons().containsKey(id), "Missing metadata " + id);
                // registered by GregTech's tool generator, as a GregTech tool of our type and Spartan's class
                helper.assertTrue(item instanceof IGTTool tool && tool.getToolType() == GTSpartan.type(kind)
                        && tool.getMaterial().getName().equals(material), "Not a GregTech tool " + id);
                helper.assertTrue(item.getClass().getSuperclass().getName().startsWith("org.xiyu.spartanweaponryunofficial.item."),
                        "Not a Spartan weapon " + id);
                helper.assertTrue(item.builtInRegistryHolder().is(TagKey.create(Registries.ITEM,
                        ResourceLocation.fromNamespaceAndPath(SPARTAN, "weapons/" + kind.tag))), "Not in Spartan's tag " + id);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty") public static void allEligibleMetals(GameTestHelper helper) {
        long metals = GTCEuAPI.materialManager.stream().filter(GTSpartan::eligible).count();
        helper.assertTrue(metals > 3, "Material registry did not initialize");
        helper.assertTrue(GTSpartan.weapons().size() == metals * GTSpartan.enabledKinds().size(),
                "Incomplete weapon set: " + GTSpartan.weapons().size() + " for " + metals + " metals");
        // the registered metals and their colours, for the page's weapon sheet
        var list = new StringBuilder("{");
        GTSpartan.weapons().values().stream().map(GTSpartan.Weapon::material).distinct().forEach(m -> list
                .append(list.length() > 1 ? "," : "").append("\n \"").append(m.getName()).append("\": ")
                .append(m.getMaterialRGB() & 0xffffff));
        try { java.nio.file.Files.writeString(java.nio.file.Path.of("gt_spartan_metals.json"), list + "\n}\n"); }
        catch (java.io.IOException e) { helper.fail("Could not write metal list: " + e); }
        helper.assertTrue(!list.toString().contains("rubber") && !list.toString().contains("poly"),
                "Plastics or rubbers got weapons");
        GTSpartan.weapons().forEach((id, w) -> {
            helper.assertTrue(w.item().getMaxDamage(new ItemStack(w.item())) > 0, "No durability " + id);
            var recipeId = GTSpartan.id("shaped/" + GTSpartan.recipeId(w).getPath());
            var recipe = helper.getLevel().getRecipeManager().byKey(recipeId);
            helper.assertTrue(recipe.isPresent(), "No GT recipe " + recipeId);
            recipe.get().value().getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).forEach(ingredient ->
                    helper.assertTrue(ingredient.getItems().length > 0, "Unavailable ingredient " + id));
        });
        helper.succeed();
    }

    /** Fills a 3x3 grid from a shaped recipe's first choices, the way a player would lay it out. */
    private static CraftingInput grid(GameTestHelper helper, ShapedRecipe recipe) {
        var items = new ArrayList<ItemStack>();
        for (int i = 0; i < 9; i++) items.add(ItemStack.EMPTY);
        for (int row = 0; row < recipe.getHeight(); row++) for (int col = 0; col < recipe.getWidth(); col++) {
            var ingredient = recipe.getIngredients().get(row * recipe.getWidth() + col);
            if (ingredient.isEmpty()) continue;
            var choices = ingredient.getItems();
            helper.assertTrue(choices.length > 0, "Unavailable recipe ingredient");
            items.set(row * 3 + col, choices[0].copy());
        }
        return CraftingInput.of(3, 3, items);
    }

    @GameTest(template = "empty") public static void everyKindCraftsFromSteel(GameTestHelper helper) {
        for (var kind : WeaponKind.values()) {
            var id = gt(kind.path("steel"));
            var recipeId = GTSpartan.id("shaped/gtceu/steel_" + kind.id);
            var holder = helper.getLevel().getRecipeManager().byKey(recipeId);
            helper.assertTrue(holder.isPresent(), "No recipe " + recipeId);
            helper.assertTrue(holder.get().value() instanceof ShapedRecipe, "Not shaped " + recipeId);
            var recipe = (ShapedRecipe) holder.get().value();
            var input = grid(helper, recipe);
            helper.assertTrue(recipe.matches(input, helper.getLevel()), "Recipe does not match its parts " + recipeId);
            helper.assertTrue(recipe.assemble(input, helper.getLevel().registryAccess()).is(BuiltInRegistries.ITEM.get(id)),
                    "Wrong crafted weapon " + recipeId);
        }
        helper.succeed();
    }

    @GameTest(template = "empty") public static void hammerAndFileSurviveCrafting(GameTestHelper helper) {
        var id = gt("steel_longsword");
        var recipe = (CraftingRecipe) helper.getLevel().getRecipeManager()
                .byKey(GTSpartan.id("shaped/gtceu/steel_longsword")).orElseThrow().value();
        var input = grid(helper, (ShapedRecipe) recipe);
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "Steel recipe does not match its parts");
        var output = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(output.is(BuiltInRegistries.ITEM.get(id)), "Wrong crafted weapon");
        NonNullList<ItemStack> remaining = recipe.getRemainingItems(input);
        for (int slot : new int[]{0, 2}) {
            helper.assertTrue(!remaining.get(slot).isEmpty(), "Crafting consumed a hammer or file");
            helper.assertTrue(remaining.get(slot).is(input.getItem(slot).getItem()), "Wrong tool remainder");
            helper.assertTrue(remaining.get(slot).getDamageValue() > input.getItem(slot).getDamageValue(), "Tool was not damaged");
        }
        helper.succeed();
    }

    /** GregTech's tool side: interface, tier, durability that shows as a bar, and Spartan's own attack stats. */
    @GameTest(template = "empty") public static void gregTechToolParts(GameTestHelper helper) {
        GTSpartan.weapons().forEach((id, w) -> {
            Item item = w.item();
            helper.assertTrue(item instanceof IGTTool, "Not IGTTool " + id);
            var tool = (IGTTool) item;
            helper.assertTrue(tool.getTier() != null && tool.getToolStats() != null, "No tier or tool stats " + id);
            var stack = new ItemStack(item);
            // GregTech makes some materials' tools unbreakable (neutronium); those have no bar, like GT's own tools
            if (w.material().getProperty(PropertyKey.TOOL).isUnbreakable()) {
                helper.assertTrue(!stack.isDamageableItem(), "Unbreakable material's weapon takes damage " + id);
                return;
            }
            helper.assertTrue(stack.isDamageableItem(), "Not damageable " + id);
            stack.setDamageValue(stack.getMaxDamage() / 2);
            helper.assertTrue(stack.isBarVisible() && stack.getBarWidth() < 13, "No durability bar " + id);
        });
        // melee weapons keep Spartan's damage (base + material), not GregTech's tool damage
        var sword = new ItemStack(BuiltInRegistries.ITEM.get(gt("steel_longsword")));
        double[] damage = {0};
        sword.getAttributeModifiers().forEach(EquipmentSlotGroup.MAINHAND, (attribute, modifier) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE)) damage[0] += modifier.amount();
        });
        helper.assertTrue(damage[0] > 0, "Steel longsword has no attack damage");
        helper.assertTrue(sword.getComponents().has(DataComponents.MAX_DAMAGE), "No max damage component");
        helper.succeed();
    }
}
