package com.example.scaffold;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.command.CommandSource;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class ScaffoldMod implements ClientModInitializer {
    public static ScaffoldConfig cfg;
    /** Read by KeyboardInputMixin. */
    public static boolean wantSneak = false;

    private static KeyBinding toggleKey;
    private static int cooldown = 0;
    private static int activeTicks = 0;
    private static boolean rotated = false;
    private static float savedPitch = 0f;

    @Override
    public void onInitializeClient() {
        cfg = ScaffoldConfig.load();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.scaffold.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.scaffold"));

        ClientTickEvents.END_CLIENT_TICK.register(ScaffoldMod::tick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(literal("scaffold")
                        .executes(ctx -> { toggle(MinecraftClient.getInstance()); return 1; })
                        .then(literal("toggle").executes(ctx -> { toggle(MinecraftClient.getInstance()); return 1; }))
                        .then(literal("list").executes(ctx -> {
                            for (String n : ScaffoldConfig.names()) {
                                try {
                                    ctx.getSource().sendFeedback(Text.literal(n + " = " + cfg.get(n)));
                                } catch (Exception ignored) { }
                            }
                            return 1;
                        }))
                        .then(literal("set")
                                .then(argument("option", StringArgumentType.word())
                                        .suggests((c, b) -> CommandSource.suggestMatching(ScaffoldConfig.names(), b))
                                        .then(argument("value", StringArgumentType.word())
                                                .executes(ctx -> {
                                                    String name = StringArgumentType.getString(ctx, "option");
                                                    String val = StringArgumentType.getString(ctx, "value");
                                                    String err = cfg.set(name, val);
                                                    ctx.getSource().sendFeedback(Text.literal(
                                                            err != null ? err : "Set " + name + " = " + val));
                                                    return err == null ? 1 : 0;
                                                }))))));
    }

    private static void toggle(MinecraftClient mc) {
        cfg.enabled = !cfg.enabled;
        cfg.save();
        if (!cfg.enabled) { wantSneak = false; }
        if (cfg.showMessages && mc.player != null) {
            mc.player.sendMessage(Text.literal("Scaffold: " + (cfg.enabled ? "ON" : "OFF")), true);
        }
    }

    private static void tick(MinecraftClient mc) {
        while (toggleKey.wasPressed()) toggle(mc);

        wantSneak = false;
        ClientPlayerEntity p = mc.player;
        World world = mc.world;
        if (!cfg.enabled || p == null || world == null || mc.interactionManager == null || mc.currentScreen != null) {
            rotated = false;
            return;
        }
        if (p.isSpectator() || p.getAbilities().flying || p.isClimbing()
                || p.isTouchingWater() || p.isInLava() || p.hasVehicle()) {
            return;
        }

        if (cooldown > 0) cooldown--;
        if (activeTicks > 0) activeTicks--;

        boolean grounded = p.isOnGround();
        boolean backHeld = mc.options.backKey.isPressed();
        boolean wantJump = cfg.tower && mc.options.jumpKey.isPressed();
        Vec3d dir = moveDir(p);

        // Edge detection: would our feet box be completely unsupported shortly ahead?
        boolean edge = false;
        if (grounded && dir != null && (!cfg.onlyWhenBackward || backHeld)) {
            Box b = p.getBoundingBox();
            Box probe = new Box(b.minX, b.minY - 0.5, b.minZ, b.maxX, b.minY + 0.01, b.maxZ)
                    .offset(dir.x * cfg.edgeDistance, 0, dir.z * cfg.edgeDistance);
            edge = world.isSpaceEmpty(p, probe);
        }

        boolean wantsAction = edge || wantJump || activeTicks > 0;

        if (cfg.autoSwitchBlocks && wantsAction && !isGoodBlock(p.getMainHandStack(), world)) {
            for (int i = 0; i < 9; i++) {
                if (isGoodBlock(p.getInventory().getStack(i), world)) {
                    p.getInventory().selectedSlot = i;
                    break;
                }
            }
        }
        boolean holdingBlock = isGoodBlock(p.getMainHandStack(), world);

        if (!holdingBlock) {
            settleCamera(p, false);
            return;
        }

        // Auto sneak (applied through KeyboardInputMixin on the next input tick)
        wantSneak = cfg.autoSneak && edge;

        // Auto place
        if (cfg.autoPlace && cooldown == 0 && (grounded || cfg.placeInAir || wantJump)
                && (!cfg.onlyWhenBackward || backHeld || wantJump)) {
            double ex = dir == null ? 0 : dir.x * cfg.extend;
            double ez = dir == null ? 0 : dir.z * cfg.extend;
            BlockPos target = BlockPos.ofFloored(p.getX() + ex, p.getY() - 1e-3, p.getZ() + ez);
            if (tryPlace(mc, p, target)) {
                cooldown = cfg.placeDelay;
                activeTicks = 10;
            }
        }

        settleCamera(p, cfg.lookDown && (edge || activeTicks > 0));
    }

    /** Smoothly look down while bridging, then restore the old pitch. */
    private static void settleCamera(ClientPlayerEntity p, boolean look) {
        if (look) {
            if (!rotated) { savedPitch = p.getPitch(); rotated = true; }
            p.setPitch(step(p.getPitch(), cfg.pitch, cfg.rotationSpeed));
        } else if (rotated) {
            if (cfg.restorePitch) {
                float np = step(p.getPitch(), savedPitch, cfg.rotationSpeed);
                p.setPitch(np);
                if (Math.abs(np - savedPitch) < 0.5f) rotated = false;
            } else {
                rotated = false;
            }
        }
    }

    private static float step(float from, float to, float max) {
        return from + MathHelper.clamp(to - from, -max, max);
    }

    /** Horizontal direction the player is trying to move in, or null. */
    private static Vec3d moveDir(ClientPlayerEntity p) {
        float f = p.input.movementForward;
        float s = p.input.movementSideways;
        if (f == 0 && s == 0) return null;
        double yaw = Math.toRadians(p.getYaw());
        double dx = -Math.sin(yaw) * f + Math.cos(yaw) * s;
        double dz = Math.cos(yaw) * f + Math.sin(yaw) * s;
        double len = Math.sqrt(dx * dx + dz * dz);
        return len < 1e-6 ? null : new Vec3d(dx / len, 0, dz / len);
    }

    private static boolean isGoodBlock(ItemStack stack, World world) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem bi)) return false;
        var block = bi.getBlock();
        return !(block instanceof BlockWithEntity)
                && !(block instanceof FallingBlock)
                && block.getDefaultState().isFullCube(world, BlockPos.ORIGIN);
    }

    private static boolean tryPlace(MinecraftClient mc, ClientPlayerEntity p, BlockPos target) {
        World world = mc.world;
        if (!world.getBlockState(target).isReplaceable()) return false;

        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction d : order) {
            BlockPos n = target.offset(d);
            BlockState s = world.getBlockState(n);
            if (s.isAir() || s.isReplaceable() || s.getCollisionShape(world, n).isEmpty()) continue;

            Direction face = d.getOpposite();
            Vec3d hitPos = Vec3d.ofCenter(n).add(Vec3d.of(face.getVector()).multiply(0.5));
            if (p.getEyePos().squaredDistanceTo(hitPos) > 20.0) continue;

            BlockHitResult hit = new BlockHitResult(hitPos, face, n, false);
            ActionResult r = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
            if (r.isAccepted()) {
                if (cfg.swingHand && r.shouldSwingHand()) p.swingHand(Hand.MAIN_HAND);
                return true;
            }
            return false;
        }
        return false;
    }
}
