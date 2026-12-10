# BSP-Teleport 3.10.1 - 2026-12-10

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Works with 3.10.0 clients and servers (the network protocol is unchanged, 12); only the servers need it.

## Changed

**Built against BSP-Region Guard 0.11.1.** Nothing changes in game: the Region Guard features BSP-Teleport uses (region flags, edge links, triggers, and `/back` out of a mine) work as in 3.10.0. Region Guard stays optional, and `/back` out of a mine still needs Region Guard 0.9.0 or newer.

# BSP-Teleport 3.10.0 - 2026-12-08

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. **Update clients and servers together:** the band's network protocol changes (12), so a 3.9.x client cannot join a server on this version, or the other way round.

## Fixed

**Rank rules are picked from your LuckPerms ranks, not typed.** On a warp's rules (the admin panel) and a portal's ACCESS tab, choosing RANK now shows every LuckPerms rank as a button, each track in its own order, then the ranks on no track. Click a rank to add it, click it again to remove it. A rank whose higher ranks inherit it says "(and above)". A rule naming a rank LuckPerms doesn't have shows "Not in LuckPerms" in red, and the server refuses a rank that doesn't exist and names the closest one. Before, a typo locked every player out without a word. Without LuckPerms on the server, the text box stays as before.

# BSP-Teleport 3.9.4 - 2026-11-29

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Works with 3.9.x clients and servers (the network protocol is unchanged); only the servers need it. The `/back` fix below needs BSP-Region Guard 0.9.0 or newer; with an older Region Guard, or none, `/back` works as before.

## Added

**Open or close every portal on a server at once, from the console too.** `/bsptp portal all close` holds every portal on this server shut, whatever its mode, and the hold stays through a restart. `/bsptp portal all open` lifts it, and each portal goes back to its own setting: a portal closed by hand stays closed, and a clock portal follows its hours. `/bsptp portal list` and `/bsptp portal <name> open|close|lock|unlock|info` now work from the server console and command blocks, so a restart schedule can close the portals before a restart and open them after. The list quotes names with spaces, ready to paste.

## Fixed

**The admin portal list no longer shows working portals as down.** After a restart, a portal nobody had gone near could show as "down, closed" until someone went to it, although it worked. Each server now keeps its portals' chunks loaded (not ticking), so their state is always current. Admins who would rather not keep the chunks loaded can turn off `portals.keepLoaded` (the panel's "Keep portal chunks loaded"). The server then re-checks a portal nobody is near whenever another server comes up or goes down, and every 5 minutes. A portal whose destination server really is down still shows as down, and closes as before when "close when down" is on.

**`/back` never leaves you inside a mine that has reset.** If you left a server from inside a Region Guard mine (a teleport out, the server shutting down and moving everyone, or dying there), `/back` took you to where you stood, and once the mine had refilled you were stuck inside solid blocks. Now `/back` takes you to the mine's back warp, which admins set with `/rg mine backwarp`, or to the mine's reset spawn when it has none. `/back` is still free.

# BSP-Teleport 3.9.3 - 2026-11-24

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer; the season reset needs BSP-Core 1.24.2 or newer, and only the servers need it. Works with 3.9.x clients (the network protocol is unchanged). Update every server to 3.9.3 before the first season reset: a server still on an older BSP-Teleport treats it as a full reset when it hears of it and deletes every home, the new season's too.

## Added

**BSP-Core's season reset reaches BSP-Teleport.** When an admin starts a new season with `/bsp season reset`, BSP-Teleport starts every player over on the whole network: every home, server and region access grant, `/back` spot, cooldown and logout spot goes, and so do open tpa requests and teleports in progress. Each player starts the new season at the network spawn when they log back in, or at their next login if they leave before the move. A player who arrives on a server by a teleport is left where they landed. Warps, portals, access token settings, names and the tpa ignore stay. A plain season end, or a full reset, works as before. With an older BSP-Core nothing changes.

