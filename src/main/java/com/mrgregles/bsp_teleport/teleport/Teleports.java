package com.mrgregles.bsp_teleport.teleport;

import com.mrgregles.bsp_teleport.TeleportConfig;
import com.mrgregles.bsp_teleport.api.BspTeleportApi;
import com.mrgregles.bsp_teleport.api.Destination;
import com.mrgregles.bsp_teleport.api.event.TeleportStartEvent;
import com.mrgregles.bsp_teleport.compat.BspCore;
import com.mrgregles.bsp_teleport.data.Position;
import com.mrgregles.bsp_teleport.perm.Permissions;
import com.mrgregles.bsp_teleport.storage.Storage;
import com.mrgregles.bsp_teleport.util.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Player teleports: the warm-up, the cancel rules, the cooldown and {@code /back}.
 *
 * <p>The forced moves in {@link TeleportService} skip all of this; everything a player asks for comes through here.
 */
public final class Teleports {
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Position> BACK = new HashMap<>();
    /** The last teleport refused for a cooldown, so {@code /tpnow} can pay for it. */
    private static final Map<UUID, Pending> REFUSED = new HashMap<>();
    /**
     * B37: a refused {@code /rtp}'s search, run again by {@code /tpnow} instead of the stand-in spot in {@link #REFUSED}
     * (the player's own, kept only so the cooldown could be explained).
     */
    private static final Map<UUID, BooleanSupplier> RETRY = new HashMap<>();

    /**
     * {@code /tpnow} paid for skipping the cooldown of the next teleport of this kind (B34, B37): that start skips it and
     * takes the price with its move. Short-lived, because a remote {@code /rtp} answers a moment later or not at all.
     */
    private record Skip(TeleportKind kind, int price, long until) {
    }

    private static final Map<UUID, Skip> SKIP_NEXT = new HashMap<>();
    private static final long SKIP_MS = 30_000;
    /** Players whose warm-up has ended and whose payment the bank has not answered yet (D163). */
    private static final Set<UUID> PAYING = new HashSet<>();

    /**
     * Runs just before the move (charging a warp's cost) and answers through {@code then}, perhaps a moment later, with
     * what was paid; null aborts the teleport. A move that then fails gives it back (B34).
     */
    @FunctionalInterface
    public interface BeforeMove {
        void run(Consumer<com.mrgregles.bsp_teleport.access.AccessChecks.Paid> then);
    }

    /**
     * @param label      what the player is going to, for the arrival message
     * @param beforeMove runs just before the move (charging a warp's cost); false aborts the teleport
     */
    private record Pending(ServerPlayer player, Destination destination, Component label, TeleportKind kind,
                           @Nullable BeforeMove beforeMove, Vec3 start, int ticksLeft) {
        Pending tick() {
            return new Pending(player, destination, label, kind, beforeMove, start, ticksLeft - 1);
        }
    }

    private Teleports() {
    }

    /** Starts a teleport for the player, with warm-up and cooldown unless they may skip them. */
    public static boolean start(ServerPlayer player, Destination destination, Component label, TeleportKind kind, @Nullable BeforeMove beforeMove) {
        return start(player, destination, label, kind, beforeMove, false);
    }

