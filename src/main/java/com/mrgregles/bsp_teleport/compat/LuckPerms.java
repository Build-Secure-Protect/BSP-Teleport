package com.mrgregles.bsp_teleport.compat;

import com.mrgregles.bsp_teleport.BSPTeleport;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * LuckPerms through its own API (T70, D108): the Forge edition (the BSP build on plain Forge servers, or the Forge mod
 * on Mohist) puts {@code net.luckperms.api} on our class path, so any node can be asked, including
 * {@code bsp_teleport.warp.<name>} and {@code group.<name>}. The Bukkit plugin on Mohist lives in its own class loader;
 * {@code perm/Permissions} still reaches that one through Bukkit (D109). Compiled against the API only; the nested
 * {@code Impl} is the only class naming LuckPerms types and is loaded only once the API answered.
 */
public final class LuckPerms {
    private static final String PROVIDER = "net.luckperms.api.LuckPermsProvider";

    /** null until the first check; then whether the Forge edition's API answers. */
    private static Boolean present;

    private LuckPerms() {
    }

    public static boolean isPresent() {
        if (present == null) {
            present = detect();
            BSPTeleport.LOGGER.info(present ? "Permissions are answered by LuckPerms (Forge edition)"
                    : "LuckPerms' Forge edition is not on this server; permission nodes go through Bukkit when it is there");
        }
        return present;
    }

    private static boolean detect() {
        try {
            Class.forName(PROVIDER, false, LuckPerms.class.getClassLoader());
            return Impl.ready();
        } catch (ClassNotFoundException | LinkageError | IllegalStateException e) {
            return false;
        }
    }

    /**
     * LuckPerms' answer for an online player: true or false when the node is set (directly, by a group or a wildcard),
     * false when it is not set at all, empty when LuckPerms is absent or does not know the player yet.
     */
    public static Optional<Boolean> check(ServerPlayer player, String node) {
        if (!isPresent()) {
            return Optional.empty();
        }
        try {
            return Impl.check(player, node);
        } catch (RuntimeException | LinkageError e) {
            BSPTeleport.LOGGER.warn("LuckPerms permission check for {} failed: {}", node, e.toString());
            return Optional.empty();
        }
    }

    /**
     * B39: LuckPerms' answer for a player who is still logging in, read by UUID (LuckPerms loads them during the same
     * login, so this may load them itself); empty when LuckPerms is absent or the answer took longer than
     * {@code waitMs}. Blocks: never call it on the server thread.
     */
    public static Optional<Boolean> checkLoggingIn(java.util.UUID player, String node, long waitMs) {
        if (!isPresent()) {
            return Optional.empty();
        }
        try {
            return Impl.checkLoggingIn(player, node, waitMs);
        } catch (RuntimeException | LinkageError e) {
            BSPTeleport.LOGGER.warn("LuckPerms permission check for {} at login failed: {}", node, e.toString());
            return Optional.empty();
        }
    }

    /**
     * B53 (D241 to D243): every group but {@code default}, for the rank board. Tracks first, those with the lowest
     * weights first, each in its own order; then the groups on no track, heaviest first. Empty without LuckPerms.
     */
    public static java.util.List<com.mrgregles.bsp_teleport.access.RankInfo> ranks() {
        if (!isPresent()) {
            return java.util.List.of();
        }
        try {
            return Impl.ranks();
        } catch (RuntimeException | LinkageError e) {
            BSPTeleport.LOGGER.warn("LuckPerms rank list failed: {}", e.toString());
            return java.util.List.of();
        }
    }

    /** Forgets the cached answer, for tests. */
    public static void reset() {
        present = null;
    }

    private static final class Impl {
        static boolean ready() {
            net.luckperms.api.LuckPermsProvider.get();
            return true;
        }

        static Optional<Boolean> check(ServerPlayer player, String node) {
            net.luckperms.api.model.user.User user = net.luckperms.api.LuckPermsProvider.get().getUserManager().getUser(player.getUUID());
            if (user == null) {
                return Optional.empty();
            }
            net.luckperms.api.util.Tristate answer = user.getCachedData().getPermissionData().checkPermission(node);
            if (answer == net.luckperms.api.util.Tristate.UNDEFINED && node.startsWith("group.")) {
                // A rank rule (AccessChecks asks group.<name>): the player's groups, inherited ones included.
                String group = node.substring("group.".length());
                if (user.getPrimaryGroup().equalsIgnoreCase(group)) {
                    return Optional.of(true);
                }
                return Optional.of(user.getInheritedGroups(user.getQueryOptions()).stream().anyMatch(g -> g.getName().equalsIgnoreCase(group)));
            }
            return Optional.of(answer.asBoolean());
        }

