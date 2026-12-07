package dev.oculifelis.gtspartan.smoke;

import com.gregtechceu.gtceu.api.item.IGTTool;
import com.gregtechceu.gtceu.api.material.material.properties.PropertyKey;
import com.mojang.logging.LogUtils;
import dev.oculifelis.gtspartan.GTSpartan;
import java.io.File;
import java.io.FileReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.fml.ModList;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Dev-only client check. Inert unless the hiddentest kit armed it (passive mode). Makes a world, checks that every
 * weapon has a real model with real textures, a finished name and GregTech's durability bar, runs the GameTests on
 * the integrated server and logs GTSMOKE lines. The kit keeps the window hidden, muted and off the mouse.
 */
@Mod("gt_spartan_smoke")
public final class SpartanSmoke {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String WORLD = "gtsmoke";
    private static final int GAMETESTS = 6;

    private enum Phase { JOIN, CHECK, EXPORT, GAMETEST, PLAY, KUBEJS, LINGER }

    private static boolean creating, finished;
    private static int fails, idle, wait;
    private static long startedAt;
    private static Phase phase = Phase.JOIN;
    private static final List<String> messages = new ArrayList<>();

    public SpartanSmoke() {
        if (!FMLEnvironment.dist.isClient()) return;
        File f = FMLPaths.GAMEDIR.get().resolve("hiddentest.properties").toFile();
        boolean armed = false;
        try {
            if (f.isFile()) {
                Properties p = new Properties();
                try (Reader r = new FileReader(f)) { p.load(r); }
                armed = Boolean.parseBoolean(p.getProperty("passive", "false"));
            }
        } catch (Exception e) {
            LOG.error("GTSMOKE cannot read {}", f, e);
        }
        if (!armed && !FMLPaths.GAMEDIR.get().resolve("gtsmoke.properties").toFile().isFile()) return;
        LOG.info("GTSMOKE armed");
        NeoForge.EVENT_BUS.addListener(SpartanSmoke::tick);
        NeoForge.EVENT_BUS.addListener(SpartanSmoke::renderGui);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> PlayCheck.tick(e));
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientChatReceivedEvent.System.class, e -> {
            String text = e.getMessage().getString();
            messages.add(text);
            LOG.info("GTSMOKE message: {}", text);
        });
    }

    private static void tick(ClientTickEvent.Post e) {
        if (finished) return;
        Minecraft mc = Minecraft.getInstance();
        mc.mouseHandler.releaseMouse();
        try {
            step(mc);
        } catch (Throwable t) {
            LOG.error("GTSMOKE step failed", t);
            fail("step threw " + t);
            result(mc);
        }
    }

    private static void fail(String what) { fails++; LOG.info("GTSMOKE FAIL {}", what); }
    private static void pass(String what) { LOG.info("GTSMOKE PASS {}", what); }

    private static void step(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            if (!creating && mc.screen != null && !(mc.screen instanceof TitleScreen) && mc.getOverlay() == null && ++idle > 200) {
                mc.setScreen(new TitleScreen());
                idle = 0;
            }
            if (!creating && mc.screen instanceof TitleScreen title && mc.getOverlay() == null) {
                creating = true;
                startedAt = System.nanoTime();
                mc.options.pauseOnLostFocus = false;
                mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
                mc.options.framerateLimit().set(30);
                mc.options.renderDistance().set(4);
                mc.options.simulationDistance().set(5);
                deleteOldWorld(mc);
                LevelSettings s = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
                LOG.info("GTSMOKE creating world {}", WORLD);
                mc.createWorldOpenFlows().createFreshLevel(WORLD, s, new WorldOptions(20261113L, false, false),
                        ra -> ra.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), title);
            }
            return;
        }
        if (System.nanoTime() - startedAt > 12L * 60L * 1_000_000_000L) {
            fail("overall timeout");
            result(mc);
            return;
        }
        wait++;
        switch (phase) {
            case JOIN -> {
                if (wait == 1) LOG.info("GTSMOKE joined world");
                if (wait > 100) { phase = Phase.CHECK; wait = 0; }
            }
            case CHECK -> { checkWeapons(mc); phase = Phase.EXPORT; wait = 0; }
            case EXPORT -> export(mc);
            case GAMETEST -> gametest(mc);
            case PLAY -> play(mc);
            case KUBEJS -> { kubejs(mc); phase = Phase.LINGER; wait = 0; }
            // the kit's own checks run up to about tick 300 in-world; stay until they are done
            case LINGER -> { if (wait > 200) result(mc); }
        }
    }

    private static boolean missing(BakedModel model) {
        return model == null || model == Minecraft.getInstance().getModelManager().getMissingModel();
    }

    private static boolean missingSprite(BakedModel model, RandomSource random) {
        if (model.getParticleIcon().contents().name().equals(MissingTextureAtlasSprite.getLocation())) return true;
        for (Direction side : new Direction[]{null, Direction.NORTH, Direction.SOUTH}) {
            for (var quad : model.getQuads(null, side, random)) {
                if (quad.getSprite().contents().name().equals(MissingTextureAtlasSprite.getLocation())) return true;
            }
        }
        return false;
    }

    private static BakedModel overrideModel(Object override) {
        try {
            var field = override.getClass().getDeclaredField("model");
            field.setAccessible(true);
            return (BakedModel) field.get(override);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every weapon: its item model, override models and their textures, its finished name, GregTech's bar. */
    private static void checkWeapons(Minecraft mc) {
        var random = RandomSource.create(1);
        int models = 0, overrides = 0, unbreakable = 0, badModel = 0, badTexture = 0, badName = 0, badBar = 0;
        for (var entry : GTSpartan.weapons().entrySet()) {
            var id = entry.getKey();
            var stack = new ItemStack(entry.getValue().item());
            BakedModel model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
            models++;
            if (missing(model)) { badModel++; LOG.info("GTSMOKE missing model {}", id); continue; }
            if (missingSprite(model, random)) { badTexture++; LOG.info("GTSMOKE missing texture {}", id); }
            for (var override : model.getOverrides().getOverrides()) {
                overrides++;
                BakedModel overrideModel = overrideModel(override);
                if (missing(overrideModel)) { badModel++; LOG.info("GTSMOKE missing override model {}", id); }
                else if (missingSprite(overrideModel, random)) { badTexture++; LOG.info("GTSMOKE missing override texture {}", id); }
            }
            String name = stack.getHoverName().getString();
            if (name.contains("item.") || name.contains("material.") || name.contains("custom_") || name.contains("gtceu.")) {
                badName++;
                LOG.info("GTSMOKE raw name {} -> {}", id, name);
            }
            if (!I18n.exists(entry.getValue().material().getUnlocalizedName())) {
                badName++;
                LOG.info("GTSMOKE no material name {} ({})", id, entry.getValue().material().getUnlocalizedName());
            }
            if (entry.getValue().material().getProperty(PropertyKey.TOOL).isUnbreakable()) { unbreakable++; continue; }
            stack.setDamageValue(stack.getMaxDamage() / 2);
            if (!(stack.getItem() instanceof IGTTool) || !stack.isBarVisible()) { badBar++; LOG.info("GTSMOKE no bar {}", id); }
        }
        LOG.info("GTSMOKE checked {} weapons ({} unbreakable, no bar), {} override models: {} missing models, {} missing textures, {} raw names, {} without bar",
                models, unbreakable, overrides, badModel, badTexture, badName, badBar);
        if (models == 0) fail("no weapons registered");
        if (badModel + badTexture + badName + badBar == 0 && models > 0) pass("all " + models + " weapons have models, textures, names and a bar");
        else fail("weapon check: " + badModel + " models, " + badTexture + " textures, " + badName + " names, " + badBar + " bars");
        var sample = new ItemStack(GTSpartan.weapons().values().iterator().next().item());
        LOG.info("GTSMOKE sample name {}", sample.getHoverName().getString());
    }

    /** Runs every gt_spartan_test GameTest on the integrated server and reads the pass/fail chat lines. */
    private static void gametest(Minecraft mc) {
        if (wait == 1) {
            messages.clear();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
                LOG.info("GTSMOKE GAMETEST running: test runall");
                server.getCommands().performPrefixedCommand(sp.createCommandSourceStack().withPermission(4), "test runall");
            });
        }
        long passed = messages.stream().filter(m -> m.contains(" passed!")).count();
        long failed = messages.stream().filter(m -> m.contains(" failed!")).count();
        if (passed + failed >= GAMETESTS || wait > 2400) {
            for (String m : messages) if (m.contains(" passed!") || m.contains(" failed!") || m.contains("Exception") || m.contains("failed"))
                LOG.info("GTSMOKE GAMETEST line: {}", m);
            if (passed == GAMETESTS && failed == 0) pass("gametests " + passed + "/" + GAMETESTS + " passed");
            else fail("gametests passed " + passed + " failed " + failed + " of " + GAMETESTS);
            phase = Phase.PLAY;
            wait = 0;
        }
    }

    // ---- export: each longsword's texture file and the in-game GUI render, for the comparison sheet ----

    private static final TreeMap<String, ItemStack> longswords = new TreeMap<>();
    private static volatile int exportState; // 0 idle, 1 render next frame, 2 done

    private static void export(Minecraft mc) {
        if (wait == 1) {
            Path dir = FMLPaths.GAMEDIR.get().resolve("gtsmoke_export");
            longswords.clear();
            for (var entry : GTSpartan.weapons().entrySet()) {
                String path = entry.getKey().getPath();
                if (path.endsWith("_longsword")) longswords.put(path.substring(0, path.length() - "_longsword".length()), new ItemStack(entry.getValue().item()));
            }
            int raw = 0;
            try {
                Files.createDirectories(dir.resolve("raw"));
                Files.createDirectories(dir.resolve("render"));
                for (String metal : longswords.keySet()) {
                    var id = ResourceLocation.fromNamespaceAndPath("gt_spartan", "textures/item/gtceu/" + metal + "_longsword.png");
                    var res = mc.getResourceManager().getResource(id);
                    if (res.isEmpty()) { LOG.info("GTSMOKE export: no texture {}", id); continue; }
                    try (var in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                        img.writeToFile(dir.resolve("raw").resolve(metal + ".png"));
                        raw++;
                    }
                }
            } catch (Exception ex) {
                LOG.error("GTSMOKE export failed", ex);
            }
            LOG.info("GTSMOKE export: {} longswords, {} raw textures written, window {}x{} gui scale {}", longswords.size(), raw,
                    mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.getWindow().getGuiScale());
            exportState = 1;
        }
        if (exportState == 2 || wait > 200) {
            if (exportState != 2) fail("export: render frame never came");
            phase = Phase.GAMETEST;
            wait = 0;
        }
    }

    private static void renderGui(RenderGuiEvent.Post e) {
        if (exportState != 1) return;
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = e.getGuiGraphics();
        double gs = mc.getWindow().getGuiScale();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.pose().scale((float) (4.0 / gs), (float) (4.0 / gs), 1f);
        int cols = 6, rows = (longswords.size() + cols - 1) / cols;
        g.fill(0, 0, cols * 18 + 4, rows * 18 + 4, 0xFFFF00FF);
        int i = 0;
        for (ItemStack stack : longswords.values()) {
            g.renderItem(stack, 2 + (i % cols) * 18, 2 + (i / cols) * 18);
            i++;
        }
        g.pose().popPose();
        g.flush();
        Path dir = FMLPaths.GAMEDIR.get().resolve("gtsmoke_export").resolve("render");
        int written = 0;
        try (NativeImage shot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            i = 0;
            for (String metal : longswords.keySet()) {
                int x0 = 8 + (i % cols) * 72, y0 = 8 + (i / cols) * 72;
                try (NativeImage out = new NativeImage(64, 64, false)) {
                    for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) out.setPixelRGBA(x, y, shot.getPixelRGBA(x0 + x, y0 + y));
                    out.writeToFile(dir.resolve(metal + ".png"));
                    written++;
                }
                i++;
            }
            shot.writeToFile(dir.resolve("_frame.png"));
        } catch (Exception ex) {
            LOG.error("GTSMOKE export render failed", ex);
        }
        LOG.info("GTSMOKE export: {} rendered longswords written", written);
        if (written == longswords.size() && written > 0) pass("exported " + written + " longsword renders");
        else fail("export render wrote " + written + " of " + longswords.size());
        exportState = 2;
    }

    // ---- play: real use on the integrated server while a non-pausing screen keeps the client's hands off ----

    private static final class HoldScreen extends Screen {
        HoldScreen() { super(Component.literal("gtsmoke")); }
        @Override public boolean isPauseScreen() { return false; }
    }

    private static void play(Minecraft mc) {
        if (wait == 1) {
            mc.setScreen(new HoldScreen());
            mc.getSingleplayerServer().execute(PlayCheck::start);
        }
        if (PlayCheck.done || wait > 3000) {
            if (!PlayCheck.done) fail("play timed out");
            if (PlayCheck.fails > 0) fail("play had " + PlayCheck.fails + " fail lines");
            else if (PlayCheck.done) pass("play: melee, javelin, boomerang, longbow and heavy crossbow all worked");
            mc.setScreen(null);
            phase = Phase.KUBEJS;
            wait = 0;
        }
    }

    // ---- KubeJS: the test script in kubejs/server_scripts swaps the steel longsword recipe and tags the javelin ----

    private static void kubejs(Minecraft mc) {
        if (!ModList.get().isLoaded("kubejs")) { LOG.info("GTSMOKE kubejs not loaded, skipped"); return; }
        var server = mc.getSingleplayerServer();
        var rm = server.getRecipeManager();
        // the script overrides the aluminium longsword recipe under its own id; the steel one stays as shipped
        var overridden = rm.byKey(ResourceLocation.fromNamespaceAndPath("gt_spartan", "shaped/gtceu/aluminium_longsword"));
        boolean replaced = overridden.isPresent() && overridden.get().value().getIngredients().stream()
                .anyMatch(i -> i.test(new ItemStack(net.minecraft.world.item.Items.BLAZE_ROD)));
        boolean kept = rm.byKey(ResourceLocation.fromNamespaceAndPath("gt_spartan", "shaped/gtceu/steel_longsword")).isPresent();
        var javelin = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("gtceu", "steel_javelin"));
        boolean tagged = new ItemStack(javelin).is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("kubejs_test", "marker")));
        LOG.info("GTSMOKE kubejs: aluminium longsword recipe overridden {}, steel recipe kept {}, javelin tagged {}",
                replaced, kept, tagged);
        if (replaced && kept && tagged) pass("KUBEJS PASS: recipe replaced and tag added");
        else fail("kubejs: replaced " + replaced + ", kept " + kept + ", tagged " + tagged);
    }

    private static void result(Minecraft mc) {
        finished = true;
        LOG.info("GTSMOKE RESULT {} ({} fail lines)", fails == 0 ? "PASS" : "FAIL", fails);
        LOG.info("GTSMOKE done");
        mc.stop();
    }

    private static void deleteOldWorld(Minecraft mc) {
        LevelStorageSource source = mc.getLevelSource();
        if (!source.levelExists(WORLD)) return;
        try (LevelStorageSource.LevelStorageAccess access = source.createAccess(WORLD)) {
            access.deleteLevel();
        } catch (Exception e) {
            LOG.warn("GTSMOKE could not delete old world", e);
        }
    }
}
