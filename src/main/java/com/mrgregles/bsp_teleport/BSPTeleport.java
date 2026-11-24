package com.mrgregles.bsp_teleport;

import com.mojang.logging.LogUtils;
import com.mrgregles.bsp_teleport.access.AccessService;
import com.mrgregles.bsp_teleport.api.BspTeleportApiSetter;
import com.mrgregles.bsp_teleport.command.AdminCommands;
import com.mrgregles.bsp_teleport.command.TeleportCommands;
import com.mrgregles.bsp_teleport.compat.BspCore;
import com.mrgregles.bsp_teleport.compat.BspInventorySync;
import com.mrgregles.bsp_teleport.compat.RegionGuard;
import com.mrgregles.bsp_teleport.request.TeleportRequests;
import com.mrgregles.bsp_teleport.network.BandPackets;
import com.mrgregles.bsp_teleport.network.Messenger;
import com.mrgregles.bsp_teleport.portal.Portals;
import com.mrgregles.bsp_teleport.registry.ModBlocks;
import com.mrgregles.bsp_teleport.registry.ModItems;
import com.mrgregles.bsp_teleport.storage.NetworkConfig;
import com.mrgregles.bsp_teleport.storage.Storage;
import com.mrgregles.bsp_teleport.teleport.PendingLandings;
import com.mrgregles.bsp_teleport.teleport.TeleportService;
import com.mrgregles.bsp_teleport.teleport.Teleports;
import com.mrgregles.bsp_teleport.util.Scheduler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Entry point for BSP Teleport: cross-server teleports, homes and warps for the Build Secure Protect modpack.
 *
 * <p>Features are added in their own packages and wired up here.
 */
@Mod(BSPTeleport.MODID)
public class BSPTeleport {
    /** Mod id. Must match {@code mod_id} in gradle.properties and {@code modId} in mods.toml. */
    public static final String MODID = "bsp_teleport";
    public static final Logger LOGGER = LogUtils.getLogger();

    public BSPTeleport(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, TeleportConfig.SPEC);
        context.registerConfig(ModConfig.Type.COMMON, NetworkConfig.SPEC, NetworkConfig.FILE);
        context.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        // Each kind on its own: the event bus may refuse a listener for the abstract ModConfigEvent.
        context.getModEventBus().addListener((net.minecraftforge.fml.event.config.ModConfigEvent.Loading e) -> TeleportConfig.onConfigEvent(e));
        context.getModEventBus().addListener((net.minecraftforge.fml.event.config.ModConfigEvent.Reloading e) -> TeleportConfig.onConfigEvent(e));
        context.getModEventBus().addListener((net.minecraftforge.fml.event.config.ModConfigEvent.Unloading e) -> TeleportConfig.onConfigEvent(e));
        BspTeleportApiSetter.set(TeleportService.INSTANCE);
        ModBlocks.BLOCKS.register(context.getModEventBus());
        ModBlocks.BLOCK_ENTITIES.register(context.getModEventBus());
        ModItems.ITEMS.register(context.getModEventBus());
        ModItems.TABS.register(context.getModEventBus());
        BandPackets.register();

        // Storage and messaging first: their join handlers fill the caches the others read.
        MinecraftForge.EVENT_BUS.addListener(NetworkConfig::onAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(Storage::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(Storage::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, Storage::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(Storage::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(Storage::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(Messenger::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(Messenger::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(Messenger::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(Messenger::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(Messenger::onServerTick);

        MinecraftForge.EVENT_BUS.addListener(Scheduler::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(PendingLandings::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.SeasonResets::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(PendingLandings::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(PendingLandings::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(Teleports::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, Teleports::onHurt);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.mrgregles.bsp_teleport.portal.PortalChooser::onHurt);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.portal.PortalChooser::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.mrgregles.bsp_teleport.portal.PortalWarmup::onHurt);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.portal.PortalWarmup::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(Teleports::onDeath);
        MinecraftForge.EVENT_BUS.addListener(Teleports::onLoggedOut);
        // B34: a paid move to another server is watched until the player has gone, and given back when they have not.
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.PaidTrips::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.PaidTrips::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.PaidTrips::onServerTick);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> com.mrgregles.bsp_teleport.teleport.PaidTrips.clear());
        // B39: a player without access is refused during the login, so the proxy sends them on with no switch.
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.access.LoginCheck::onNegotiation);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> com.mrgregles.bsp_teleport.access.LoginCheck.reset());
        // T90: moves a start-event listener held (D212 to D216).
        com.mrgregles.bsp_teleport.teleport.HeldMoves.install();
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.HeldMoves::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.HeldMoves::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> com.mrgregles.bsp_teleport.teleport.HeldMoves.clear());
        // T89: the API's copy of warps and spawns belongs to the world that just closed.
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> com.mrgregles.bsp_teleport.data.ApiSnapshot.clear());
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TeleportService::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(TeleportService::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(TeleportService::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.NetworkSpawn::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, com.mrgregles.bsp_teleport.teleport.NetworkSpawn::onRespawn);
        // PR20: a player reset while dead is placed at the network spawn after their respawn.
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.teleport.PlayerResets::onRespawn);
        MinecraftForge.EVENT_BUS.addListener(TeleportRequests::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.team.TeamTeleports::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.team.TeamTeleports::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.team.AllyTeleports::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_teleport.shop.AccessShops::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(Portals::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(Portals::onServerTick);
        // Access runs after storage (HIGH) and the landing (normal) have had their say on login.
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, AccessService::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(AccessService::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(AccessService::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(AccessService::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(AccessService::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(TeleportCommands::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(AdminCommands::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(AdminCommands::onPermissionNodes);
        BspCore.init();
        RegionGuard.init();
        BspInventorySync.init();
    }
}