# BSP-Teleport 3.9.2

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer; the player reset needs BSP-Core 1.23.0 and only the servers. Hiding coordinates from a stream needs only the client, with BSP-Server Utilities 0.22.0 or newer. Works with 3.9.0 clients and servers (the network protocol is unchanged).

## Added

**BSP-Core's player reset reaches BSP-Teleport.** When an admin resets a player with `/bsp player reset <name>`, BSP-Teleport forgets them on every server: their homes, server and region access, `/back` spot, cooldown, logout spot, tpa ignore and open tpa requests. Their next login counts as their first on the network, so they start at the network spawn. A player online during the reset is moved there a few seconds later, or after their respawn if they are dead. Warps and portals stay. With an older BSP-Core nothing changes.

**Coordinates hidden from a stream.** With BSP-Server Utilities' Streamer Mode on and "Teleport band: coordinates" or "Portal screen: position" hidden, the stream shows the band and the portal screen with `• • •` where the x, y, z would be, instead of hiding the whole screen. The card you get on stepping into a portal with several destinations hides a position destination's x, y, z the same way. Server and world names stay. Your own window still shows the numbers. Without BSP-Server Utilities nothing changes.

# BSP-Teleport 3.9.0

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Works with 3.8.x clients and servers (the network protocol and the Redis channel are unchanged); only the servers need it. Other mods see API version 3.

## Added

**Warps and spawns for other mods.** Other mods can now list every warp on the network, portal warps included, and find a server's `/setspawn` point. Both can be read from any thread. BSP-Server Utilities' staff web panel uses them to move a player to a warp or a server's spawn. `docs/API.md` now also says exactly what a forced teleport to another server does and skips. A `/setspawn` now tells the other servers at once.

**Other mods can ask before a teleport.** Walking across a world's border into the next server, and the other Region Guard triggers that move a player to another server, now tell other mods first, like every other teleport, so they can stop it. A mod can also hold a teleport for up to 30 seconds while it asks the player, then carry it on or drop it. BSP-InventorySync uses this to warn a player who is about to leave a server carrying a Compact Machine whose room is there.

## Fixed

**A teleport to another server no longer lands you at your totem while it is being stolen.** When the server you arrived on saw your totem there under attack, it said "nothing can take you within 150 blocks of it" and then landed you there anyway, unless the network spawn was on that server. You now go to that server's own spawn point, the network spawn when it is on that server, or else the world spawn.

**A move to your own server, with its name in a different case, stays on this server.** It used to ask the proxy to send you to the server you were already on.

# BSP-Teleport 3.8.1

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Works with 3.8.0 clients and servers (the network protocol is unchanged); only the servers need it. The grid on the MAP tab needs BSP Region Guard 0.7.0 or newer on every server, with its shared storage on.

## Changed

**The MAP tab's grid fills in.** With BSP Region Guard 0.7.0, the MAP tab reads the network's border links and draws the worlds as a grid joined where their borders meet, with each world's border size. With an older Region Guard, or none, every server still shows off the grid as in 3.8.0. A changed link shows the next time the tab opens. A server taken off the network keeps its tile until its rows are removed from Region Guard's shared tables.

# BSP-Teleport 3.8.0

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Needed on the client and the server, and both must run this version (the network protocol changed for the map).

## Added

**MAP tab on the band.** A new tab between TEAM and MORE shows the network's worlds as a grid of squares joined where their borders link (BSP Region Guard's edge links), each with its border size. A crossing to the far side of the grid, on any side, is a half square that fades out, named like "Frostwarf south". Servers off the grid float beside it: a gold line when there are warps there you can use, a violet line for a portal. Servers nothing leads to are listed under NO ROUTE. Your own server has a gold edge, and a world you have no access to shows the token it needs in red. Click a server to see its size, who is online and where its borders lead, or how to get there. Two new server settings: `map.hiddenServers` leaves servers out, `map.firstServer` picks the world drawn top left. Until BSP Region Guard shares its edge links, every server shows off the grid.

# BSP-Teleport 3.7.1

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Works with 3.7.0 clients and servers (the network protocol is unchanged); only the servers need it.

## Fixed

