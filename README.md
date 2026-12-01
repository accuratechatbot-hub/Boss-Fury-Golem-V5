# Fury Golem (Forge 1.20.1)

A Darkseid-tier boss mob. Standalone: it does **not** need Hand of God, GodhoodForge or Legendary Bosses installed. Its power set is modelled on Hand of God's abilities and implemented with vanilla mechanics.

## Build with GitHub Actions (no local setup)

1. Create an empty repo on GitHub, then push these files (or upload them in the web UI).
2. Open the **Actions** tab. The `Build` workflow runs on every push (or press *Run workflow*).
3. When it finishes, open the run and download the **furygolem-jar** artifact. Unzip it and put the jar in your `mods/` folder.
4. For a permanent download, tag a release: `git tag v1.0.0 && git push --tags`. The jar is attached to the release automatically.

If the build fails with a compile error, open the log and send it to Claude to fix.

## Build locally

Requires JDK 17. Run `gradle wrapper --gradle-version 8.8` once, then `./gradlew build`.
The jar appears in `build/libs/`. Test in dev with `./gradlew runClient`.

## Two Fury Golems

**1. Godhood Fury Golem (the real boss, needs GodhoodCore)**

This one is built on GodhoodCore's own Godhood NPC, so it really has the Viltrumite powers: flight, Sonic Punch, Lethal Chop, Thunderclap, Barrage, Block, Grab & Carry and Dash, all driven by GodhoodCore's AI. Fury Golem layers the boss on top: 1024 HP, a per-hit damage floor and cap (every hit does at least `minDamagePerHit`, default 6, so the bar always moves), 3 phases with a boss bar, slow regeneration (1 HP/s, only after 5 s without being hit), bigger punches each phase, and the Hand of God powers (Omega Beam, Sunfall/Moonfall, Storm, Time Stop, Reality Warp, Parademon horde, Time Rewind).

Requirements installed on the server and every client: **GodhoodCore 1.10.x** and its required **Viltrumite Flight 1.6.6+**. Hand of God 0.1.0 is optional (see below).

Summon it with the **Fury Golem Spawner (Godhood)** (Spawn Eggs creative tab) or `/furygolem summon [x y z]`. `/furygolem killall` removes it.
It is a fake player, so it does not survive a world reload. Summon it again.

Golem look: copy `extras/fury_golem.png` to `.minecraft/viltrumitetextures/skins/` on every client and set `skin = "fury_golem"` in `config/furygolem-common.toml`. Until then it uses GodhoodCore's `skin_viltrumite_1`.

### Real Hand of God powers (optional, needs Hand of God 0.1.0)

If the **hand_of_god** mod is also installed, the Godhood Fury Golem calls it directly, so the powers are Hand of God's own, not imitations. Because the Godhood NPC is a player, it uses the same server entry points a player's keys do (the unlock check is skipped).

| Hand of God power | When the golem uses it |
|---|---|
| Heat Vision | Phase 1+ |
| Telekinesis (grab, then throw, implode or tear apart) | Phase 1+ |
| Void (flash that erases the target) | Phase 1+ |
| Matter (dust snap, area snap in phase 3 when 2+ players are near) | Phase 2+ |
| Electrokinesis (storm, then bolts, chained in phase 3) | Phase 2+ |
| Reality (rewrites biome and ground) | Phase 2+ |
| Time (drops a marker, later rewinds the arena and himself) | Phase 2+ |
| Super Speed (everything near him slows) | Phase 3 |
| Sun / Moon throw | Not borrowed (needs client camera data). The golem's own Sunfall/Moonfall stands in. |

Hand of God's own server config decides who these can hit. By default it does **not** let Matter, Void or Telekinesis target players, and the golem only uses a power when it is allowed to. To let them hit players, set `jogadores = true` in the Matter, Void and Telekinesis sections of Hand of God's config. Matter and Void kill the target outright. Turn the whole link off with `handOfGodPowers = false` in the Fury Golem config.
Without Hand of God installed, the golem falls back to its own beam, Sunfall, Storm, Time Stop, Reality Warp, horde and rewind.

**2. Standalone Fury Golem (no other mods)**

The iron-golem based mob described below. It uses vanilla mechanics to imitate the Godhood moves (including flight dives), but it is **not** the real Godhood NPC.
Spawn it with the Fury Golem Spawn Egg (Standalone) or `/summon furygolem:fury_golem`.



## The standalone fight

1024 HP (vanilla attribute cap), 30 armor, 20 toughness, full knockback immunity, immune to every harmful potion effect, fire, fall, drowning and lightning. A single hit can never deal more than `maxDamagePerHit` (default 60) so one-shot weapons do not trivialise him. He regenerates and rewinds time.

| Phase | HP | New |
|---|---|---|
| 1 | 100–66% | Omega Beams, Telekinetic Slam, Omega Stomp, Fury Leap |
| 2 | 66–33% | Sunfall/Moonfall, Storm, Time Stop, Reality Warp, Parademon horde |
| 3 | below 33% | Blitz dashes, Time Rewind, faster, hits for 85 |

Hand of God mapping: heat vision → Omega Beams · telekinesis → Slam · Sun/Moon → Sunfall/Moonfall · time → Time Stop / Rewind · reality → Reality Warp · super speed → Blitz · lightning → Storm.

### Godhood (Viltrumite) powers, from GodhoodCore

| Power | What he does | Phase |
|---|---|---|
| Fast Take-Off | Blasts off the ground (smashing blocks overhead), hovers, then | 1 |
| Supersonic dive | ...dives at you at supersonic speed through blocks for 60 damage and a huge crater (**flight**) | 1 |
| Cruise Flight | Three supersonic passes that tear through terrain and launch anything in the way | 2 |
| Sonic Punch | Cone shockwave: breaks blocks, launches you like a meteor, you explode on impact | 1 |
| Thunderclap | Huge cone shockwave that tears the ground and throws you high into the air | 1 |
| Lethal Chop | Rushes in with a blade-hand sweep; you bleed for 4 seconds | 1 |
| Barrage | Rapid-fire punches that ignore hit-delay | 2 |
| Block | Guard that absorbs 70% of frontal damage, then counters with a Lethal Chop | 1 |
| Grab & Carry | Grabs you, flies you into the sky and drives you into the ground | 2 |
| Dash | Blitz now smashes blocks in its path | 3 |

If you fly, jump on a pillar or use an elytra he will take to the air to reach you.

Counterplay: beams track slowly, Sunfall and Storm are telegraphed on the ground, the Stomp ring can be jumped, Time Stop only holds for ~3s.

## Config (`config/furygolem-common.toml`)

`blockDamage`, `realityWarp`, `summonMinions`, `maxDamagePerHit`, `damageMultiplier`, and a `godhood_boss` section (skin, scale, baseDamage, damageReductionPercent (default 0), minDamagePerHit, regenPerSecond, intelligence, maxFlightSpeed, throttle). Block damage also requires the `mobGriefing` gamerule.

## Drops

Fury Core, 2–4 nether stars, 4–9 netherite ingots, 2–5 enchanted golden apples, 4–12 diamond blocks, a totem of undying, 12000 XP.
