package dev.oculifelis.gtspartan.smoke;

import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.xiyu.spartanweaponryunofficial.entity.projectile.BoltEntity;
import org.xiyu.spartanweaponryunofficial.entity.projectile.BoomerangEntity;
import org.xiyu.spartanweaponryunofficial.entity.projectile.ThrowingWeaponEntity;
import org.xiyu.spartanweaponryunofficial.item.HeavyCrossbowItem;

/**
 * Dev-only play check on the integrated server, in survival: a steel longsword hits a zombie and takes durability,
 * a javelin is thrown, lands and is picked up again, a boomerang flies out and comes back, a longbow and a heavy
 * crossbow fire. Items are used through the server game mode and held for real ticks, like a player holding the
 * button; the client keeps a screen open meanwhile so it never sends its own release.
 */
final class PlayCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private enum Step { SETUP, MELEE, JAVELIN, JAVELIN_FLY, JAVELIN_PICKUP, BOOMERANG, BOOMERANG_FLY, LONGBOW, CROSSBOW_LOAD, CROSSBOW_FIRE, DONE }

    static volatile boolean started, done;
    static volatile int fails;
    private static Step step = Step.SETUP;
    private static int t;
    private static Zombie zombie;
    private static Entity projectile;
    private static Vec3 lastPos;
    private static int still, damageBefore, countBefore;
    private static boolean returned;

    static void start() { started = true; }

    private static void pass(String what) { LOG.info("GTSMOKE PASS play {}", what); }
    private static void fail(String what) { fails++; LOG.info("GTSMOKE FAIL play {}", what); }

    private static Item gt(String path) { return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("gtceu", path)); }
    private static Item spartan(String path) { return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("spartan_weaponry_unofficial", path)); }

    static void tick(ServerTickEvent.Post e) {
        if (!started || done) return;
        MinecraftServer server = e.getServer();
        if (server.getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
        try {
            run(server, sp);
        } catch (Throwable th) {
            LOG.error("GTSMOKE play step {} threw", step, th);
            fail(step + " threw " + th);
            done = true;
        }
    }

    private static void next(Step s) { step = s; t = 0; }

    private static void face(ServerPlayer sp, float yaw, float pitch) {
        sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), yaw, pitch);
        sp.setYRot(yaw);
        sp.setXRot(pitch);
        sp.setYHeadRot(yaw);
    }

    private static void hold(ServerPlayer sp, Item item, ItemStack... extra) {
        sp.getInventory().clearContent();
        sp.getInventory().selected = 0;
        sp.getInventory().setItem(0, new ItemStack(item));
        for (int i = 0; i < extra.length; i++) sp.getInventory().setItem(1 + i, extra[i]);
        sp.inventoryMenu.broadcastChanges();
    }

    private static int count(ServerPlayer sp, Item item) {
        int n = 0;
        for (ItemStack s : sp.getInventory().items) if (s.is(item)) n += s.getCount();
        return n;
    }

    private static <T extends Entity> T find(ServerPlayer sp, Class<T> type, Predicate<T> filter) {
        List<T> found = sp.serverLevel().getEntitiesOfClass(type, sp.getBoundingBox().inflate(96), filter);
        return found.isEmpty() ? null : found.get(0);
    }

    private static void use(ServerPlayer sp) {
        ItemStack stack = sp.getMainHandItem();
        var result = sp.gameMode.useItem(sp, sp.serverLevel(), stack, InteractionHand.MAIN_HAND);
        LOG.info("GTSMOKE play use {} -> {} (using {})", BuiltInRegistries.ITEM.getKey(stack.getItem()), result, sp.isUsingItem());
    }

    private static void run(MinecraftServer server, ServerPlayer sp) {
        ServerLevel level = sp.serverLevel();
        t++;
        switch (step) {
            case SETUP -> {
                if (t == 1) {
                    server.setDifficulty(Difficulty.EASY, true);
                    sp.setGameMode(GameType.SURVIVAL);
                    sp.getAbilities().invulnerable = true;
                    sp.onUpdateAbilities();
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0);
                    sp.connection.teleport(0.5, y, 0.5, 0f, 0f);
                    hold(sp, gt("steel_longsword"));
                    LOG.info("GTSMOKE play setup: survival, standing at y {}", y);
                }
                if (t > 20) next(Step.MELEE);
            }
            case MELEE -> {
                if (t == 1) {
                    face(sp, 0f, 0f);
                    zombie = EntityType.ZOMBIE.create(level);
                    zombie.moveTo(sp.getX(), sp.getY(), sp.getZ() + 2.0, 180f, 0f);
                    zombie.setNoAi(true);
                    zombie.setPersistenceRequired();
                    zombie.finalizeSpawn(level, level.getCurrentDifficultyAt(zombie.blockPosition()), MobSpawnType.COMMAND, null);
                    zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, ItemStack.EMPTY);
                    level.addFreshEntity(zombie);
                }
                if (t == 40) {
                    ItemStack sword = sp.getMainHandItem();
                    float hp = zombie.getHealth();
                    int dmg = sword.getDamageValue();
                    sp.attack(zombie);
                    ItemStack after = sp.getMainHandItem();
                    float hpAfter = zombie.isAlive() ? zombie.getHealth() : 0f;
                    LOG.info("GTSMOKE play melee: zombie {} -> {} hp, sword damage {} -> {} of {} ({} attack strength)",
                            hp, hpAfter, dmg, after.getDamageValue(), after.getMaxDamage(), sp.getAttackStrengthScale(0.5f));
                    if (hpAfter < hp && after.is(gt("steel_longsword")) && after.getDamageValue() > dmg)
                        pass("steel longsword hit the zombie for " + (hp - hpAfter) + " and took " + (after.getDamageValue() - dmg) + " durability");
                    else fail("melee: hp " + hp + " -> " + hpAfter + ", durability " + dmg + " -> " + after.getDamageValue());
                    zombie.discard();
                    next(Step.JAVELIN);
                }
            }
            case JAVELIN -> {
                if (t == 1) { hold(sp, gt("steel_javelin")); face(sp, -90f, 15f); }
                if (t == 5) {
                    countBefore = count(sp, gt("steel_javelin"));
                    damageBefore = sp.getMainHandItem().getDamageValue();
                    use(sp);
                }
                if (t == 35) {
                    sp.releaseUsingItem();
                    projectile = find(sp, ThrowingWeaponEntity.class, p -> p.getOwner() == sp);
                    LOG.info("GTSMOKE play javelin released: entity {}, hand now {} x{}", projectile == null ? "none" : projectile.getClass().getSimpleName(),
                            BuiltInRegistries.ITEM.getKey(sp.getMainHandItem().getItem()), sp.getMainHandItem().getCount());
                    if (projectile == null) { fail("javelin: nothing thrown"); next(Step.BOOMERANG); }
                    else { lastPos = projectile.position(); still = 0; next(Step.JAVELIN_FLY); }
                }
            }
            case JAVELIN_FLY -> {
                Vec3 pos = projectile.position();
                still = pos.distanceToSqr(lastPos) < 1.0E-4 ? still + 1 : 0;
                lastPos = pos;
                if (projectile.isRemoved()) { fail("javelin vanished in flight (" + projectile.getRemovalReason() + " at " + pos + ", " + String.format("%.1f", pos.distanceTo(sp.position())) + " blocks out, held " + count(sp, gt("steel_javelin")) + " vs " + countBefore + " before)"); next(Step.BOOMERANG); }
                else if (still >= 10) {
                    double dist = pos.distanceTo(sp.position());
                    LOG.info("GTSMOKE play javelin landed {} blocks away at {}", String.format("%.1f", dist), pos);
                    if (dist > 2) pass("javelin flew " + String.format("%.1f", dist) + " blocks and stuck");
                    else fail("javelin only went " + dist + " blocks");
                    sp.connection.teleport(pos.x, pos.y, pos.z, sp.getYRot(), sp.getXRot());
                    next(Step.JAVELIN_PICKUP);
                } else if (t > 200) { fail("javelin never landed"); next(Step.BOOMERANG); }
            }
            case JAVELIN_PICKUP -> {
                if (projectile.isRemoved() || t > 60) {
                    int now = count(sp, gt("steel_javelin"));
                    LOG.info("GTSMOKE play javelin pickup: entity removed {}, javelins {} -> {}", projectile.isRemoved(), countBefore, now);
                    if (projectile.isRemoved() && now >= countBefore) pass("javelin picked up again");
                    else fail("javelin pickup: removed " + projectile.isRemoved() + ", count " + countBefore + " -> " + now);
                    sp.connection.teleport(0.5, sp.getY(), 0.5, 0f, 0f);
                    next(Step.BOOMERANG);
                }
            }
            case BOOMERANG -> {
                if (t == 1) { hold(sp, gt("steel_boomerang")); face(sp, -90f, -5f); }
                if (t == 5) use(sp);
                if (t == 35) {
                    sp.releaseUsingItem();
                    projectile = find(sp, BoomerangEntity.class, p -> p.getOwner() == sp);
                    LOG.info("GTSMOKE play boomerang released: entity {}, hand now {}", projectile == null ? "none" : "BoomerangEntity",
                            BuiltInRegistries.ITEM.getKey(sp.getMainHandItem().getItem()));
                    if (projectile == null) { fail("boomerang: nothing thrown"); next(Step.LONGBOW); }
                    else { returned = false; lastPos = projectile.position(); next(Step.BOOMERANG_FLY); }
                }
            }
            case BOOMERANG_FLY -> {
                if (!projectile.isRemoved()) {
                    if (((ThrowingWeaponEntity) projectile).isReturning() && !returned) {
                        returned = true;
                        LOG.info("GTSMOKE play boomerang turned back {} blocks out after {} ticks",
                                String.format("%.1f", projectile.position().distanceTo(sp.position())), t);
                    }
                }
                if (projectile.isRemoved() || t > 300) {
                    int now = count(sp, gt("steel_boomerang"));
                    LOG.info("GTSMOKE play boomerang: removed {}, turned back {}, boomerangs in inventory {}, after {} ticks", projectile.isRemoved(), returned, now, t);
                    if (projectile.isRemoved() && returned && now == 1) pass("boomerang flew out, turned back and came back to hand");
                    else fail("boomerang: removed " + projectile.isRemoved() + ", turned " + returned + ", back " + now);
                    next(Step.LONGBOW);
                }
            }
            case LONGBOW -> {
                if (t == 1) { hold(sp, gt("steel_longbow"), new ItemStack(net.minecraft.world.item.Items.ARROW, 16)); face(sp, -90f, -5f); }
                if (t == 5) { damageBefore = sp.getMainHandItem().getDamageValue(); use(sp); }
                if (t == 45) {
                    sp.releaseUsingItem();
                    AbstractArrow arrow = find(sp, AbstractArrow.class, a -> a.getOwner() == sp && !(a instanceof ThrowingWeaponEntity) && !(a instanceof BoltEntity));
                    int arrows = count(sp, net.minecraft.world.item.Items.ARROW);
                    ItemStack bow = sp.getMainHandItem();
                    LOG.info("GTSMOKE play longbow: arrow {} speed {}, arrows 16 -> {}, bow damage {} -> {} of {}", arrow == null ? "none" : arrow.getType(),
                            arrow == null ? 0 : String.format("%.2f", arrow.getDeltaMovement().length()), arrows, damageBefore, bow.getDamageValue(), bow.getMaxDamage());
                    if (arrow != null && arrows == 15 && bow.getDamageValue() > damageBefore) pass("steel longbow fired an arrow and took durability");
                    else fail("longbow: arrow " + arrow + ", arrows " + arrows + ", damage " + damageBefore + " -> " + bow.getDamageValue());
                    if (arrow != null) arrow.discard();
                    next(Step.CROSSBOW_LOAD);
                }
            }
            case CROSSBOW_LOAD -> {
                if (t == 1) { hold(sp, gt("steel_heavy_crossbow"), new ItemStack(spartan("bolt"), 16)); face(sp, -90f, -5f); }
                if (t == 5) { damageBefore = sp.getMainHandItem().getDamageValue(); use(sp); }
                if (t > 5 && sp.getMainHandItem().getItem() instanceof HeavyCrossbowItem crossbow) {
                    int needed = crossbow.getFullLoadTicks(sp.getMainHandItem(), level);
                    if (t == 5 + needed + 10) {
                        sp.releaseUsingItem();
                        boolean loaded = crossbow.isLoaded(sp.getMainHandItem());
                        LOG.info("GTSMOKE play heavy crossbow: {} load ticks, loaded {}, bolts left {}", needed, loaded, count(sp, spartan("bolt")));
                        if (!loaded) { fail("heavy crossbow did not load"); next(Step.DONE); }
                        else next(Step.CROSSBOW_FIRE);
                    }
                }
                if (t > 400) { fail("heavy crossbow load timed out"); next(Step.DONE); }
            }
            case CROSSBOW_FIRE -> {
                if (t == 10) use(sp);
                if (t == 12) {
                    if (sp.isUsingItem()) sp.releaseUsingItem();
                    BoltEntity bolt = find(sp, BoltEntity.class, b -> b.getOwner() == sp);
                    ItemStack bow = sp.getMainHandItem();
                    LOG.info("GTSMOKE play heavy crossbow fired: bolt {} speed {}, damage {} -> {} of {}", bolt == null ? "none" : bolt.getType(),
                            bolt == null ? 0 : String.format("%.2f", bolt.getDeltaMovement().length()), damageBefore, bow.getDamageValue(), bow.getMaxDamage());
                    if (bolt != null && bow.getDamageValue() > damageBefore) pass("steel heavy crossbow loaded, fired a bolt and took durability");
                    else fail("heavy crossbow fire: bolt " + bolt + ", damage " + damageBefore + " -> " + bow.getDamageValue());
                    next(Step.DONE);
                }
            }
            case DONE -> {
                sp.getInventory().clearContent();
                sp.setGameMode(GameType.CREATIVE);
                server.setDifficulty(Difficulty.PEACEFUL, true);
                LOG.info("GTSMOKE play finished with {} fail lines", fails);
                done = true;
            }
        }
    }
}
