# BSP Teleport API

Other mods compile against the package `com.mrgregles.bsp_teleport.api` only. Everything outside it may change without notice.

```java
BspTeleportApi api = BspTeleportApi.get();   // available from the mod constructor on
```

`BspTeleportApi.API_VERSION` is raised whenever a method is added or changed. It is **3**. Version 2 added `warps()` and `spawn(server)` (and the record `WarpInfo`). Version 3 added, on `TeleportStartEvent`, the kind `REGION` with `cause()`, `defer()` with `HeldMove`, and `resumed()`. Check it before calling them when your mod may meet an older BSP Teleport.

## Forced moves

These skip warm-up, cooldown, cost and region checks. They are for rules that have already decided the player must move (Region Guard triggers, admin tools). Every move first records where the player was, so `/back` brings them home afterwards: evacuate a server with `sendAllToServer` or a `teleport` loop, and once it is back up the players return themselves.

| Call | What |
|---|---|
| `serverName()` | this server's name in the proxy (config `network.serverName`) |
| `teleport(player, destination)` | move to a `Destination(server, world, x, y, z, message)`; empty `server` or this server's name (any case) means a local move (dimension change allowed); another server sends the player through the proxy and lands them on arrival |
| `sendToServer(player, server)` | proxy move only; the target server decides where they appear |
| `sendAllToServer(server)` | every player on this server; usable from `ServerStoppingEvent` |

### What a `teleport` to another server does

A forced move across the network. It does not:
- charge a cost, run a warm-up or start or check a cooldown;
- ask Region Guard's `teleport-out`, `teleport-in` or `set-home` flags;
- fire `TeleportStartEvent`, or check access to the target server before leaving.

In order, it:
1. records where the player was for `/back`;
2. waits out the switch gap when the player logged in only seconds ago (`network.switchGapSeconds`; the call returns true at once and the move runs by itself later);
3. writes the landing (see Cross-server landings) and shows the destination's message;
4. holds the player still for `network.departureHoldTicks` (1 s by default), then dismounts them, tells BSP-Core and BSP-InventorySync, and asks the proxy to move them.

