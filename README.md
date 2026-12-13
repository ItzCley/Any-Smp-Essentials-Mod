# Any SMP Essentials (Fabric 1.21.11)

> Renamed from Homebase. Mod id `anysmp`, command `/anysmp` (the old `/homebase` still works), config folder `config/anysmp/` (the old `config/homebase/` is moved over automatically on first start).
One mod, one jar. Works in singleplayer, on a LAN world and on a dedicated server.
- Singleplayer / LAN: you are the owner automatically. Press **Right Shift** for the GUI.
- Dedicated server: run `anysmp owner add <name>` in the server console. Other players need nothing.

## Commands (owner or console)
| Command | Effect |
|---|---|
| `/anysmp give <nuke\|stab\|wither\|null_pearl_cannon\|railgun\|grapple\|all> [player]` | Gives the custom fishing rod(s). Strike rods are reusable, no cooldown |
| `/anysmp strike <nuke\|stab\|wither> [x y z]` | Instant strike at you or at coordinates |
| `/anysmp give <ward_sword\|phantom_daggers\|wild_sword\|beam_bow\|heart\|null_horn>` | Strength SMP / Null Horn items (`give all` gives everything) |
| `/anysmp strength set <player> <0-5>` | Set a player's Strength level |
| `/anysmp tp farlands` | Teleport to the original Far Lands coordinates (x=12,550,821) |
| `/bot spawn <fighter\|hard\|mace\|naked\|normal\|null\|redstoner\|slayer\|spear\|stacked>` | Spawns a bot |
| `/bot follow\|attack\|shield\|jump\|walk\|run\|stop` | Orders all bots |
| `/bot slayer attack` | Slayers go after everyone except their owner |
| `/bot clear` | Removes all bots |
| `/anysmp owner add\|remove <player>` | Console only |

## Rods (Unstable SMP style)
Click once to cast, click again to reel in. Strike rods are reusable, no cooldown and the strike lands ~0.5s later at the hook.
Nuke = the Orbital TNT Cannon pattern: 12 concentric, slightly twisted rings of TNT (about 500) dropped from 28 blocks up, all on the same tick so they detonate together. Stab = TNT column down to bedrock. Wither = wither skulls rain down.
Grappling hook = reel in to be pulled to where the hook landed. Rods work while "Unstable SMP" is on in the GUI (default on).

Build: `gradle build` (Java 21, Gradle 9.2+). Jar: `build/libs/anysmp-*.jar` (not `-sources`).
Checklist: docs/FEATURES.md. Config: `config/anysmp/config.json`.

## Strength SMP (toggle "Strength SMP" in the GUI)
Start +1, range +0..+5, each level = +1 attack damage. Killed by a player: -1. Kill a player: +1.
Ward Sword (hang in air, charge 3s, then a sonic beam), Raycast Bow, Phantom Daggers (3 beams), Wild Sword (Speed IX), Heart (+1 permanent heart, max 10).
Ward Sword numbers are editable in the GUI (cooldown, damage, air time, blocks up, beam length, fire).

## Mods to install alongside (Modrinth, server side)
- **Unstable Generation** (Far Lands, Underworld, Great Sea, Mist) or a "Farlands" mod for 1.21.11: world generation is
  not reimplemented here; these mods already do it accurately.

## Server features (Combat / Items / Players / Staff)
Combat log, damage limits, damage multipliers, TNT minecart ban, item limits, AFK protection, `/back`, `/announce`, chat mentions, anti-spam, anti-swear, anti-admin-abuse and anti-ping-spoofing now run server-side when their toggle is on. Discord and Anti VPN need an external webhook / IP-lookup service and are not implemented.

## Bots and The Totem Of Null
- Every bot except the Null is hostile to its owner from the moment it spawns (`/bot follow` or `/bot stop` calms it down). Bots do not fight Nulls.
- The Null never attacks its owner. Armor: netherite with flow trim (netherite) on every piece, with Curse of Vanishing. The horn's commander (the `_________`) wears the same set, but its chestplate has the quartz flow trim.
- **The Totem Of Null** (`/anysmp give totem_of_null`, Totem of Undying with Curse of Vanishing): while it is in your inventory, your Nulls act like tamed dogs: they follow you on foot and attack whoever hits you or whoever you hit (players and bots), and keep at it until that player is dead. When the totem pops, every Null on the server is sent to the void.