**Admins see warp prices.** Admins and operators travel to warps free, and the band then showed their warps and Spawn as having no price. The band and `/warp` now show every warp's price to them as well; they still are not charged.

# BSP-Teleport 3.7.0

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Needed on the client and the server, and both must run this version (the network protocol changed for the Spawn price).

## Changed

**More rows on the band before it scrolls.** The band is a little taller and its rows a little slimmer: HOMES shows 8 homes (was 5), WARPS and PLAYERS 9 (were 6), and TEAM 8 teammates (was 5). A thin scroll bar shows when there are more, and the mouse wheel stops at the last row.

## Fixed

**Spawn pays the spawn warp's price.** When the network spawn is a warp with a cost or rules (open hours, items, money), `/spawn` and the band's Spawn key now go through them like the warp does, instead of going there for free. The Spawn key on MORE shows the price, gold like a priced warp, and dims when you cannot pay. A server's own `/setspawn` point, used while there is no spawn warp, stays free. New players and respawns still land at spawn for free.

**Store credit pays a warp's own cost.** Since 3.6.1 store credit paid a warp's PIECES rules but not the warp's own price in pieces: a player with credit and too little in the bank was refused, and the band greyed the GO key. Both now count the credit with the bank.

# BSP-Teleport 3.6.1

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer; store credit needs BSP-Core 1.14.0. Works with 3.6.0 clients and servers (the network protocol is unchanged).

## Added

**Store credit pays teleport prices.** With BSP-Core 1.14.0, a store credit ticket marked for teleports pays every price in pieces (warps, portal and warp rules, access tokens) before your bank, within the ticket's time limit. Chat says what paid: "Paid 500 pieces with store credit (Teleport Pass: 500 pieces left)." or, when it splits, how much came from the ticket and how much from the bank. A player with credit and an empty bank is not refused. A move that does not happen gives the credit back to the ticket, not to the bank. Coin prices are paid in coins as before.

# BSP-Teleport 3.6.0

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer. Needed on the client and the server, and both must run this version (the network protocol changed). BSP-Region Guard is optional, as before.

## Added