        static java.util.List<com.mrgregles.bsp_teleport.access.RankInfo> ranks() {
            net.luckperms.api.LuckPerms lp = net.luckperms.api.LuckPermsProvider.get();
            java.util.Map<String, net.luckperms.api.model.group.Group> groups = new java.util.HashMap<>();
            for (net.luckperms.api.model.group.Group g : lp.getGroupManager().getLoadedGroups()) {
                // Audit: a name a rule could not carry (the rule list is split on ; | ,) is left off.
                if (!g.getName().equalsIgnoreCase("default") && g.getName().matches("[A-Za-z0-9_.\\-]+")) {
                    groups.put(g.getName().toLowerCase(java.util.Locale.ROOT), g);
                }
            }
            // Audit: this server's own contexts, as the permission check sees them, not every context at once.
            net.luckperms.api.query.QueryOptions query = lp.getContextManager().getStaticQueryOptions();
            java.util.List<net.luckperms.api.track.Track> tracks = new java.util.ArrayList<>(lp.getTrackManager().getLoadedTracks());
            tracks.sort(java.util.Comparator.comparingInt((net.luckperms.api.track.Track t) -> t.getGroups().stream()
                    .map(n -> groups.get(n.toLowerCase(java.util.Locale.ROOT))).filter(java.util.Objects::nonNull)
                    .mapToInt(g -> g.getWeight().orElse(0)).min().orElse(Integer.MAX_VALUE)).thenComparing(net.luckperms.api.track.Track::getName));
            java.util.List<com.mrgregles.bsp_teleport.access.RankInfo> out = new java.util.ArrayList<>();
            java.util.Set<String> placed = new java.util.HashSet<>();
            for (net.luckperms.api.track.Track t : tracks) {
                java.util.List<net.luckperms.api.model.group.Group> rungs = new java.util.ArrayList<>();
                for (String n : t.getGroups()) {
                    net.luckperms.api.model.group.Group g = groups.get(n.toLowerCase(java.util.Locale.ROOT));
                    if (g != null && !placed.contains(g.getName())) {
                        rungs.add(g);
                    }
                }
                java.util.List<java.util.Set<String>> inherits = new java.util.ArrayList<>();
                for (net.luckperms.api.model.group.Group g : rungs) {
                    java.util.Set<String> names = new java.util.HashSet<>();
                    g.getInheritedGroups(query).forEach(h -> names.add(h.getName().toLowerCase(java.util.Locale.ROOT)));
                    inherits.add(names);
                }
                for (int i = 0; i < rungs.size(); i++) {
                    net.luckperms.api.model.group.Group g = rungs.get(i);
                    boolean above = false;
                    for (int j = i + 1; j < rungs.size() && !above; j++) {
                        above = inherits.get(j).contains(g.getName().toLowerCase(java.util.Locale.ROOT));
                    }
                    placed.add(g.getName());
                    out.add(new com.mrgregles.bsp_teleport.access.RankInfo(g.getName(), displayOf(g), t.getName(), i + 1, above));
                }
            }
            java.util.List<net.luckperms.api.model.group.Group> rest = new java.util.ArrayList<>();
            for (net.luckperms.api.model.group.Group g : groups.values()) {
                if (!placed.contains(g.getName())) {
                    rest.add(g);
                }
            }
            rest.sort(java.util.Comparator.comparingInt((net.luckperms.api.model.group.Group g) -> -g.getWeight().orElse(0)).thenComparing(net.luckperms.api.model.group.Group::getName));
            for (net.luckperms.api.model.group.Group g : rest) {
                out.add(new com.mrgregles.bsp_teleport.access.RankInfo(g.getName(), displayOf(g), "", 0, false));
            }
            return out;
        }

        private static String displayOf(net.luckperms.api.model.group.Group g) {
            String d = g.getDisplayName();
            return d == null || d.isBlank() ? g.getName() : d;
        }

        static Optional<Boolean> checkLoggingIn(java.util.UUID player, String node, long waitMs) {
            net.luckperms.api.model.user.UserManager users = net.luckperms.api.LuckPermsProvider.get().getUserManager();
            net.luckperms.api.model.user.User user = users.getUser(player);
            if (user == null) {
                try {
                    user = users.loadUser(player).get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                    return Optional.empty();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return Optional.empty();
                }
            }
            return user == null ? Optional.empty() : Optional.of(user.getCachedData().getPermissionData().checkPermission(node).asBoolean());
        }
    }
}
