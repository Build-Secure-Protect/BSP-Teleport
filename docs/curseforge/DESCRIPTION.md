![BSP-Teleport](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/banner.png)

# BSP-Teleport

**Homes, warps, portals, team and ally teleports and server access across the Build Secure Protect network.** Every player gets a Teleport Band on their hotbar that takes them home, to a warp, to a friend, to a teammate, to an ally or to a random spot on any server in the network. Admins build walk-through portals with hangar doors, and sell access to servers, regions, portals and warps with Access Tokens from an Access Shop. Built around [BSP-Core](https://www.curseforge.com/minecraft/mc-mods/bsp-core)'s Shatter Totem: your totem travels with you, and nothing here can take you into a raid for free.

- Minecraft 1.20.1, Forge 47 or newer, Java 17. Needed on the client and the server, and both must run the same version.
- Requires BSP-Core 1.10.1 or newer. BSP-Region Guard, BSP-RankUp, BSP-InventorySync, BSP-Server Utilities and LuckPerms are optional and switch more on. Made to sit behind BSP-Velocity Additions on the proxy.
- Made for a Velocity network of Mohist backends with Proxy Compatible Forge, one MySQL database and one Redis. Plain Forge backends work too, using the MySQL driver in BSP-Core's full jar. Runs on a single server with no database too, and in a single-player or LAN world the network features switch off by themselves, whatever the config says.
- MIT licence, source on [GitHub](https://github.com/Build-Secure-Protect/BSP-Teleport).

---

## 1. Setting it up (admins first)

1. Put the jar in `mods/` on every backend and on every client, next to BSP-Core 1.10.1 or newer.
2. Start each server once. The config appears at `<world>/serverconfig/bsp_teleport-server.toml`, and the database and Redis connection at `config/bsp_teleport-network.toml`. That second file holds the passwords and is never sent to players (Forge sends the server config to everyone who joins); keep it out of any client pack.
3. On a network: `storage.mode = "mysql"` and `redis.enabled = true` in the server config, your database (BSP-Core's can be shared, the tables are prefixed) and Redis in `bsp_teleport-network.toml`, and `network.serverName` set to this server's Velocity name on every backend. Without a database the mod keeps everything in the world save and works on one server.
4. Behind BSP-Velocity Additions, set `network.suppressJoinLeaveMessages = true` on every backend so the proxy's one join line is the only one (more below).
5. Set `access.enabled = true` if you want the server access system, and `access.lobbyServer` to the network's main spawn server.
6. `/bsptp status` shows the storage and Redis state and whether Redis is listening; `/bsptp reload` re-reads the server config (and moves any password put back in it into the network file). The values admins change often are also on the panel's SETTINGS tab.

Players get a client config at `config/bsp_teleport-client.toml` with the screen scale and the HUD layout.

---

## 2. What a player sees: the Teleport Band

![The band slot](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-slot.png)

The first thing you see: a tenth hotbar slot after the nine, drawn for every player. Scroll past the last slot, or press the band key (`.` by default, rebindable), and the band is selected; right-click opens its screen. Your hand keeps whatever it was holding. Nothing to craft, nothing to lose on death.

![The band screen](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-screen.png)

**Homes.** Set one where you stand, on any server, and go there from anywhere on the network. You start with three slots; the Extra Homes power on your Shatter Totem adds more. Lose the totem and the extra homes are not deleted, only locked until you earn the slots back. Homes can be public (`/phome <player>`), carry a description and show an icon you pick by clicking with an item in hand.

![Set home asks first](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-sethome.png)

Setting a home never moves or replaces one without asking. A name you already use (an empty name box means "home") asks "Move base here?"; with every slot used, a new name lets you pick the home it replaces, in that home's place in the list. `/sethome` asks the same in chat with keys to click.

**Warps.** Admin-set places with a coin cost and, if the admin says so, a permission node or a list of rules. A warp with open hours shows OPEN, or OPENS and the time, on its row. **Players.** Everyone online across the network: ask to teleport to them, ask them to come to you, answer requests.

![The TEAM tab](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-team.png)

**Team.** Your BSP-Core team as a roster: who is here, who is on another server, who is offline and when they were last seen. GO takes you to a teammate on any server, no request to answer, no cost; the teammate is told you are coming. The same key sits on BSP-Core's Team screen as TELEPORT. One extra rule for team teleports: nothing lands within 150 blocks of any running steal on the network, whoever owns the totem, so a team cannot pour in behind a friend who started a raid.

![Allies on the TEAM tab](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-allies.png)

**Allies.** When your team is in a BSP-Core alliance (up to three teams), the TEAM tab gets a MY TEAM / ALLIES switch. ALLIES lists every player of the allied teams with their team's name in its colour and where they are; coordinates only when their team shares them. ASK asks the ally first: they have 30 seconds to accept, in chat or on their band, and a player who ignores requests is not asked. After that it is a team teleport with the same rules and no price. Nobody stealing a totem can ask or be visited, and an alliance that ends cancels a waiting ask or warm-up. The same ask sits on the ALLIES page of BSP-Core's Team screen.

**Map.** The worlds joined at their borders, as a grid of squares with each one's border size. A teal bridge joins two worlds that share a border; a crossing to the far side of the grid is a half square that fades out, named like "Frostwarf south". Servers off the grid float beside it, with a gold line when warps go there and a violet one for a portal. Servers nothing leads to sit under NO ROUTE. Click a server to see who is on it, whether you have access, and where its borders lead. The border links come from BSP Region Guard (0.7.0 or newer); admins hide servers with `map.hiddenServers` and pick the top-left world with `map.firstServer`.

![The MORE tab](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/band-more.png)

**More.** Spawn and Back are one click; when the spawn is a warp with a price, Spawn shows it and pays it like the warp. Random teleport lands you in a ring around spawn (or anywhere inside the world border, if the admin sets `randomTeleport.useBorder`), never closer than 16 blocks to the border's edge, never in lava or on a cactus, never near a raid; pick another server and that server finds the spot. Pay Shatter Coins to skip a cooldown, switch request ignoring on, pick your HUD layout, and see your server access. **Admin** opens the panel, for admins and moderators.

Every move has a warm-up with a countdown and sounds, cancelled if you move or get hit, and a cooldown that the Swift Travel power shortens. Cross-server moves go through the proxy and land you exactly where you asked, after a one-second stop with your movement keys off so the switch is clean; a landing waits for you in the shared database, so even a dropped connection during the switch puts you where you were going once you are back. `/back` is saved on every move, even the forced ones, so after a restart evacuation one command brings you home.

Commands do the same as the screen: `/home`, `/sethome`, `/warp`, `/spawn`, `/back`, `/rtp [server]`, `/tpa`, `/tpahere`, `/tpaall`, `/tpaccept`, `/tpdeny`, `/tpignore`, `/tpnow`, `/edithome`, `/phome`.

## 3. The rules that keep raids honest

The whole pack is built on one promise: nobody can make a Shatter Totem impossible to steal. So:

- A teleport is not a logout. BSP-Core takes your carried totem the moment you leave a server and hands it back when you arrive, so it is never left behind and never sits somewhere nobody can reach.
- Nothing lands within 150 blocks of a totem of yours while it is being stolen, on any server in the network. The Recall power is the quick way back to a raid, and the only one. Random teleports keep 200 blocks away.
- A thief who just took a totem cannot teleport for the invincibility window.
- Region Guard's regions and BSP-Core's Anti Totem zones can forbid teleporting in, teleporting out, or setting a home.

---

## 4. The admin panel

![The admin panel](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/admin-network.png)

`/bsptp admin`, or the ADMIN tab on the band. Moderators see everything and can press nothing. NETWORK draws the servers as a map with their players: bring everyone here before a restart, send everyone to another server, go there, bring one player or go to them, and switch "needs access" on for a server (section 6). SETTINGS edits the config values you change often and saves them to the file at once. WARPS sets a warp where you stand, moves it, prices it, restricts it, gives it an icon, turns it into a portal warp, or opens its rules. PORTALS and TOKENS are below.

Admin commands cover the same ground: `/tpall`, `/tpall all` and `/tpall from <server>` bring players to you for restart evacuations; `/tpall to <server>` sends everyone on the network to another server's spawn, and `/tpall to <server> <x y z> [world]` to a spot on it (both also from the server console); `/tphere`, `/tpto`, `/tppos`, `/tpoffline`; `/setwarp`, `/delwarp`, `/setspawn`, `/bsptp setnetworkspawn` (where new players start); `/bsptp status|players|send|reload`.

---

## 5. Portals

![Blocks and items](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/blocks-and-items.png)

Two admin blocks make a portal: **Portal Frame** and **Portal Core**. Build a ring of frame blocks in one vertical plane, any shape you like, even with several openings, up to 24 by 24, and put the core in the ring (or against it). Only admins can place or break them, and TNT, pistons and endermen leave them alone. The core's face is the side players arrive on; flip it from the screen.

![A portal, open and closed](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/portal-open-closed.png)

Give the core a destination and the opening fills with a lit field in one of 24 colours. Walk in and you are through: no warm-up unless the admin sets one, no band cooldown, and the portal you land beside will not fire again until you walk away. Five seconds before the same player may use the same portal twice, so nobody bounces back and forth. The raid rules above still apply.

![The core screen](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/core-screen.png)

Right-click the core for its screen. The portal's name sits at the top with a Rename key; new portals are named after their server and a number (BSP-Spawn-1, BSP-Frostwarf-2), and no two portals share a name. **Destination** holds a list of up to eight places; pick on the left (the picked one is spelled out in full underneath) and press Add destination, and give any entry a label of your own:

- **Warp**: any existing warp.
- **Portal warp**: a warp only portals can reach. The band never shows it and `/warp` refuses it, so a portal can lead somewhere a bracelet cannot.
- **Portal**: another portal anywhere on the network, one way. Two portals that list each other are a two-way pair.
- **Random**: a random spot on this or any other server, with that server's rules.
- **Position**: where you stand.
- **Back**: wherever each player came from, the same spot `/back` would take them to. A portal with only Back on it is a way home for everyone.

One destination sends a player straight through. With several, a card opens the moment they step in, naming the portal and its destinations: they pick one and go, or cancel and step back out. Back sits across the top of the card as one wide key. While the card shows they are held still and cannot open the inventory or act; a hit or 30 seconds of silence ends it. Destinations that are down, or on a server the player may not enter, are listed greyed with the reason.

![Choosing a destination, and the warm-up](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/portal-chooser.png)

**Look** sets the colour, the door style, the arrival side and an optional arrival line.

![Open and close](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/core-doors.png)

**Open/close** picks how the portal opens: by hand, by a redstone signal into the core, on a real-time clock in the server's time zone (up to four open stretches a day, such as 15:00 to 17:00 and 03:00 to 05:00, drawn as a day bar with the hours lit), or on the game clock. A Lock forces it closed in any mode. With "close when every destination is down" on, the doors shut by themselves while nothing on the list answers, and reopen when something does. A **warm-up** of up to 30 seconds holds players still in the field first, with a countdown box at the top of the screen; crouching or being hurt cancels it.

Closed portals grow hangar doors that slide in from both ends of every row and meet in the middle, hazard stripes facing each other. Two styles: solid **blocks** that fill in cell by cell, or smooth **rendered** panels. Either way the wall is real.

![Portals on the panel](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/admin-portals.png)

The panel's PORTALS tab lists every portal on the network under its server, or draws them as a map with the links between them. Go to any of them, open, close, lock or unlock it, even on another server. Each server checks the list for its own portals at start and every few minutes, and drops any whose core is gone, so pickers never offer a portal that leads nowhere. `/bsptp portal <name> open|close|lock|unlock|tp|info|forget` does the same from a command block or the console (forget removes a portal that is gone from the list), and `/bsptp portal all close|open` holds every portal on the server shut, through restarts, until it is lifted, and `/bsptp portal dest add|del|label|clear|list` edits the looked-at core's destinations (`dest add back` adds Back); `/bsptp portal warmup <seconds>` sets its warm-up and `/bsptp portal mode realclock 15:00-17:00 03:00-05:00` its open hours.

---

## 6. Server access

Off by default (`access.enabled` in the config), because it is made for the BSP network: four servers to build on, and a player must choose one.

**How it works for a player.** The first time you try to enter a server that needs access, you are asked to choose your main server. One choice, free, for ever: your base goes there and you always have access. Every other server you rent for a while or buy outright, with Access Tokens from the shop.

![The HUD](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-hud.png)

What you may enter sits above your hotbar: a gold frame for your main server, turquoise for full access, violet with a countdown for rented. Three layouts, Row, Strip or Column, picked on the band's MORE tab. Rent warns you an hour, ten minutes and a minute before it runs out; at the end you are moved to your main server.

**Access Tokens.** Twenty items, Access Token I to XX, one colour each. An admin makes a token stand for a server and gives it its prices: rent (for a length the admin picks) and full access, each in pieces or coins. The Access Shop (below) and the refusal window sell it at those prices. Use it at once, or keep the token until you want it, give it to a team mate, and right-click it to use it. Rent adds up; full access replaces rent. Token stacks also sell in BSP-Core's shops like any other item.

![Access needed and choose](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-popups.png)

A refused teleport, portal or warp opens a small Access Shop with the token you need and its price; Use now buys it and the trip goes ahead. A token without a price shows where the admin says it is sold instead. A player who arrives on a restricted server by any other route, or whose rent ran out while they were away, is sent to the network's main spawn.

![Assigning tokens](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/admin-tokens.png)

**Setting it up.** On the panel's NETWORK tab switch "needs access" on for each server that needs it. On the TOKENS tab pick a token and click the server it stands for, then set its prices under it (rent on or off with its length and price, full access on or off with its price, pieces or coins for each) and a shop hint. Rent or Full gives you the stack to sell anywhere else. The same tab puts tokens on admin regions, portals and warps, so a token can sell access to a single arena, a single portal or a single warp. Everything is shared through the database, so every server agrees.

### The Access Shop

![The Access Shop](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-shop.png)

An admin block, two wide and two tall in the steel of BSP-Core's Trade Post, whose screen shows the admin's message and the first tokens it sells. Right-click it: tabs for Servers, Portals and Warps, and a card per token with a Rent / Full switch and that tier's price, in pieces from the bank or Shatter Coins. Full access and your main server show as owned; rent you hold shows the time left and can be bought again for more. Only admins place it; players cannot break it.

![Buying, and the first visit](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-shop-buy.png)

A player with no main server who clicks the shop gets the free main-server pick first, then the shop. BUY asks before anything is taken: **Use now** starts the access at once, **Take token** puts the token in your inventory to use, trade or gift later.

**Refused? Buy it there.** Try to enter a server you have no access to, through a world edge, a portal, a warp or the band, and a small Access Shop window opens with one card for the token you need, its price and BUY. **Use now** buys the access and the trip goes ahead at once. A token without a price shows where to buy it instead.

![Laying out a shop](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-shop-settings.png)

Admins get a SETTINGS key: the shop's name and screen message, and a grid of slots per tab. Each slot holds a token and says whether this shop sells its rent, its full access or both; the prices are the token's own, from the TOKENS tab. Slots can be moved or removed. Every shop block has its own list, so two shops on a server can sell different things; **Copy from** takes another shop's list and message to start from.

### Rules on portals and warps

Any portal or warp can carry rules an admin sets on the portal's ACCESS tab or the warp's Rules button on the panel: a **rank** (a LuckPerms group, this or better, picked from the list of your LuckPerms ranks), a **held item** with a count, used up or not, a **permission node**, **coins per pass**, **token**, meaning bought access through an Access Token, and **time**, open hours each day in real-world time (up to four stretches). A warp with open hours shows OPEN or OPENS 03:00 on the band, and a portal entry leading to it is greyed while it is closed. Every rule must pass; admins always pass. Coins are charged and items taken only when the move actually happens.

---

## 7. Boards: helping new players choose

![The Access Board](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/access-board.png)

**The Access Board** is an admin block whose panels join into one screen, like BSP-Core's Score Screen, showing how many players call each server home and how many hold full or rented access. Three styles per board: Bars, Tiles or Columns. Right-click a panel as an admin for the style, the size and the title.

![The Home Servers board on a Score Screen](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/score-board.png)

**On BSP-Core's Score Screens.** The same numbers are offered to BSP-Core as a board called HOME SERVERS. In a Score Screen's settings set Show to Board and pick it, or set Show to Rotate and the screen turns through the leaderboard and the board at the interval you choose, in BSP-Core's Ledger, Tiles or Side column look. Needs BSP-Core 1.4.0 or newer.

---

## 8. One voice on the network

![Join and leave lines](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/join-leave.png)

Behind a proxy, every server switch looks to a backend like a leave and a join, so chat fills with "X left the game, X joined the game" on every warp. With `network.suppressJoinLeaveMessages = true` this backend prints neither line for any login or logout, and the proxy plugin (BSP-Velocity Additions) announces real joins and leaves once for the whole network. Other mods' lines during login still show; nothing else about login changes.

---

## 9. With the other BSP mods

![Compatibility](https://raw.githubusercontent.com/Build-Secure-Protect/BSP-Teleport/main/docs/curseforge/images/compat.png)

**BSP-Core** (required). Totems travel with you on every cross-server move. When your totem is being stolen on another server, BSP-Core's Recall offer brings you back through this mod and lands you beside it. The raid distances, the thief's block and the Anti Totem zones' teleport rules come from BSP-Core's events and API. Extra Homes and Swift Travel on the totem tree give more home slots and shorter cooldowns. Team teleports run on BSP-Core's teams, and ally teleports on its alliances, from the band and from the Team screen. The Access Shop is built in BSP-Core's steel. The Home Servers board shows on BSP-Core's Score Screens. Warps and rules charge Shatter Coins or bank pieces, and BSP-Core store credit tickets marked for teleports pay pieces prices first (BSP-Core 1.14.0); Access Tokens sell in BSP-Core's shops; a full season reset wipes homes.

**BSP-Region Guard** (optional). Regions forbid teleporting in or out and setting homes with their flags. Region triggers (enter, exit, timer, shutdown) and world-edge links that lead to another server are carried out by this mod, with the landing exactly where the trigger says. Random teleport stays inside the world border. Set a region's `entry` flag to deny and assign a token to it: players who bought access walk in, everyone else is kept out. Shutdown triggers evacuate everyone to a holding server; `/back` brings them home. A `/back` spot inside a mine goes to the mine's back warp (`/rg mine backwarp`) or its reset spawn, so nobody comes back inside a refilled mine (Region Guard 0.9.0).

**BSP-RankUp** (optional). RankUp's ranks are LuckPerms groups, so a rung's name is a rank rule on any portal or warp: "Warden or better" gates the portal to the arena.

**BSP-InventorySync** (optional). On every server switch this mod tells BSP-InventorySync to start saving the inventory just before the player leaves, after BSP-Core has taken the totems, so the next server has it ready and the arrival freeze is shorter. Before a player's own teleport to another server, including walking across a world's border, BSP-InventorySync can stop it or hold it while it asks the player something first (its Compact Machine warning).

**BSP-Server Utilities** (optional, on the client). With its Streamer Mode, the stream picture shows the band, the portal screen and the portal's destination chooser with their coordinates replaced by `• • •` when the streamer hides them, while the player's own window keeps the numbers.

**BSP-Velocity Additions** (on the proxy). Prints the network's one join and leave line, and sends a player back to the server they were last on; this mod's landings wait for them there.

---

## Commands

| For players | What |
|---|---|
| `/home [name]`, `/sethome [name] [confirm \| replace <old>]`, `/delhome <name>`, `/homes`, `/edithome <name> rename\|relocate\|description\|public\|icon`, `/phome <player> [home]` | homes |
| `/warp <name>`, `/warps`, `/spawn`, `/back`, `/rtp [server]`, `/tpcancel`, `/tpnow` | moving |
| `/tpa`, `/tpahere`, `/tpaall`, `/tpaccept`, `/tpdeny`, `/tpignore` | requests |
| `/mainserver <server>` | the one free main-server choice |

| For admins | What |
|---|---|
| `/bsptp admin`, `/bsptp status`, `/bsptp players`, `/bsptp reload`, `/bsptp send <player> <server>` | the panel and the network |
| `/setwarp <name> [cost] [restricted]`, `/delwarp`, `/setspawn` | warps and spawn |
| `/bsptp setnetworkspawn` | the network spawn: where new players start, and where first visits and respawns without a bed go on that server |
| `/tpall [all\|from <server>\|to <server> [<x y z> [world]]]`, `/tphere`, `/tpto`, `/tppos`, `/tpoffline` | forced moves and evacuation |
| `/bsptp portal ...`, `/bsptp portal <name> ...`, `/bsptp portalwarp set\|del\|list` | portals |
| `/bsptp access servers\|server\|list\|grant\|revoke\|main\|token\|tokens\|stack` | access |

Permission nodes `bsp_teleport.admin`, `bsp_teleport.bypass.cooldown`, `bsp_teleport.bypass.warmup` and `bsp_teleport.warp.<name>` are answered by LuckPerms: the Forge edition on plain Forge servers, the Bukkit plugin on Mohist. Other mods can move players and talk over the mod's Redis link through `BspTeleportApi`; see `docs/API.md` in the repository.