**Buy access where you are refused.** A player who tries to enter a server they have no access to (through a world edge, a portal, a warp, the band's server switcher or `/rtp`) now gets a small Access Shop window with one card for the token they need: a Rent / Full switch, the price, their pieces and coins, and BUY. Use now grants the access and carries on with the trip at once; Take token puts the token in the inventory. Tokens with no price still show the old "Access needed" banner.

## Changed

**Token prices are set once, on the token.** The admin panel's TOKENS tab now sets each token's prices under the picked token: rent on or off with its length (typed as 7d, 1d 12h or 36h, or stepped a day at a time) and price, and full access on or off with its price, each in pieces or coins. Every Access Shop and the new window use these prices. Shops only choose which tokens they sell and whether they sell rent, full access or both. **Shops built before this version lose their prices:** nothing is for sale until an admin prices the token on the TOKENS tab, and until then shops show "No price set". Also `/bsptp access token <n> price rent|full <amount> pieces|coins` and `price rent|full off`.

## Fixed

**Region Guard edges and triggers sent players without access across.** A move to another server from a Region Guard edge link or trigger was not checked for access before leaving: the player crossed, was bounced to the lobby and saw the "Access needed" banner, if it survived the switch. The check now happens before leaving, so the player stays put and gets the window above.

# BSP-Teleport 3.5.5

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.1 or newer, on every server of the network. The network protocol is the same as 3.5.0, so 3.5.x clients and servers work together.

## Fixed

**Extra Homes and Swift Travel were lost on the spawn hub.** On a server without your totem (the spawn hub, say), your totem's Extra Homes and Swift Travel levels counted as zero: the band showed "Homes 4 of 3" with homes locked, and the cooldown was the full one. With BSP-Core 1.10.1 on every server, the levels of your totems on the network's other servers count everywhere, and drop within seconds when such a totem is broken or stolen.

# BSP-Teleport 3.5.4

Minecraft 1.20.1, Forge 47.4, Java 17. Requires BSP-Core 1.10.0 or newer. The network protocol is the same as 3.5.0, so 3.5.0 and 3.5.4 clients and servers work together; update the client for single player.

## Fixed

**Single-player and LAN worlds crashed.** Joining a single-player or LAN world with 3.5.0 crashed the game on the first tick ("Illegal classload request for ...ServerGamePacketListenerAccessor"). Dedicated servers were not affected.

**Random teleport showed where it was off.** The band's MORE tab offered a random teleport on servers where `randomTeleport.enabled` is false. It now lists only the servers where it is on, and "Random on this server" only when it is on here and you are in one of its random-teleport worlds.

# BSP-Teleport 3.5.0

Minecraft 1.20.1, Forge 47.4, Java 17. Needed on the client and the server, and both must run this version (the network protocol changed). Requires BSP-Core 1.10.0 or newer (alliances). BSP-Region Guard (0.1.0 or newer, built against 0.5.0), BSP-RankUp, BSP-InventorySync and LuckPerms are optional.

## Added

**Send everyone to one server.** `/tpall to <server>` sends everyone on every server of the network to that server's spawn (its `/setspawn` point); players already there stay put. `/tpall to <server> <x y z> [world]` lands everyone on that spot instead, players already on that server too (world defaults to the overworld; `nether` and `end` work as short names). The admin stays where they are, and `/back` takes everyone home after. Both work from the server console too.

**The Access Shop.** A new admin-placed block, two wide and two tall in the steel of BSP-Core's Trade Post, that sells access tokens. Its screen shows a message the admin sets and the coins of the first tokens it sells. A player with no main server who clicks it first gets the free main-server pick; after that it shows tabs for Servers, Portals and Warps with a card per token: switch between Rent and Full, see the price in pieces or coins, and BUY. The purchase asks Use now (the access starts at once) or Take token (the token goes into the inventory to use, trade or gift later). Full access and the main server show as owned; rent can be bought again for more time. An admin's SETTINGS key sets the shop's name and message and lays out each tab in a grid of slots, each with a rent price and hours and a full price, in pieces or coins. Every shop has its own list, and Copy from takes another shop's list and message on the same server.

**Ally teleports.** With BSP-Core's alliances, the band's TEAM tab gets a MY TEAM / ALLIES switch when your team is in an alliance. ALLIES lists every player of the allied teams with their team's name in its colour, where they are (here, or on another server, with the dimension), and their coordinates only when their team shares them. ASK (or TELEPORT on the ALLIES page of BSP-Core's Team screen) asks the ally first: they see "Ally Wren (Blue Herons) wants to teleport to you. [Accept] [Deny]" and have 30 seconds, also through `/tpaccept` and `/tpdeny`. A player who ignores requests is not asked. After an accept it is a team teleport: cooldown, warm-up, access, zones, the thief block and no landing within 150 blocks of a running steal, across servers too, with no price. Nobody stealing a totem can ask or be visited, and an alliance that ends cancels a waiting ask or warm-up.

**Portals with several destinations.** A portal may now lead to up to eight places: warps, portal warps, other portals, random spots and positions, each with a label the admin may set. The core screen's DESTINATION tab lists them on the right; pick on the left and press ADD. One destination works as before. With more, a player stepping in gets a card naming the portal and its destinations, picks one and goes, or cancels and steps back out. While the card shows the player is held still and cannot open the inventory or act; being hurt or waiting 30 seconds ends it; a cancel applies the portal's cooldown so stepping out does not fire the field again. Destinations that are down are listed greyed with the reason; destinations on a server the player may not enter say so and name the token. A portal that lists another portal leads to it one way; two portals listing each other are the old two-way link, and old link ids convert by themselves. The panel's PORTALS tab sums a row up as "3 destinations: Market, Arena, +1" and the map draws an arrow to each portal a portal leads to. Commands: `/bsptp portal dest add|del|label|clear|list`. Config `portals.maxDestinations`.