## Null buff keybind (G)
Hold **The Totem Of Null** in your main hand and press **G** (rebindable under Controls, "Null: pot me"). The nearest of your Nulls (within 16 blocks) throws one splash potion at you: **Strength II, Speed I, Fire Resistance I** for 3 minutes. 2 second cooldown. Needs "Unstable SMP" on; the mod must be on the client too (the key is sent over a mod packet).

## More Null keybinds and bot behaviour
- **H**: the nearest of your Nulls (within 16 blocks) fully mends all your armor (10 second cooldown). Rebindable ("Null: mend my armor").
- **Remove hearts**: `/anysmp heart remove <player> [amount]` takes extra (Heart item) hearts away (default 1); `/anysmp heart reset <player>` removes all of them.
- **Bot armor**: bot armor has Mending. When the worst piece drops under 35%: if a player is within 16 blocks the bot pearls away, then stands still and throws XP bottles until the armor is full. If a player comes within 8 blocks it stops and fights; if the armor is still low afterwards it pearls away and mends again.
- **Self potions**: every bot throws splash potions on itself (healing at 5 hearts or less, Strength II whenever it runs out), the same way the Null pots its owner.
- **Movement**: bots turn their head with a limited speed, circle-strafe with short pauses, sprint-jump when running at someone, and look around while idle.

## Bot gear and tactics
- Every sword, axe and spear has **Sharpness V**; all bot gear has **Unbreaking III + Mending** (the naked bot only gets Sharpness V on its sword).
- **Mace bots** carry an Elytra (Unbreaking III, Mending) and wind charges that never run out; they launch with a wind charge or fly with the elytra and smash on the way down (needs a fall of more than 2 blocks, like vanilla).
- **Chorus fruit**: every bot carries chorus fruit. When trapped (low health with no other way out, outnumbered while hurt, or walled in) it eats one to teleport away.

## Mace PvP (based on the common PvP guides)
- Mace build: **Breach IV + Wind Burst III + Unbreaking III + Mending** (Breach cuts armor, Wind Burst launches the bot back up for chained smashes; Density can not be combined with Breach).
- Wind charge launch or elytra dive, then a smash on the way down: only with a real fall (more than 2 blocks) and a ready attack cooldown. After a smash Wind Burst throws the bot back up and it smashes again.
- If you are in the air over a bot it no longer spins or circles under you: it keeps its yaw, stands still and waits (mace bots launch up after you with a wind charge). If you drop on it with a mace it steps out of the landing spot first.
- A bot turns on whoever hit it in the last 5 seconds, even when someone else is closer. Nulls do the same (their owner never counts).

## Null horn sequence, deaths, and the mace video
- The portal opens, the commander (`_________`) appears inside it and **walks out**, blows the horn, and the Nulls appear inside their portals and **walk out** too. After the Nulls are out the commander **walks back into his portal** and is gone.
- When a Null dies it leaves the game and a yellow "left the game" message shows in chat (Nulls that are just leaving/despawning stay silent).
- From the mace PvP video: wind charge launch = right click and jump on the same tick (the bots do that), stun slam = axe hit and mace hit on the same tick (the bots now do both on the same tick instead of one tick apart), spear reach hits and the elytra/wind charge combos.

## Null Ender Pearl Cannon, idle behaviour
- **Null Ender Pearl Cannon**: every second pearl in every ring carries a Null (about 108 Nulls). Where a pearl lands, a Null appears (portal particles and teleport sound). There is no limit.
- **Idle bots**: when nothing is going on (no player to fight) bots stroll around in a 4 to 12 block radius, pause and look around, and jump over small obstacles. As soon as there is a target they sprint again.
- **Idle Nulls** walk around their owner (3 to 6 blocks away, circling on to a new angle each time) and run over to the owner when they are more than 8 blocks away.

