package io.github.liangforstudy.zymbot.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.liangforstudy.zymbot.core.Bot;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Zymbot's own freecam (issue #9). The camera leaves the player and flies on the movement keys (Space
 * up, Shift down), turned by the mouse; the player stays put, so the bot and Baritone keep
 * control of it. Clicks go to the freecam, never to the player:
 * <ul>
 *   <li>left-click a block: Baritone walks the player there (breaking and placing as {@code goto} allows);</li>
 *   <li>left-click a container (chest, barrel, shulker...) or an entity with one (chest minecart, donkey):
 *       walk there and open it (Chest Tracker records it as usual);</li>
 *   <li>hold Ctrl over a block or an entity: what Chest Tracker last recorded there (contents, a
 *       villager's trades), if it's installed (read-only: Zymbot never writes to Chest Tracker);</li>
 *   <li>right-click: cancel the walk.</li>
 * </ul>
 * Toggled by the Freecam key (Options → Controls, unbound by default) or {@code /zbot freecam}.
 * The camera is only a position and a direction kept here (Meteor's way, issue #16): the game's camera
 * entity stays the player, and mixin.FreecamCameraMixin moves the view to these values each frame.
 * Nothing is added to the world, so nothing is sent for it. (0.2.4 used an invisible armor stand as the
 * camera entity; on 26.2 the view didn't follow its rotation, so the mouse seemed locked.)
 */
final class Freecam {
    private static final double SPEED = 1.0, REACH = 256;
    /** What Ctrl last showed, so holding it on one thing shows it once. */
    private static String peeked;

    private static boolean on;
    /** The camera's eye: this tick's and last tick's, to draw smoothly between ticks. */
    private static double x, y, z, xo, yo, zo;
    private static float yaw, pitch;
    private static Object levelFor;

    private Freecam() {}

    static boolean active() { return on; }

    static String toggle(Minecraft mc) {
        if (active()) {
            stop(mc);
            return "freecam off";
        }
        if (mc.player == null || mc.level == null) return "not in a world";
        Vec3 eye = mc.player.getEyePosition();
        x = eye.x;
        y = eye.y;
        z = eye.z;
        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
        syncOld();
        levelFor = mc.level;
        on = true;
        return "Freecam mode: click on a block to tell baritone to go there, right click to cancel";
    }

    static void stop(Minecraft mc) {
        on = false;
        levelFor = null;
    }

    /** The mouse turned: the camera turns instead of the player (mixin.FreecamTurnMixin). */
    static boolean turn(double dx, double dy) {
        if (!on) return false;
        yaw += (float) dx * 0.15f;                            // the same scale Entity.turn uses
        pitch = Math.max(-90f, Math.min(90f, pitch + (float) dy * 0.15f));
        return true;
    }

    private static void syncOld() {
        xo = x;
        yo = y;
        zo = z;
    }

    // Read by mixin.FreecamCameraMixin (through FreecamHooks) while the frame is drawn.
    static double x(float partial) { return xo + (x - xo) * partial; }
    static double y(float partial) { return yo + (y - yo) * partial; }
    static double z(float partial) { return zo + (z - zo) * partial; }
    static float yaw() { return yaw; }
    static float pitch() { return pitch; }

    /**
     * Start of the client tick, before the game reads the keys: take the human's movement keys and clicks
     * for the camera, so the player doesn't move, attack or use. Keys the bot is holding (not physically
     * pressed) are left alone.
     */
    static void beforeTick(Minecraft mc) {
        if (!on) return;
        if (mc.player == null || mc.level == null || mc.level != levelFor) {
            stop(mc);
            return;
        }
        syncOld();
        if (mc.screen != null) return;                      // chat, a chest: the camera holds still
        var o = mc.options;
        boolean fwd = take(mc, o.keyUp), back = take(mc, o.keyDown), left = take(mc, o.keyLeft), right = take(mc, o.keyRight);
        boolean up = take(mc, o.keyJump), down = take(mc, o.keyShift);
        take(mc, o.keySprint);                              // Ctrl is for looking (below), and the player mustn't sprint
        double speed = SPEED;
        double f = (fwd ? 1 : 0) - (back ? 1 : 0), s = (left ? 1 : 0) - (right ? 1 : 0), v = (up ? 1 : 0) - (down ? 1 : 0);
        if (f != 0 || s != 0 || v != 0) {
            double rad = Math.toRadians(yaw);
            double sin = Math.sin(rad), cos = Math.cos(rad);
            double len = Math.max(1, Math.sqrt(f * f + s * s));
            double dx = (-sin * f + cos * s) / len * speed, dz = (cos * f + sin * s) / len * speed;
            x += dx;
            y += v * speed;
            z += dz;
        }
        peek(mc);
        while (o.keyAttack.consumeClick()) leftClick(mc);
        while (o.keyUse.consumeClick()) rightClick(mc);
        if (physicallyDown(mc, o.keyAttack)) o.keyAttack.setDown(false);
        if (physicallyDown(mc, o.keyUse)) o.keyUse.setDown(false);
    }

    /** Whether the human holds this key; if so, it's the camera's, and the game doesn't see it. */
    private static boolean take(Minecraft mc, KeyMapping key) {
        if (!physicallyDown(mc, key)) return false;
        key.setDown(false);
        return true;
    }

    private static boolean physicallyDown(Minecraft mc, KeyMapping key) {
        //? if >=1.21.11 {
        /*InputConstants.Key bound = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(key);
        if (bound.getType() != InputConstants.Type.KEYSYM) return key.isDown();
        return InputConstants.isKeyDown(mc.getWindow(), bound.getValue());
        *///?} else {
        InputConstants.Key bound = net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.getBoundKeyOf(key);
        if (bound.getType() != InputConstants.Type.KEYSYM) return key.isDown();
        return InputConstants.isKeyDown(McCompat.window(mc), bound.getValue());
        //?}
    }

    // ------------------------------------------------------------------ clicks

    private record Hit(BlockPos block, Entity entity) {}

    /** What the camera looks at, up to {@link #REACH} blocks: the nearer of a block and an entity. */
    private static Optional<Hit> look(Minecraft mc) {
        Vec3 from = new Vec3(x, y, z);
        Vec3 to = from.add(Vec3.directionFromRotation(pitch, yaw).scale(REACH));
        BlockHitResult b = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        double best = b.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : b.getLocation().distanceToSqr(from);
        Entity nearest = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player) continue;
            var at = e.getBoundingBox().inflate(0.3).clip(from, to);
            if (at.isPresent() && at.get().distanceToSqr(from) < best) {
                best = at.get().distanceToSqr(from);
                nearest = e;
            }
        }
        if (nearest != null) return Optional.of(new Hit(null, nearest));
        if (b.getType() == HitResult.Type.MISS) return Optional.empty();
        return Optional.of(new Hit(b.getBlockPos(), null));
    }

    /**
     * Hold Ctrl: what Chest Tracker last recorded for the block or entity the camera looks at (contents,
     * a villager's trades), once per thing looked at. Nothing walks or opens.
     */
    private static void peek(Minecraft mc) {
        if (!McCompat.controlDown()) {
            peeked = null;
            return;
        }
        FabricHands hands = ZymbotClient.get().hands();
        Optional<Hit> hit = look(mc);
        if (hands == null || hit.isEmpty()) return;
        Entity e = hit.get().entity();
        BlockPos p = hit.get().block();
        String key = e != null ? e.getUUID().toString() : p.toShortString();
        if (key.equals(peeked)) return;
        peeked = key;
        if (e != null) {
            hands.notifyLocal(ChestTrackerLookup.describeEntity(key, e.getName().getString()));
        } else {
            String block = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath().replace('_', ' ');
            hands.notifyLocal(ChestTrackerLookup.describe(mc, p, block));
        }
    }

    private static void leftClick(Minecraft mc) {
        Bot bot = ZymbotClient.get().bot();
        FabricHands hands = ZymbotClient.get().hands();
        if (bot == null || hands == null) return;
        Optional<Hit> hit = look(mc);
        if (hit.isEmpty()) {
            hands.notifyLocal("freecam: nothing there within " + (int) REACH + " blocks");
            return;
        }
        if (hit.get().entity() != null) {
            Entity e = hit.get().entity();
            String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            String name = e.getName().getString();
            if (opensByEntity(type)) {
                boolean sneak = rideable(type);
                int id = e.getId();
                hands.notifyLocal(bot.openEntity(name, id, sneak, () -> {
                    Entity now = mc.level == null ? null : mc.level.getEntity(id);
                    return now == null || now.isRemoved() ? null
                            : new io.github.liangforstudy.zymbot.core.api.Vec3(now.getX(), now.getY() + now.getBbHeight() / 2, now.getZ());
                }));
            } else {
                BlockPos p = e.blockPosition();
                hands.notifyLocal(bot.goTo(p.getX(), p.getY(), p.getZ()));
            }
            return;
        }
        BlockPos p = hit.get().block();
        String block = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath().replace('_', ' ');
        if (isContainer(mc, p)) {
            hands.notifyLocal(bot.openBlock(block, p.getX(), p.getY(), p.getZ()));
            return;
        }
        hands.notifyLocal(bot.goTo(p.getX(), p.getY() + 1, p.getZ()));      // stand on it
    }

    private static void rightClick(Minecraft mc) {
        Bot bot = ZymbotClient.get().bot();
        FabricHands hands = ZymbotClient.get().hands();
        if (bot == null || hands == null) return;
        hands.notifyLocal(bot.cancel());
    }

    private static boolean isContainer(Minecraft mc, BlockPos p) {
        var be = mc.level.getBlockEntity(p);
        return be instanceof net.minecraft.world.Container
                || BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath().equals("ender_chest");
    }

    /** Entities with an inventory to open: chest and hopper minecarts, chest boats and rafts, and the chested animals. */
    private static boolean opensByEntity(String type) {
        return type.endsWith("chest_minecart") || type.endsWith("hopper_minecart") || type.endsWith("chest_boat")
                || type.endsWith("chest_raft") || rideable(type);
    }

    /** Donkeys, mules and llamas: plain use rides them; sneak + use opens their inventory. */
    private static boolean rideable(String type) {
        return List.of("donkey", "mule", "llama", "trader_llama").contains(type);
    }

    /**
     * Chest Tracker's read-only API (liangforstudy/Chest_Tracker, 2026-11-18), looked up by reflection so
     * Zymbot runs with or without it: {@code ChestTrackerApi.describe(String dimension, int x, int y, int z)}
     * for blocks and {@code describeEntity(String uuid)} for entities. Each returns a heading (with how long
     * ago it was last opened) and one line per stack or trade, or null when nothing is recorded.
     * Client thread; never writes, never throws.
     */
    static final class ChestTrackerLookup {
        private static final String API = "io.github.liangforstudy.entitytracker.api.ChestTrackerApi";
        private static final String MISSING = "Chest Tracker isn't installed (or is older than its read-only API)";
        private static Method describe, describeEntity;
        private static boolean looked;

        private static void look() {
            if (looked) return;
            looked = true;
            try {
                Class<?> api = Class.forName(API);
                describe = api.getMethod("describe", String.class, int.class, int.class, int.class);
                describeEntity = api.getMethod("describeEntity", String.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                describe = null;
                describeEntity = null;
            }
        }

        static String describe(Minecraft mc, BlockPos p, String block) {
            look();
            if (describe == null) return MISSING;
            try {
                Object out = describe.invoke(null, McCompat.id(mc.level.dimension()), p.getX(), p.getY(), p.getZ());
                return show(out, "Chest Tracker has no record of the " + block + " at " + p.toShortString());
            } catch (ReflectiveOperationException | RuntimeException e) {
                return "Chest Tracker's API failed: " + e;
            }
        }

        static String describeEntity(String uuid, String name) {
            look();
            if (describeEntity == null) return MISSING;
            try {
                return show(describeEntity.invoke(null, uuid), "Chest Tracker has no record of " + name);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return "Chest Tracker's API failed: " + e;
            }
        }

        /** Heading first (it says how old the record is), then the lines indented. */
        private static String show(Object out, String none) {
            if (!(out instanceof List<?> lines) || lines.isEmpty()) return none;
            StringBuilder sb = new StringBuilder("Chest Tracker: ").append(lines.get(0));
            for (int i = 1; i < lines.size(); i++) sb.append("\n  ").append(lines.get(i));
            return sb.toString();
        }
    }
}