**Faster inventory sync on server switches.** With BSP-InventorySync installed, a player leaving for another server has their inventory save started just before the switch instead of at the logout, so the arriving server has it ready and the arrival freeze is shorter. Optional: without BSP-InventorySync nothing changes.

**Back portals.** A new destination kind, Back, sends each player to the spot `/back` would take them to: where they last teleported from, or where they died. Alone on a portal it makes a way home for everyone; among other destinations it is one wide key across the top of the chooser card. A player with nowhere to go back to, or whose spot is on a server that is down, stays and is told why. Back also checks the landing like `/back` does (Region Guard flags, Anti Totem zones, server access). Command: `/bsptp portal dest add back [label]`.

**Portal warm-ups.** A portal may make players wait up to 30 seconds in the field before going: set it under the cooldown on the Open/close tab or with `/bsptp portal warmup <seconds>`. The player is held still where they stepped in while a box at the top of the screen counts down; crouching or being hurt cancels it. Coins are taken only when the player actually goes. Off by default, and players who may skip warm-ups skip this one too.

**Open hours for portals and warps.** A Real clock portal may now open for up to four stretches a day instead of one (for example 15:00 to 17:00 and 03:00 to 05:00); the Open/close tab draws the day as a bar with the open hours lit and a gold mark at the server's time, lists the stretches with an x to remove each, and says whether it is open now. Warps (and portals) get a new **Time** rule with the same hours: outside them players are told "Closed now. Opens at 03:00 (Europe/London).", the band shows OPEN or OPENS 03:00 on the warp's row, and a portal entry leading to the warp is greyed in the chooser. Stretches that touch are joined, a second Time rule joins the first, and a warp that closes during a warm-up refuses the move without charging. Every day has the same hours; the zone is `portals.timeZone`. Command: `/bsptp portal mode realclock 15:00-17:00 03:00-05:00` (the old `15:00 17:00` form still works). Old Real clock portals keep their one window.

**Random teleports and the world border.** A random teleport now draws its spots only from the part of its ring that lies inside the border (Region Guard's, or the vanilla world border when it has been set), so a ring larger than the map no longer wastes its tries and ends in "no safe spot". New setting `randomTeleport.useBorder` (off by default, also on the panel's SETTINGS tab): on, the whole border is the range and `maxRadius` is ignored; `minRadius` still keeps players away from spawn.

**Portal names.** A new Portal Core is named after its server and the next free number on the network (BSP-Spawn-1, BSP-Frostwarf-2, ...), and no two portals may share a name, so pickers and `/bsptp portal <name>` always find the right one. The name and a Rename key now sit at the top of the core screen's DESTINATION tab.

**Network spawn.** `/bsptp setnetworkspawn` saves the network spawn where you stand: one shared warp (the one `spawn.globalWarp` names, or `spawn`). Players new to the whole network are sent there once their first login settles, on whichever server it is. A first visit to a server, and a respawn with no bed or anchor, go to that server's own `/setspawn` point, or to the network spawn when it is on that server; neither ever moves a player to another server.

**Warp and portal costs in pieces.** A warp's cost, and a portal's or warp's money rules, may now be paid in Shatter Pieces from the bank instead of Shatter Coins carried. On the panel's WARPS tab the cost key opens the cost strip with Pieces and Coins to choose from, and the key then reads `250c` or `50,000p`; the rules lists on the core screen's ACCESS tab and on a warp's rules get a **Pieces** rule beside Coins. New warp costs start in pieces; warps and Coins rules set before keep charging coins until changed. The band shows "50,000 pieces" or "250 coins" on each warp and greys GO when the player's bank or pockets are short. On a network the bank answers a moment after the warm-up ends and the move waits for it; if the money cannot be taken, nothing is taken and the player stays. Admins and operators still pay nothing.

## Fixed

**Portals that no longer exist.** Each server now checks the portal list for its own portals at start and every few minutes, and removes any whose core is no longer there, so pickers stop offering portals that lead nowhere. `/bsptp portal <name> forget` removes one by hand (for a server that is gone for good).