## Y key, realistic Null help, cobwebs
- **Y**: with the Totem Of Null in your **offhand**, the nearest Null runs over, turns to you, waits a moment and throws a real arcing **Turtle Master** potion at you (swing and throw sound, aimed with the potion's real arc, a little spread). 10 second cooldown. Rebindable ("Null: Turtle Master").
- **G** (buff) works the same way now: the Null comes over and throws the potion instead of dropping it on your head in the same tick. Same for the automatic healing / Turtle Master potions when your health is at 6 hearts or less. Only the closest Null helps, the others do not all pile in.
- **Cobweb rescue**: when you are stuck in a cobweb the closest Null runs to you and pours water on it (the water is taken back after about a second).
- **Nulls use cobwebs** on their targets more often (from up to 4.5 blocks, about every 8 seconds) with a visible swing.

## Wraith bots
`/bot spawn wraith` spawns an elytra fighter: it takes off with a real elytra and firework rockets, then either flies through you with a spear or dives with a mace. `/bot spawn wraith null` is the same bot dressed as a Null (black skin, green rib trims). Bots now fight Nulls and Nulls fight them; the Null that heals or pots you is picked at random and has to run over to you.

## K (calm), full mending, End Stone, the commander as a companion
- **K** (rebindable, "Bots: calm"): toggles calm for your Nulls only (`/bot calm` does the same); your other bots keep fighting. Calm Nulls stop fighting and walk around you, staying close. Press K again and they fight again. The commander is not affected.
- **Full mending**: **H** now makes the Null throw experience bottles until every armor piece is full (the last scraps are topped up). Bots do the same to themselves: whenever nobody is around (or K is on) they stop and mend in place until their armor is full; in a fight they still only do it when it gets really low.
- **Null End Stone**: a Null with 5 hearts or less walls itself in (4 sides, 2 high, roof) and heals; while a target is 5 to 16 blocks away it sometimes puts a 3 wide, 2 high wall in front of itself and waits behind it. It opens the cover again before it continues (and when it is healed). After the fight it walks over and mines every End Stone block it placed (nothing drops). The blocks also go away when the Null dies, is cleared or the server stops. Max 36 blocks per Null.
- **The commander (`_________`) stays**: after the horn he no longer walks back into the portal. He stays near you, walks around you, looks at you and answers in chat when you talk (always when you write "commander", otherwise now and then), speaks now and then, **watches fights** (he never joins), and flies with a real elytra and rockets in circles over you or over the fight, then lands next to you. A second horn use makes him blow the horn again, without a new portal.
- `/bot spawn commander` spawns him next to you without the horn. `/bot clear` removes him.
- **Restock**: write "restock", "resupply", "refill" or "supplies" in chat. The commander lands if he is flying, runs over and gives you a **shulker box** with a full kit: netherite armor (flow trim, quartz; the chestplate has the snout trim in quartz), 16 golden apples, 16 ender pearls, 6 healing potions, 32 XP bottles and 32 firework rockets. 30 second cooldown. Edit `restockOwner` in `BotManager.java` to change the kit.

## Human-like bots, golden apples, fast mending, obsidian trap
- **No more instant actions**: bots work in small steps with a reaction time of 2-4 ticks. Taking an item out, turning the head (always limited speed, never a snap), then using it. New targets take a few ticks to lock on, jump resets come 1-3 ticks after a hit. The wind charge launch keeps its same-tick right click + jump (that is the real technique).
- **Golden apple**: at 7 hearts or less (and apples left) the bot backs away from the fight, takes the apple out, eats it for the full 1.6 s while still moving away, then goes back to its weapon.
- **Faster mending**: the pearl-away is shorter, the bot looks down, takes out a bottle and throws one every 3 ticks; every bottle repairs 30 durability on each damaged piece. Full armor in about 2 seconds after the head is down.
- **Block placing (Null)**: End Stone is placed one block at a time (look, short wait, swing, sound), bottom up, and only against an existing block. Mining takes time too (obsidian longer).
- **Obsidian trap (Null)**: a target standing still 2-4 blocks away can be walled in with obsidian (4 sides, 2 high, roof), block by block, so a target that moves in time escapes. The Null waits outside for 8-11 s, then opens one block and fights on. The rest is mined after the fight, and everything disappears if the Null dies, is cleared or the server stops.

## Commanders, generals, box formation
- **Generals**: the first 2 Nulls of an owner are Generals: full netherite armor with flow trim, chestplate flow trim in redstone. Other Nulls have the flow trim in netherite everywhere.
- **Commanders** (renamed from herald): the plain `_________` is the lead. More are named with a letter: `____A____` ... `____Z____`. `/bot spawn commander` = next free one, `/bot spawn commander W` = `____W____`, `/bot spawn commander 5` = five of them. `/bot commanders <1-27>` sets how many the Null Horn brings (only the lead blows the horn, the Nulls come once). Talk to one with "commander w ..." or his full name; otherwise the lead answers.
- **Totems vs shields**: commanders fight with totems in the offhand (refilled after a pop); all other Nulls (generals too) only use shields.
- **Formation**: J swaps your Nulls between a box and a circle around you, shields up (shift + J releases them). In chat: "box around me", "circle around me", "form up" / "swap formation" (flips the shape), "break formation" (releases them). No need to say "commander". While they stand in formation they punch the air whenever you swing your arm.

## Real items, wither cannon, stuck escape, K
- **Null kit** (real items, used up): sword, axe, shield offhand (Unbreaking III, Mending, no Curse of Vanishing; the armor has no vanishing curse any more), a water bucket, End Stone or Netherrack, obsidian, XP bottles and splash potions for the owner only (6 healing, 2 turtle master, 2 fire resistance, 2 speed, 2 strength). No apples, pearls, cobwebs or mace for normal Nulls.
- **Potions one by one**: a Null takes the potion out of its inventory, turns, aims (the arc is calculated for the real throw) and throws it; the next potion follows a second later from the same Null (one Null does all the potting). G throws strength, speed and fire resistance one after another.
- **Blocks**: placed with a real block interaction from the inventory, used up; mined blocks go back into the inventory.
- **Stuck**: a Null that wants to move but does not get anywhere for ~3 s digs through a block in the way, or sidesteps and jumps.
- **Commanders** fight with sword and mace (wind charge launch, mace slam). **Wither cannon**: say "wither cannons are allowed" to a commander (and "no wither cannons" to stop): a dome of blue soul fire forms above the target and wither skulls rain out of it. Never when you or a Null are within ~10 blocks of the target.
- **K**: the Nulls stop following you and stand still watching you.
- **Bridging**: at a gap (3+ blocks of nothing) a Null stops, looks at the edge, places a block and walks onto it, one block at a time (about 0.5 s per block). Without blocks it stays on the edge. Bridges stay.

## Step-by-step actions (v11)
Swap-hits (the hit follows the swap 1-2 ticks later), cobweb at the target's feet (real cobweb, looked at, placed with an interaction), the TNT-minecart trick (look, swap, rail, cart, back off, jump: each a separate step), the owner's cobweb water rescue (bucket out, look, pour) and armor mending (no more instant top-up: bottles continue until it is really full).

## Cobwebs and shields (v33)
- **No hits through cobwebs**: a bot cannot hit (sword, axe, mace, spear) when a cobweb is between its eyes and you. As in vanilla, one web at your feet leaves your upper body open.
- **Cobweb shelter**: a bot at about 5 hearts with a player within 8 blocks webs its own feet and head, eats a golden apple or uses a healing potion inside, then cuts its way out. Bots now carry 16 cobwebs.
- **Shields against the mace**: when you are above a bot (within 8 blocks sideways) it swaps the totem for a shield and holds it up until you are down. An axe still disables it.
- Fixed: bots never actually raised an offhand shield (Nulls and `/bot shield` included).
- **Water draining**: a bot that can reach water you poured puts a cobweb into it or scoops it with a bucket (pools, rivers and seas are left alone). It carries up to 3 scooped buckets and spends one to wash away a cobweb you are hiding in.
- **Reach**: a melee hit needs you within 3 blocks of the bot both on the server and where your screen still draws it (about 3 ticks behind). Spear bots no longer swing from 4.2 blocks.
- **Bot water**: only on top of solid ground, never beside other water, picked up again after 1-2 seconds. The fall clutch is only used for drops of more than 8 blocks.
- **No punching**: bots only hit with a sword, axe (to break your shield), mace or spear; holding anything else they switch back to the sword first.