    /**
     * As above; {@code resumed} is set when a listener's held move carries on (T90, D214), so the start event says so
     * and the listener does not ask again.
     */
    public static boolean start(ServerPlayer player, Destination destination, Component label, TeleportKind kind, @Nullable BeforeMove beforeMove,
                                boolean resumed) {
        UUID id = player.getUUID();
        if (player.isDeadOrDying() || player.isRemoved()) {
            return false;
        }
        HeldMoves.newMove(player); // D216: this move replaces one the player has held
        BeforeMove original = beforeMove;
        if (PENDING.containsKey(id) || PAYING.contains(id)) {
            tell(player, "already_waiting");
            return false;
        }
        Skip skip = skipFor(player, kind);
        Skip skipped = skip;
        if (skip != null) {
            SKIP_NEXT.remove(id);
            beforeMove = withPrice(player, skip.price(), beforeMove);
        }
        long left = skip != null ? 0 : cooldownLeft(player);
        if (left > 0) {
            int price = TeleportConfig.getOr(TeleportConfig.SKIP_COOLDOWN_COINS, 0);
            if (price > 0) {
                RETRY.remove(id);
                REFUSED.put(id, new Pending(player, destination, label, kind, beforeMove, player.position(), 0));
                tell(player, "cooldown_pay", left, price);
            } else {
                tell(player, "cooldown", left);
            }
            return false;
        }
        long thief = BspCore.thiefBlockLeft(player);
        if (thief > 0) {
            tell(player, "blocked_thief", thief);
            return false;
        }
        if (!com.mrgregles.bsp_teleport.access.AccessService.mayEnter(player, destination.server())) {
            BeforeMove again = beforeMove;
            com.mrgregles.bsp_teleport.access.AccessService.deny(player, com.mrgregles.bsp_teleport.access.AccessGrant.Kind.SERVER, destination.server(),
                    () -> start(player, destination, label, kind, again, resumed)); // D187: USE NOW carries on
            return false;
        }
        // D39: during a raid every teleport still works, except one that would land near the totem being stolen,
        // on this server or on another (R6).
        if (kind != TeleportKind.RANDOM && BspCore.beingRaided(player)) {
            int distance = TeleportConfig.getOr(TeleportConfig.RAID_HOME_DISTANCE, 150);
            if (BspCore.nearRaid(player.server, player.getUUID(), destination.server(), destination.world(), destination.x(), destination.z(), distance)) {
                tell(player, "blocked_raid", distance);
                return false;
            }
        }
        // D91: a team teleport also stays clear of every running steal, whoever owns the totem, so a team cannot
        // pour in behind a friend who started one. An ally teleport gets the same rule (A-1).
        if (kind == TeleportKind.TEAM || kind == TeleportKind.ALLY) {
            int distance = TeleportConfig.getOr(TeleportConfig.RAID_HOME_DISTANCE, 150);
            if (BspCore.nearAnySteal(player.server, destination.server(), destination.world(), destination.x(), destination.z(), distance)) {
                tell(player, "blocked_raid_team", label, distance);
                return false;
            }
        }
        if (!Rules.canTeleportFrom(player.serverLevel(), player.blockPosition(), player)) {
            tell(player, "blocked_out");
            return false;
        }
        if (!destination.crossServer()) {
            ServerLevel level = TeleportService.levelOf(player.server, destination.world());
            if (level == null) {
                tell(player, "no_world");
                return false;
            }
            if (!Rules.canTeleportTo(level, BlockPos.containing(destination.x(), destination.y(), destination.z()), player)) {
                tell(player, "blocked_in");
                return false;
            }
        }
        TeleportStartEvent event = new TeleportStartEvent(player, destination, kind.name(), "", resumed);
        // T90: a held move runs again from the top; a /tpnow cooldown skip it had already paid for is kept for it.
        HeldMoves.Outcome outcome = HeldMoves.post(event, () -> {
            if (skipped != null) {
                SKIP_NEXT.put(id, new Skip(skipped.kind(), skipped.price(), System.currentTimeMillis() + SKIP_MS));
            }
            start(player, destination, label, kind, original, true);
        }, null);
        if (outcome != HeldMoves.Outcome.GO) {
            if (outcome == HeldMoves.Outcome.REFUSED && !event.reason().isEmpty()) {
                player.displayClientMessage(Component.literal(event.reason()), false);
            }
            return false;
        }
        int warmup = Permissions.has(player, Permissions.BYPASS_WARMUP) ? 0 : TeleportConfig.getOr(TeleportConfig.WARMUP_SECONDS, 5);
        Pending pending = new Pending(player, destination, label, kind, beforeMove, player.position(), warmup * 20);
        if (warmup == 0) {
            finish(pending);
            return true;
        }
        if (TeleportConfig.getOr(TeleportConfig.CANCEL_ON_MOVE, true) && (player.isSprinting() || player.isSwimming() || player.isFallFlying())) {
            tell(player, "moving");
            return false;
        }
        PENDING.put(id, pending);
        player.displayClientMessage(Component.translatable("message.bsp_teleport.warmup", warmup), true);
        Sounds.countdown(player, warmup, warmup);
        return true;
    }