**No more kicks when walking into a portal to another server.** A client still walking when the proxy switch began could be thrown out with "Can't serialize unregistered packet". Every move to another server now holds the player still for one second with their movement keys off before the switch starts (`network.departureHoldTicks`, 20).

**Deleting a home asks first.** DEL on the band's HOMES tab now opens a box asking "Delete the home Base?" with Yes and No, like deleting a warp on the admin panel, so a home cannot be removed by a stray click. Esc or No keeps it. `/delhome` is unchanged.

**/spawn goes to the network spawn.** `/spawn` and the band's Spawn now take players to the network spawn (the warp `spawn.globalWarp` names, or `spawn` when that is empty), across servers if needed. Before, an empty `globalWarp` made each server's `/spawn` use its own `/setspawn` point, which is usually at that world's spawn. A server's own point is still used by `/spawn` while no network spawn is set, and still decides first visits and bedless respawns there.

**Refused at the door instead.** A player without access to a server is now refused while still logging in to it, so the proxy sends them on (BSP-Velocity Additions sends a refused first join to spawn) with no server switch at all; they are told "You have no access to BSP-Moongrove." Admins, rented and main servers are let in as before. This needs LuckPerms' Forge edition to tell admins apart before the login; without it, or when the database or LuckPerms is slow to answer, the player is let in and moved off after the login as before. New setting `access.refuseAtLogin`, off by default: behind Ambassador the refusal reaches the player after the Forge handshake has begun, and the proxy drops them ("Connection reset") instead of sending them on. Leave it off on networks that use Ambassador.

**Set home no longer moves a home without asking.** Setting a home under a name already in use (an empty name box means `home`) moved that home without a word. The band's Set home strip now asks "Move base here?" with MOVE and KEEP, and `/sethome` asks in chat with a [Move it here] key (`/sethome <name> confirm`). With every home slot used, a new name no longer just says no: the band offers a key per unlocked home to replace, and chat lists them (`/sethome <new> replace <old>`). The new home takes the replaced home's place in the list; its icon and description are not kept.