On arrival:
- **Raid rule:** a landing read from the shared table is checked against the target server's live raids. A landing within `raid.homeDistance` of the player's totem being stolen goes elsewhere on that server, with the raid message: its own `/setspawn` point, else the network spawn warp when that is on that server, else the overworld's world spawn (also when the first is inside the raid too). A landing announced through Region Guard's message store (no shared database) is not checked.
- **Access:** with the access system on, a player who has no access to a restricted target server is sent on to the lobby by that server's arrival check, as for any arrival. Admins pass.
- **Protection:** the destination's `protect` seconds, else the config's `teleport.invulnerableSeconds`. A landing inside a portal's field does not fire the portal until the player steps off.
- A destination on this server (empty `server`, or this server's name in any case) is a plain move here, with no raid check.
- In single player every destination is in this world.

`Destination(server, world, x, y, z, yaw, pitch, message, protect)`; the six- and eight-argument constructors keep the player's facing and use the config's arrival protection (`protect` = -1); `withProtect(seconds)` asks for a set number of seconds (Region Guard trigger landings get 3). `serialize()` / `parse(String)` give the wire form `server;world;x;y;z;yaw;pitch;protect;message`.

## Cross-server landings

A cross-server `teleport` writes the landing to the shared database (`storage.mode = mysql`, table `<prefix>pending`), dismounts them, tells BSP-Core the player is transferring, tells BSP-InventorySync to start saving their inventory (when loaded) and asks the proxy to move them; the target server reads the row when the player logs in and lands them. Rows older than `network.landingSeconds` are ignored. Without the shared database, the landing is announced through Region Guard's message store instead (kind `bsp_teleport.landing`) when Region Guard is present; without either, the player is still moved and appears wherever the target server puts them.

## Warps and spawns (API 2)

Both are safe to call from any thread. They read a read-only copy that the server thread rebuilds whenever a warp or a spawn changes, so a web panel can list them without hopping to the server thread. Do the move itself with `teleport` on the server thread.

| Call | What |
|---|---|
| `warps()` | every warp this server knows, sorted by name, as an unmodifiable `List<WarpInfo>`. With the shared database (`storage.mode = mysql`) that is every warp on the network, refreshed when any server changes one (Redis notice) and every 5 minutes; without it, this world's own warps. |
| `spawn(server)` | that server's `/setspawn` point as `Optional<Destination>`. `""` or this server's name, in any case, is this server. Other servers' spawns are known only with the shared database: read at start, every 5 minutes, and at once when a server runs `/setspawn`. Empty when the server has none or is unknown. |

`WarpInfo(name, position, restricted, icon, portal)`:
- `name`: the warp's name, lower case.
- `position`: a `Destination` whose `server` is always the warp's server name, never empty. `teleport` treats this server's name as a local move.
- `restricted`: a player needs `bsp_teleport.warp.<name>` to use it.
- `icon`: an item id, or empty for the default.
- `portal`: a portal warp, which only portals lead to. Players never see it in `/warps` or on the band.

A warp's cost and rules are left out: `teleport` is free.

The network spawn (the warp `spawn.globalWarp` names, or `spawn`) is an ordinary warp in `warps()` under its own name. `spawn(server)` never falls back to it. It is only ever the `/setspawn` point, the same one `/tpall to <server>` uses.

## Messaging

| Call | What |
|---|---|
| `messagingAvailable()` | whether Redis is configured (`redis.enabled`, needs `storage.mode = mysql`) and started |
| `publish(channel, payload)` | sends a line to every other server on the mod's Redis channel; false when messaging is off |
| `subscribe(channel, handler)` | `handler.accept(sourceServer, payload)` on the server thread for each line published on that channel by another server; one handler per channel |

The Redis channel is `bsp_teleport:<redis.cluster>:v1`. Its number is the message format's version, which changes only when the messages themselves change, not with `API_VERSION`, so servers on 3.8.x and later still talk to each other. BSP Teleport uses the same link for its own traffic: player lists, teleport requests and answers, home and warp cache invalidation, random-teleport requests.

## Events (Forge bus, `com.mrgregles.bsp_teleport.api.event`)

| Event | When | Cancel means |
|---|---|---|
| `TeleportStartEvent` | a player asked for a teleport (home, warp, spawn, back, random, request, `PORTAL` when they stepped into a portal (or chose a destination in one, Back included; with a portal warm-up it fires when the countdown starts and again when it ends), `TEAM` for a teammate from the band or BSP-Core's Team screen, `ALLY` for an ally after they accepted, or `REGION` when a Region Guard trigger moves them to another server); fired after the cooldown and region checks, before the warm-up; `player()`, `destination()`, `kind()`, `cause()`, `resumed()` | the teleport is refused; `setReason(text)` tells the player why. Or `defer()` holds it (below). |

Not fired for: forced API moves, admin moves, the access bounce, Region Guard's SHUTDOWN trigger and BSP-Core's cross-server Recall.

### Region Guard trigger moves (API 3)

A Region Guard trigger that sends a player to another server posts the event with kind `REGION`. `cause()` is `ENTER`, `EXIT`, `TIMER` or `EDGE` (walking across a world's border into the next server); it is empty for every other kind. Access is checked first (a player without access gets the pop-up, and USE NOW carries on into the event), then the event, then the forced move. A cancelled `REGION` move leaves the player where they are: at an edge Region Guard has already kept them inside the border. Its reason, if any, is shown.

### Holding a move (API 3)

A listener that wants to ask the player first calls `event.defer()`. The move is refused for now with no message, and the call returns a `HeldMove` (calling it again returns the same one):

| Call | What |
|---|---|
| `resume()` | carries the move on: it runs again from the start, every check included (cooldown, access, raid, region flags, portal rules), posts the event again with `resumed()` true, then the warm-up and the charges. A later check can still refuse it with its own message. False, doing nothing, when the hold is no longer live. |
| `drop()` | ends the hold without moving the player. Nothing was charged. |
| `isLive()` | true until the move is resumed or dropped, `HeldMove.HOLD_SECONDS` (**30**) pass, a newer move by the same player replaces it, or the player logs out or dies. Close a confirm screen once it turns false. |

`event.deferred()` says whether a listener held this post. Call the `HeldMove` methods on the server thread, after the event has returned. `resumed()` stays true on every later post of a resumed move (a portal's warm-up posts again at its end), so a listener that lets `resumed()` events through never asks twice. While a portal move is held, that portal does not try the player again. Resumed, the portal move goes even if the player stepped out of the field, as long as the portal still exists, with a warm-up holding them where they stand. Ended any other way, the portal waits until the player steps off its field.

30 seconds keeps a border crossing on Region Guard's ground spot, which it keeps for 60 seconds from the moment the player chose to travel.

Known gaps: a resumed `TEAM` move does not tell the teammate the player is on the way, and a resumed `ALLY` warm-up is not cut short when the alliance ends meanwhile (the ally check still runs before the move itself).

## Region Guard

When Region Guard is loaded, BSP Teleport listens for `RegionTriggerEvent` with a cross-server destination, whatever its cause (ENTER, EXIT, TIMER, SHUTDOWN, EDGE), cancels it and performs the move to the exact x/z given, with 3 s of arrival protection; same-server triggers are left to Region Guard. Teleports and homes ask Region Guard's `teleport-out`, `teleport-in` and `set-home` flags, and `/rtp` samples inside Region Guard's world border (shrunk by 16 blocks). Both mods must call this server by the same name: `network.serverName` here, `storage.serverId` there; a warning is logged at start when they differ.

**Mines and `/back` (B51, Region Guard 0.9.0, its API 11).** When BSP Teleport records a player's `/back` spot (at every move out, forced ones and the SHUTDOWN evacuation included, and at a death) and the player's body is in a mine's box (`mines().mineHolding`), the spot becomes the mine's back warp (`mines().backWarp`, matched ignoring capitals; `/back` stays free, whatever the warp's price or permission) or, with none set or one that no longer exists, the mine's reset spawn (`mines().spawn`). A mine refills while the player is away, and the spot where they stood would be solid. With a Region Guard older than 0.9.0 nothing changes. Region Guard itself moves a player who logs in inside a refilled mine to the mine's spawn.

## BSP-InventorySync

Optional, never compiled against. When `bsp_inventorysync` is loaded, every cross-server departure (teleports, `sendToServer`, portals, warps, homes, requests, bounces, admin sends) calls its `InventorySyncApi.beginTransfer(player, targetServer)` after BSP-Core has taken the player's totems and just before the proxy `Connect`, so the inventory save starts before the switch instead of at the logout and the arriving server finds the snapshot ready. The answer does not change the departure (false means the sync is off on this server or the player's data is still arriving), and a throw is logged and ignored. Nothing undoes a departure once it has started, so `cancelTransfer` is not called; BSP-InventorySync clears a leftover mark at the next logout. The start-up log says whether the mod was found. Every call goes through `compat/BspInventorySync`.

## BSP-Server Utilities (Streamer Mode)

Optional, never compiled against; client side (request SU-TP2). Server Utilities' Streamer Mode draws each frame's HUD and open menu twice, once into a clean picture OBS captures and once for the player. On every draw the band asks `com.mrgregles.bsp_server_utilities.api.StreamerMode.hidesNow("bsp_teleport:band_coordinates")`, and the portal screen and the portal chooser (the card a player gets on stepping into a portal with several destinations) ask `hidesNow("bsp_teleport:portal_coordinates")`; when the answer is true they draw `• • •` instead of the x, y, z (server and world names stay). The band hides the coordinates of the HOMES and WARPS rows and of allies on the TEAM tab's ALLIES side (the MY TEAM roster carries none); the portal screen hides its own position in the footer, a picked portal's position on the DESTINATION tab and a position destination without a label (shown as "Position • • •"). The chooser shows a position destination as "position • • •" in its label and in its "... on <server>" line (`PortalChoice.hidePositions` swaps the server's `message.bsp_teleport.portal.position_at` piece, so no network change). A label an admin typed is drawn as typed. The question is asked on every draw, in the player's own window too (where it answers false), because the first question with an id is how Server Utilities learns this mod hides that item itself; until then it hides the whole screen in the stream. The method is looked up once by class name, and a missing class, a different signature or a throw answers false. Every call goes through `compat/ServerUtilities`. The admin panel (`/bsptp admin`) is not covered.