    /**
     * B37: {@code /rtp} refused before its search (busy, or cooling down): the engine explains with a stand-in move to the
     * player's own spot, and a {@code /tpnow} after it runs {@code search} again rather than paying to stand still.
     */
    public static boolean refuseRandom(ServerPlayer player, BooleanSupplier search) {
        UUID id = player.getUUID();
        Pending before = REFUSED.get(id);
        boolean started = start(player, Position.of(player).toDestination(""), Component.empty(), TeleportKind.RANDOM, null);
        Pending after = REFUSED.get(id);
        if (after != null && after != before) {
            RETRY.put(id, search);
        }
        return started;
    }

    /** Whether the cooldown stops a teleport of this kind now, which a paid {@code /tpnow} lifts (B37). */
    public static boolean cooldownBlocks(ServerPlayer player, TeleportKind kind) {
        return cooldownLeft(player) > 0 && skipFor(player, kind) == null;
    }

    @Nullable
    private static Skip skipFor(ServerPlayer player, TeleportKind kind) {
        Skip skip = SKIP_NEXT.get(player.getUUID());
        if (skip == null || skip.kind() != kind) {
            return null;
        }
        if (skip.until() < System.currentTimeMillis()) {
            SKIP_NEXT.remove(player.getUUID());
            return null;
        }
        return skip;
    }

    /** {@code /tpnow}: runs the teleport the cooldown refused, the price to be taken with its move. */
    public static boolean payAndRetry(ServerPlayer player) {
        int price = TeleportConfig.getOr(TeleportConfig.SKIP_COOLDOWN_COINS, 0);
        UUID id = player.getUUID();
        Pending refused = REFUSED.get(id);
        if (price <= 0 || refused == null) {
            tell(player, "tpnow.nothing");
            return false;
        }
        BooleanSupplier retry = RETRY.get(id);
        if (cooldownLeft(player) <= 0) {
            REFUSED.remove(id);
            RETRY.remove(id);
            return retry != null ? retry.getAsBoolean() : start(player, refused.destination(), refused.label(), refused.kind(), refused.beforeMove());
        }
        if (BspCore.coins(player) < price) {
            tell(player, "tpnow.cannot_afford", price);
            return false;
        }
        // B34: the price is taken with the move, at the end of the warm-up, with whatever the move itself costs: a
        // warm-up cancelled or a move refused or failed costs nothing, and the cooldown stays until a move happens.
        REFUSED.remove(id);
        RETRY.remove(id);
        SKIP_NEXT.put(id, new Skip(refused.kind(), price, System.currentTimeMillis() + SKIP_MS));
        boolean started = retry != null ? retry.getAsBoolean() : start(player, refused.destination(), refused.label(), refused.kind(), refused.beforeMove());
        if (!started) {
            SKIP_NEXT.remove(id); // refused, or /rtp found no spot: nothing is owed, and a later move is not skipped
        }
        return started;
    }

    /** {@code inner} (what the move itself costs), then {@code price} coins on top; all of it, or none of it. */
    private static BeforeMove withPrice(ServerPlayer player, int price, @Nullable BeforeMove inner) {
        return then -> {
            Consumer<com.mrgregles.bsp_teleport.access.AccessChecks.Paid> afterInner = paid -> {
                if (paid == null) {
                    then.accept(null);
                    return;
                }
                if (!BspCore.pay(player, price)) {
                    com.mrgregles.bsp_teleport.access.AccessChecks.refund(player.server, paid, player);
                    tell(player, "tpnow.cannot_afford", price);
                    then.accept(null);
                    return;
                }
                tell(player, "tpnow.paid", price);
                then.accept(paid.plusCoins(price));
            };
            if (inner == null) {
                afterInner.accept(new com.mrgregles.bsp_teleport.access.AccessChecks.Paid(player.getUUID(), "Cooldown skip", 0, 0, java.util.List.of()));
            } else {
                inner.run(afterInner);
            }
        };
    }