**Kicked when sent off a server you have no access to.** A player who logged in to a server they may not enter was switched to the lobby about four seconds after the login, often while their client was still loading, and kicked with "Can't serialize unregistered packet"; the proxy then sent them back to the same server, so they could not get on at all. Every switch right after a login now waits until the client is in the world, then `network.switchGapSeconds` (3) more, and a move the server makes on its own (the access bounce, a new player's first trip to the network spawn) waits `network.placeGapSeconds` (10, new).

**/tpnow after a refused /rtp.** Paying with `/tpnow` after `/rtp` was refused for the cooldown now searches for a random spot and takes you there; before, it took the price and left you where you stood. With `/rtp <server>` it asks that server for the spot. The price is taken with the move, so a search that finds nothing costs nothing.

**No charge for a move that does not happen.** A warp's cost, a portal's or warp's money and item rules, and the `/tpnow` price are now given back when the move fails: a missing world, a switch to another server that never goes through, or a crash or disconnect before the switch starts. On the same server it is given back at once; for another server the payment waits until the player has left through the proxy, and comes back if they are still here 45 seconds after the switch was asked (or a minute after paying when the switch never started). A player who is already gone gets the pieces back in the bank, the coins as pieces at the bank's rate, and any used-up items at their next login on that server. The warm-up's cooldown is taken back as well. `/tpnow` now takes its price together with the move at the end of the warm-up, so a cancelled warm-up costs nothing and the cooldown stays.

**Paid warps on the band.** GO on a warp you cannot pay for used to do nothing. It now tells you what the warp costs and what you are carrying; coins must be in your inventory.

**Warp cost on the admin panel.** Each warp's row now has a gold key showing its cost, or FREE, in place of the small minus and plus keys. Press it and type any amount in the strip at the bottom; 0 makes the warp free.

**Warp names in tab completion.** `/warp` now offers only the warps you may use, so restricted warps and portal warps are no longer listed to players who cannot reach them.

**No way round server access.** A player who reached a restricted server without access (the proxy's `/server`, their last server on login, rent running out) was "sent to the lobby", and with no lobby set that meant the same server's spawn, so they stayed. They now go to the lobby, their main server, or the first open server that is up, and are disconnected only when nowhere else is up. A server with access on and no lobby warns at start.

**One switch for the network.** On servers sharing the database, the restricted server list now turns access on everywhere: a server whose own `access.enabled` was left off still checks players leaving for a restricted server. To turn access off for the whole network, un-restrict every server on the panel's NETWORK tab.

**Bring works across servers.** Bringing a player, or everyone, from another server put them at the admin's coordinates on their own server, often in the air. They now come to the admin's server, beside the admin.

**Free warps for admins.** Admins and operators no longer pay a warp's cost; the band shows those warps as free to them.

**Config edits stick after `/bsptp reload`.** After a reload, later edits to `bsp_teleport-server.toml` were ignored until the next reload, and a change on the panel's SETTINGS tab wrote the old values back over them (for example `suppressJoinLeaveMessages` turned itself off again). The reload now re-reads the same file Forge watches.

**Back after dying.** After a death without a bed, the move to the server's spawn point saved Back as the spot vanilla had respawned you at, often in the air, so Back dropped you from there instead of taking you to where you died. Moves the server makes on its own (that respawn fix, the first placement on a server, an access bounce) no longer change Back.

**No more waking up inside a portal.** A player who crashed or lost the connection while going through a portal, or whose switch failed, logged in again standing in the portal's field. They are now moved in front of it (behind it, or a few blocks out, when something such as their totem is in the way), so they can walk off and the portal does not catch them again.

**Players' servers are private.** The band's PLAYERS tab and teleport requests show which server a player is on only to their teammates and to admins. The list is sorted by name.

**Coins.** A warp with both a cost and a coin rule now asks for one total and takes nothing unless all of it can be paid; rules are checked again when the warm-up ends; `/tpnow` charges only once the teleport has started; a portal checks its landing world before charging. Setting an existing warp again keeps its icon, rules and portal-only setting.

**Smoother servers.** Redis messages are sent from their own thread; a random teleport loads at most four new chunks per search and remote requests are limited; portal change notices are grouped; access data is only sent when it changed; the TEAM tab cannot be refreshed faster than every 3 seconds; fewer database round trips; the cooldown reaches the next server before the player does.

**Screens.** Long names and help lines are cut to fit everywhere, keys no longer cover text, the band's title no longer sits on its tabs, and the access icons sit above the hunger bar.
**The core screen.** Buttons and lines that showed internal names ("screen.bsp_teleport.portal.add" and others) now read in plain English, and so do the keys on the destination card. The screen is larger with smaller text, long names are cut to fit instead of running off the panel, the picked destination is spelled out in full under the picker, and the portal picker scrolls.

**Permissions on plain Forge servers.** Permission nodes (restricted warps, the bypass nodes, rank and permission rules on portals and warps) are now asked of LuckPerms' Forge edition directly. Before, they were only asked through Bukkit, so on a Forge server only admins passed them. Mohist servers are unchanged.

**Single player.** In a single-player or LAN world the mod no longer tries to reach the network the modpack's config names: no MySQL, Redis or proxy, the admin panel's NETWORK tab is greyed out, and commands that need another server say so. Before, the world borrowed a network server's name and froze for seconds at a time trying to connect.

**No freezes while Redis is away.** Sending a network message no longer waits for Redis on the game's thread; the connection is retried in the background and messages are kept for a few seconds meanwhile.

**Admin panel and screens.** "Send everyone to..." only shows when another server is up and always has Cancel; keys are sized to their capital-letter labels so text no longer spills out of them; the panel's status lines are cut to fit.
**/back after a portal trip.** `/back` used to remember the spot inside the portal you left by, so it could throw you straight back through. It now remembers the spot in front of that portal, and any landing inside a portal's field no longer fires it until you walk off.

**Database and Redis passwords no longer reach players.** Forge sends every server config file to each player who joins, so the passwords in `bsp_teleport-server.toml` could be read by anyone on the server. The database and Redis connection (host, port, database, user, password, table prefix, SSL; Redis host, port, password, TLS, database) now live in `config/bsp_teleport-network.toml`, which is never sent. Settings still in the server file are moved there at the next start (or at `/bsptp reload`) and cleared; a value already in the new file wins, and the log names what moved without showing a password. `storage.mode`, `redis.enabled`, `redis.cluster` and `network.serverName` stay in the server config. Admins: clear the passwords from any `defaultconfigs/bsp_teleport-server.toml`, keep the new file out of the client pack, and change both passwords once every BSP mod is updated.

**MySQL on plain Forge servers.** On a Forge server (not Mohist) the shared storage could not find a MySQL driver, so homes, warps and cross-server landings stayed on each server. It now uses the driver inside BSP-Core's full jar. Mohist servers are unchanged.

# BSP-Teleport 0.2.0

Minecraft 1.20.1, Forge 47.4, Java 17. Needed on the client and the server. Requires BSP-Core 1.3.0 or newer; the Home Servers board on BSP-Core's Score Screens needs BSP-Core 1.4.0, everything else runs on 1.3.0. BSP-Region Guard (0.1.0 or newer, built against 0.2.0) and BSP-RankUp are optional.

## Added

**Team teleports** (BSP-Core's team system)
- A TEAM tab on the Teleport Band, between PLAYERS and MORE: a banner in the team's colour with the leader and the member and online counts, then one row per teammate with where they are: "here", "on <server>", or "offline, seen 2 h ago". GO takes you to a teammate on this server or on any other server in the network.
- BSP-Core's Team screen gains a TELEPORT key on every online teammate's row; this mod carries it out, with the same rules.
- Team teleports are plain teleports with the team as the target list: no cost, no request, the teammate sees "X is teleporting to you." Cooldown, warm-up, Region Guard flags, Anti Totem zones and server access all apply. In addition a team teleport refuses any spot within 150 blocks of any running steal on the network, whoever owns the totem, so a team cannot pour in behind a friend who started a raid.
- The tab refreshes every five seconds while open, and at once when the team changes on this server.

**Join and leave lines behind the proxy**
- Config `network.suppressJoinLeaveMessages` (off by default). On, this backend prints no "X joined the game" or "X left the game" for any login or logout, so a proxy plugin that announces real joins and leaves for the whole network (BSP-Velocity Additions) is the only voice. Other mods' and plugins' lines during login still show; nothing else about login changes.

**The Home Servers board on BSP-Core's Score Screens**
- With the access system on, this mod registers a "HOME SERVERS" board that BSP-Core's Score Screens can show on their own or in rotation with the leaderboard: one row per restricted server with its Access Token as the icon and "N home, F full, R renting". The same numbers as the Access Board, in BSP-Core's own looks.

**For developers**
- A Forge GameTest harness (`./gradlew runGameTestServer`) with mock players; the first tests cover the join and leave lines.

## Fixed

- **Landing after a kick during a server switch.** A player kicked by the proxy while switching servers used to lose their landing, and could be put at another server's coordinates on rejoining. The landing now waits in the shared table until it has actually been applied, and only the server it names applies it, so rejoining within two minutes lands you where you were going.
- **"Redis messaging on ... (not listening)" at start.** The start-up line was printed before the Redis subscriber had connected and always read "not listening". The subscriber now reports its real result: "Redis listening on ..." or "Redis not reachable at ... (reason)".

## Changed

- Requires BSP-Core 1.3.0 or newer (was 1.2.0). Compiled against BSP-Region Guard 0.2.0; 0.1.0 is still accepted, the API is unchanged.
- The throwaway `/bsptp spike` test commands are gone.

# BSP-Teleport 0.1.0

First release. See the file's own changelog on CurseForge for the full feature list: the Teleport Band, homes, warps, spawn, back, random teleports, requests, the BSP raid rules, the admin panel, portals with hangar doors, server access with Access Tokens, rules on portals and warps, admin tools, MySQL and Redis storage, and the API for other mods.
