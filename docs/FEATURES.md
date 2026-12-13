# Any SMP Essentials: Feature Checklist

Source: three reference videos (setup tutorial, promo trailer, gameplay demo), all 640x360.
Status: `[ ]` not started, `[~]` partly done, `[x]` done. Confidence: **H** clearly seen, **M** seen but details unclear, **L** inferred.
Game modes are kept **separate**. Strength SMP and Unstable SMP share no mechanics code.

## 0. Architecture / infrastructure
- [x] Gradle multi-module (common / server / client), Java 21, Fabric. Versions must be verified (see README)
- [x] GitHub Actions build
- [x] Persistent JSON config, atomic save, corrupt-file backup
- [x] Owner list (UUIDs), managed from console only
- [x] Owner-verified handshake + config sync over custom payloads (vanilla clients unaffected)
- [ ] Optional RCON bridge (opt-in, never required for mechanics)
- [ ] Feature registry (id, category, name, description, default, settings schema)

## 1. GUI (client, owner only)   (H unless noted)
- [ ] Panel: dark theme, left sidebar, header with title + close (X), search bar, refresh icon
- [ ] Sidebar: Home, Combat, Items, World, Players, Staff, Plugins (+ per-category counts); Bosses, Structures shown locked
- [ ] Home header: "N of M features on, TPS x" (M)
- [ ] Row: icon, name, description, star, gear, toggle; hover tooltip with "Click: open"
- [ ] Footer filters: All / On / Off / Starred; paging "Page x of y"; Back button on sub-pages
- [ ] Settings sub-page: sliders with ▲/▼ steppers, value label, toggles, dropdown rows, Reset to default, Save
- [ ] Search results page ("Search: <term>", "N features match")
- [ ] Favorites ("No favorites yet" empty state)
- [ ] Home entries: Menu Look, Add favorites, Look up (player trust list, cooldowns, mode state), Help, Reload
- [ ] Kit editor ("Unstable SMP kit (close to save)") (M)
- [ ] Animations/transitions (open/close, toggle, tooltip, page change) (L: timing unreadable at 640x360)
- [ ] Notifications (chat-line style "Any SMP Essentials: ..." messages) (M)

## 2. Server-wide feature pages (World / Combat / Items / Players / Staff)   (M: counts unreadable)
Combat: Combat Log (tag timer, logout kill, blocked commands), Attribute Swaps, Red Bumbling Ban, Branch Swap Ban
Items: Item limits (per-item carry cap, "limit an item", remove, clear all, ender pearl cap, how it works), Damage Limits (cap per source), Damage Multipliers, TNT Minecart Ban, No Explosion Block Damage
Staff: Announce, Anti Admin Abuse, Anti Ping Spoofing, Anti Spam, Anti Swear, Anti VPN, Anti Water-Bucket Glitch
Players: AFK Protection, Back, Chat Mentions, Discord
- [ ] Each of the above (to be pinned down once clearer footage is available)

## 3. Unstable SMP (reference: Unstable SMP; technical reference: Unstable Generation)
Page: toggle, How to play, Rules, Commands, Reset settings, settings (H)
- [ ] Rule: wither-death sound, nearby-only chat/deaths, delay before an orbital rod fires (M)
- [ ] Orbital strike cannon on a fishing rod (cast, hook lands, strike) (H)
- [ ] Orbital Nuke: reticle at target, strike, large crater, TNT-style debris (H)
- [ ] Stab strike: white slash arcs (H)
- [ ] Wither Cannon (H)
- [ ] Ender Pearl Orbital (H)
- [ ] Orbital Ally (bots join the strike) (M)
- [ ] Null Horn: portal frames open around the user, the Null comes out and attacks the target (H)
- [ ] Activation and cooldown mechanics per item (M)
- [ ] Kit (official kit 0) (M)
- [ ] Far Lands: shattered high-noise terrain (H visuals; algorithm from Unstable Generation, to research)
- [ ] Underworld: dark dimension, green glass/growth details, "Go down here", transitions (H visuals; M mechanics)
- [ ] Underworld settings page (how slowly the Nether floor dips through (M))
- [ ] Bots: fighter bots, squads, shields, `/bot spawn fighter <n>` (H)

## 4. Strength SMP (reference: Strength SMP)
- [ ] Strength scaling (-3 to +5 lost per death, Strength II time-limited) (M)
- [ ] Bow with raycast beam (H)
- [ ] Phantom Daggers (H)
- [ ] Ward Sword: hold, charge 3s, sonic beam (50 blocks, 2 hearts); cooldown 120s, damage 4hp, air time 10s, blocks up 5.5, beam length 50, "Ward banned", "beam sets fire" (H, values from Ward Sword page)
- [ ] Wild Sword (M)
- [ ] Heart item (M)
- [ ] Voodoo (L: icon only)

## Out of scope (seen, not requested)
Bliss, Glitch, Infuse, Lifesteal ("more levels, more hearts"), Ranked SMP.

## Open questions
- Exact sidebar vs. the task's list (Mobs, Bots, Server Settings). Videos show World, Bosses, Structures.
- Reference footage is too low-res for exact pixel/color/font values.

## Progress log
- Stage 1-3 done (see section 0).
- Stage 4 (GUI): panel, sidebar, search, rows, star/gear/toggle, filters, paging, tooltip, settings page (sliders, steppers, reset, save), favorites, open animation. Toggles write to server config; **gameplay behind them is stage 5+** (not implemented yet).
- Stage 5 (partial): give/strike commands, nuke/stab/wither rods (cast + reel), grapple rod, native fighter bots (no Carpet). Not yet: Ender Pearl Orbital, Orbital Ally, Null Horn, Phantom Daggers, Ward Sword, Bow beam, Heart, Voodoo, Wild Sword, Strength scaling, Far Lands, Underworld.
- Stage 5 (second pass): Strength rules, Ward Sword, Raycast Bow, Phantom Daggers, Wild Sword, Heart, Null Horn (approximation: Endermen named "The Null"), `/anysmp tp farlands`.
  Not built, nothing reliable found to copy: Voodoo, Ender Pearl Orbital, Orbital Ally. World generation (Far Lands, Underworld): use the Unstable Generation mod instead of a blind rewrite.