    public static boolean cancel(ServerPlayer player, String reasonKey) {
        if (PENDING.remove(player.getUUID()) == null) {
            return false;
        }
        tell(player, reasonKey);
        player.displayClientMessage(Component.translatable("message.bsp_teleport.cancelled"), true);
        Sounds.cancelled(player);
        return true;
    }

    public static boolean isWaiting(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    /** The kind of the move the player is in the warm-up of, or null. */
    @Nullable
    public static TeleportKind waitingKind(ServerPlayer player) {
        Pending p = PENDING.get(player.getUUID());
        return p == null ? null : p.kind();
    }

    /** Takes back a cooldown written for a move that did not happen. */
    static void clearCooldown(UUID id) {
        COOLDOWN_UNTIL.remove(id);
        Storage.cooldownSet(id, 0);
    }

    /** Seconds left on the player's cooldown, 0 when none. */
    public static long cooldownLeft(ServerPlayer player) {
        Long until = COOLDOWN_UNTIL.get(player.getUUID());
        if (until == null || Permissions.has(player, Permissions.BYPASS_COOLDOWN)) {
            return 0;
        }
        return Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
    }

    @Nullable
    public static Position back(ServerPlayer player) {
        return BACK.get(player.getUUID());
    }

    /** What the shared store knows about the player, applied on join. */
    public static void restore(UUID uuid, long cooldownUntil, @Nullable Position back) {
        if (cooldownUntil > System.currentTimeMillis()) {
            COOLDOWN_UNTIL.put(uuid, cooldownUntil);
        }
        if (back != null) {
            BACK.put(uuid, back);
        }
    }

    /**
     * Saves where the player is now as their {@code /back} target, unless this world is excluded by config. Inside a
     * portal's field the spot is in front of that portal instead (D112), so going back never lands in the field.
     */
    public static void recordBack(ServerPlayer player) {
        Position here = com.mrgregles.bsp_teleport.portal.Portals.backSpot(player);
        if (TeleportConfig.getOr(TeleportConfig.BACK_RESTRICTED_WORLDS, java.util.List.of()).contains(here.world())) {
            return;
        }
        // B51 (D226, D227): a spot inside a Region Guard mine is solid once the mine resets, so /back goes to the mine's
        // back warp or reset spawn instead; for every move out and a death in the mine.
        Position mine = com.mrgregles.bsp_teleport.compat.RegionGuard.mineBackSpot(player);
        if (mine != null) {
            here = mine;
        }
        BACK.put(player.getUUID(), here);
        Storage.backSet(player.getUUID(), here);
    }

    private static void finish(Pending pending) {
        ServerPlayer player = pending.player();
        if (player.isDeadOrDying() || player.hasDisconnected()) {
            return;
        }
        if (pending.beforeMove() == null) {
            move(pending, null);
            return;
        }
        UUID id = player.getUUID();
        PAYING.add(id);
        pending.beforeMove().run(paid -> {
            PAYING.remove(id);
            if (paid != null) {
                move(pending, paid);
            }
        });
    }

    /** The move itself; {@code paid} goes back when it fails here, or is watched until a move to another server is made (B34). */
    private static void move(Pending pending, @Nullable com.mrgregles.bsp_teleport.access.AccessChecks.Paid paid) {
        ServerPlayer player = pending.player();
        if (player.isDeadOrDying() || player.hasDisconnected()) {
            com.mrgregles.bsp_teleport.access.AccessChecks.refund(player.server, paid, player);
            return;
        }
        // T80: the cooldown is written before the move, so a cross-server landing's login read (queued after it on the
        // same storage worker) already sees it; a move that fails takes it back.
        int cooldown = BspCore.cooldownSeconds(player, TeleportConfig.getOr(TeleportConfig.COOLDOWN_SECONDS, 60));
        long until = System.currentTimeMillis() + cooldown * 1000L;
        if (cooldown > 0) {
            COOLDOWN_UNTIL.put(player.getUUID(), until);
            Storage.cooldownSet(player.getUUID(), until);
        }
        if (!BspTeleportApi.get().teleport(player, pending.destination())) {
            if (cooldown > 0) {
                clearCooldown(player.getUUID());
            }
            tell(player, "failed");
            com.mrgregles.bsp_teleport.access.AccessChecks.refund(player.server, paid, player);
            return;
        }
        if (paid != null && TeleportService.leavesServer(pending.destination())) {
            // B34: the switch is still to come; a switch that does not happen gives the payment and the cooldown back.
            UUID id = player.getUUID();
            PaidTrips.watch(player, paid, pending.destination().server(), cooldown > 0 ? () -> clearCooldown(id) : null);
        }
        if (!pending.destination().crossServer()) {
            player.displayClientMessage(Component.translatable("message.bsp_teleport.teleported", pending.label()), false);
        }
    }

    // Events

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) {
            return;
        }
        boolean cancelOnMove = TeleportConfig.getOr(TeleportConfig.CANCEL_ON_MOVE, true);
        Iterator<Map.Entry<UUID, Pending>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Pending> entry = it.next();
            Pending p = entry.getValue();
            ServerPlayer player = p.player();
            if (player.isRemoved() || player.hasDisconnected() || player.isDeadOrDying()) {
                it.remove();
                continue;
            }
            if (cancelOnMove && player.position().distanceToSqr(p.start()) > 1.0) {
                it.remove();
                tell(player, "cancelled_move");
                player.displayClientMessage(Component.translatable("message.bsp_teleport.cancelled"), true);
                Sounds.cancelled(player);
                continue;
            }
            if (p.ticksLeft() <= 1) {
                it.remove();
                finish(p);
                continue;
            }
            Pending next = p.tick();
            entry.setValue(next);
            if (next.ticksLeft() % 20 == 0) {
                int secondsLeft = next.ticksLeft() / 20;
                player.displayClientMessage(Component.translatable("message.bsp_teleport.warmup", secondsLeft), true);
                Sounds.countdown(player, secondsLeft, TeleportConfig.getOr(TeleportConfig.WARMUP_SECONDS, 5));
            }
        }
    }

    /** Registered at LOWEST priority so a hurt that another mod cancels does not cancel the warm-up. */
    public static void onHurt(LivingHurtEvent event) {
        if (event.isCanceled() || event.getAmount() <= 0f) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player && TeleportConfig.getOr(TeleportConfig.CANCEL_ON_DAMAGE, true)) {
            cancel(player, "cancelled_damage");
        }
    }

    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PENDING.remove(player.getUUID());
            recordBack(player);
        }
    }

    /**
     * PR20: forgets the player's warm-up, cooldown, /back spot and the /tpnow leftovers on this server. A payment the
     * bank is answering right now is left to finish (its refund path needs the mark).
     */
    public static void forget(UUID id) {
        PENDING.remove(id);
        COOLDOWN_UNTIL.remove(id);
        BACK.remove(id);
        REFUSED.remove(id);
        RETRY.remove(id);
        SKIP_NEXT.remove(id);
    }

    /**
     * SR15, a season reset: every player's warm-up, cooldown, /back spot and /tpnow leftovers on this server. A payment
     * the bank is answering right now is left to finish, as for {@link #forget}.
     */
    public static void forgetAll() {
        PENDING.clear();
        COOLDOWN_UNTIL.clear();
        BACK.clear();
        REFUSED.clear();
        RETRY.clear();
        SKIP_NEXT.clear();
    }

    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
        // T80: maps that only ever grew. Running cooldowns stay (without MySQL this map is the only copy); /back stays too.
        long now = System.currentTimeMillis();
        COOLDOWN_UNTIL.values().removeIf(until -> until < now);
        com.mrgregles.bsp_teleport.portal.Portals.playerLeft(event.getEntity().getUUID());
        REFUSED.remove(event.getEntity().getUUID());
        RETRY.remove(event.getEntity().getUUID());
        SKIP_NEXT.remove(event.getEntity().getUUID());
        PAYING.remove(event.getEntity().getUUID());
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.bsp_teleport." + key, args), false);
    }
}
