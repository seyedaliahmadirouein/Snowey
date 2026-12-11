# Earth SMP Tuning Guide for Snowey

A practical tuning guide for running a large Earth SMP (1:200+ scale world map,
60–100 plugins, 20–50 concurrent players) on Snowey 1.21.11 with limited RAM
(4–6 GB). It is written for the specific plugin stack you sent — the 83-plugin
list below — not a generic SMP.

This guide assumes you have already read `docs/JVM-PRESETS.md` and generated a
`start.sh` with the `smp-medium` preset.

---

## 1. The 30-second setup

Three lines in `config/leaf-global.yml` get you 80% of the way to optimal for
an Earth SMP:

```yaml
misc:
  smp-preset:
    preset: donut-smp
  memory-reduction:
    level: conservative

performance:
  plugin-load:
    prewarm-plugin-jars: true
    log-per-plugin-load-time: true
```

That's it. The `donut-smp` preset flips ~15 optimization flags to SMP-friendly
values; `conservative` memory-reduction flips 4 more for low-RAM servers; the
plugin prewarm (already on by default) cuts 1–4 s off startup. The rest of this
guide explains what each does, what to watch out for with your specific plugins,
and what NOT to do.

---

## 2. What the `donut-smp` preset turns on (and why each matters for you)

The preset runs in `onPostLoaded()`, so it overrides whatever you wrote in
`leaf-global.yml`. To opt out of any single flag, set `preset: off` and
configure that flag individually.

| Flag | What it does | Why your Earth SMP benefits |
|---|---|---|
| `DynamicActivationofBrain` (DAB) | Ticks far-away entity AI less often | Your players spread across a huge map; most animals/mobs are nowhere near a player. DAB is the single biggest MSPT win for spread-out SMPs. |
| `AsyncMobSpawning` | Moves the spawn-search off the main thread | Spawn search is expensive on a big world with many loaded chunks. Async keeps it off the tick loop. |
| `OptimizeMobSpawning` | Reduces allocations in the spawn path | Compounds with AsyncMobSpawning. |
| `SleepingBlockEntity` | Skips ticking idle block entities | You have hundreds of chests/hoppers/furnaces across player bases. Most are idle most of the time. |
| `SkipAIForNonAwareMob` | Entities outside awareness range skip AI | Same rationale as DAB — far-away mobs don't need to think. |
| `OptimizeBlockEntities` | Caches frequently-accessed block-entity state | Reduces per-tick overhead for the non-idle block entities. |
| `SkipMapItemDataUpdates` | Stops map update packets when no player holds the map | Earth SMPs use maps heavily (Pl3xMap integration, exploration). This saves real bandwidth. |
| `OptimizeRandomTick` | Skips random ticks in unneeded chunks | Spread-out bases = many loaded-but-inactive chunks. |
| `filterClientboundSetEntityMotionPacket` | Don't send motion packets for stationary entities | Item frames, armor stands, sleeping mobs — your SMP has thousands. |
| `cacheMotionPacket` | Reuse the motion packet object between sends | See §5 for the ProtocolLib caveat. **You use ProtocolLib, so set this to `false`** after applying the preset. |
| `OptimizeItemTicking.onlyTickItemsInHand` | Ground items skip their tick | Reduces per-item allocation. Note: ground items' despawn timers pause — usually desirable on SMP. |
| `MultithreadedTracker` (4 threads) | Entity tracking packets built off-thread | Mob farms + crowded spawns = entity-dense. This is the highest-leverage flag for that. See §4 for the plugin-compat warning. |
| `VanillaHopper` | Uses vanilla hopper instead of Paper's | For sorters/cannons. Disable if you don't run hopper tech. |
| `useLegacyTrackerTicking` | Vanilla tracker timing | Compat for client/replay mods on a mixed-version SMP. |
| `ConnectionMessage` join/quit | Keeps join/quit messages on | Some perf presets disable these; SMPs want them for community feel. |

---

## 3. Your 83-plugin stack, mapped to Leaf flags

This is the part generic guides can't give you. Grouped by what to watch.

### 3a. Plugins that conflict with `cacheMotionPacket` — set it to `false`

`cacheMotionPacket` (shipped in patch 0337) reuses a single
`ClientboundSetEntityMotionPacket` instance per entity between motion changes.
ProtocolLib intercepts `Connection#send` and may **mutate** the packet object
on interception — if one instance is shared across players, that mutation
leaks. Your stack has:

- **ProtocolLib** (you're on a build that predates 1.21.11 support — see your
  earlier error; update to the 5.5.0-SNAPSHOT dev build)
- **FurnitureLib** + **DiceFurniture** — uses ProtocolLib to build fake
  armor-stand packets for furniture
- **GrimAC** — intercepts packets for anticheat
- **PlayerParticles**, **UltraCosmetics**, **BlockParticles** — send custom
  packets
- **InteractiveChat** — rewrites chat/item packets
- **SimplePets** — entity-packet based pets
- **FancyNpcs** (Paper plugin) — entity-packet based NPCs

**Action:** after applying `donut-smp`, override this one flag:

```yaml
performance:
  reduce-packets:
    cache-entity-motion-packet: false   # you use ProtocolLib
```

`filterClientboundSetEntityMotionPacket` (the *filter*, not the *cache*) is
safe to leave on — it just skips sending the packet entirely when there's no
motion, which ProtocolLib handles fine.

### 3b. Plugins that interact with the entity tracker — watch for desyncs

The `donut-smp` preset enables the multithreaded entity tracker. These plugins
do their own entity/packet work and can expose concurrency bugs if they mutate
entity state from async contexts:

- **Citizens** + **FancyNpcs** + **SimplePets** — all spawn fake entities
- **UltraCosmetics** — mounts pets/gadgets on players
- **GrimAC** — reads entity state for checks
- **RoseStacker** — stacks entities (mob stacking)
- **Geyser-Spigot** + **ViaVersion** + **ViaBackwards** + **ViaRewind** —
  protocol translation, heavy packet interception

**Action:** after enabling `donut-smp`, watch the console for 1–2 hours under
normal play. If you see entity desyncs (pets vanishing, NPCs flickering,
GrimAC false positives on entity-movement checks), drop to `classic-smp`
(which leaves the tracker single-threaded) and report the issue to the
plugin author. The desync is a plugin bug, not a Snowey bug — but `classic-smp`
works around it.

### 3c. Plugins that benefit MOST from the preset (the big winners)

- **RoseStacker** — mob stacking means many entities per chunk.
  `MultithreadedTracker` + `SkipAIForNonAwareMob` + DAB are huge here.
- **GrimAC** — reads entity motion constantly. `filterClientboundSetEntityMotionPacket`
  reduces the motion-packet volume it has to process.
- **Pl3xMap** — renders the world to a web map. `SkipMapItemDataUpdates` +
  `SleepingBlockEntity` reduce the main-thread load while Pl3xMap's async
  render thread works.
- **QuickShop-Hikari** — shops are block entities (signs). `SleepingBlockEntity`
  + `OptimizeBlockEntities` directly cut their per-tick cost.
- **DecentHolograms** — holograms are armor-stand entities. Motion-packet
  filtering skips them entirely (they don't move).

### 3d. Plugin-specific gotchas in your stack

- **Essentials** + **EssentialsSpawn**: heavy at startup (database migration,
  item serialization). Enable `log-per-plugin-load-time` to catch if it's your
  slow startup plugin. If Essentials takes >2s, check `userdata/` — thousands
  of stale YAML files slow it down; archive old ones.
- **FastAsyncWorldEdit (FAWE)**: allocates a lot of short-lived memory during
  large operations. The `conservative` memory-reduction preset helps the
  steady-state heap, but a `//set` over a million blocks will still spike. FAWE
  has its own thread pool — make sure `fawe` thread count + Leaf's async
  pathfinding threads + multithreaded tracker threads don't exceed your core
  count.
- **Geyser-Spigot**: substantial per-player memory (~10–20 MB per Bedrock
  player) for protocol translation state. On 6 GB RAM, cap Bedrock players
  explicitly in `config.yml` if needed.
- **Chunky**: run it **before** players join (pre-generation), not during.
  Pre-generating a 1:200 Earth map takes hours but makes the difference between
  a playable server and constant chunk-gen lag.
- **Multiverse-Core**: each world has its own chunk system and entity tracker
  overhead. Don't create worlds you don't need; `donut-smp`'s multithreaded
  tracker allocates threads per-world.
- **Skript** + **SkBee** + **skript-placeholders**: Skript triggers run on the
  main thread. Badly-written Skripts (loops over all players every tick) are
  the #1 cause of SMP lag that admins blame on the server. Use
  `/spark profiler` to find slow Skripts.

---

## 4. Why there is no entity-metadata packet cache (and what to do instead)

You asked for a metadata-packet cache as an analog of the motion-packet cache
(patch 0337). **I did not build it, because it would be a net loss.** Here's
the honest engineering reason.

The motion-packet cache works because `new ClientboundSetEntityMotionPacket(id, lastSentMovement)`
is built **unconditionally** on every periodic broadcast — the inputs are stable
(entity id is constant; `lastSentMovement` is reassigned, never mutated), so the
output is identical across sends and can be reused.

The metadata path is fundamentally different:

1. `SynchedEntityData.packDirty()` returns `null` when nothing is dirty, and the
   packet is only built when it returns non-null. So there's already a "do
   nothing" fast path — no packet, no allocation.
2. When it does return a list, that list is **freshly allocated every call**
   (it's a `new ArrayList<>` of dirty entries). An identity check (like the
   motion cache uses) would always miss, because the list reference is new
   each time.
3. A deep-content equality check (compare every `DataValue<?>` in the new list
   against the cached list) would cost more CPU than just building the packet
   — and the packet is only built when something *actually changed*, so the
   cache hit rate would be near zero anyway.

Patch 0229 (`Optimize-SynchedEntityData-packDirty`) already optimizes the
expensive part — the dirty-scan itself. The remaining cost is the unavoidable
allocation of the list + packet when metadata genuinely changes, and that's
work that has to happen.

**What actually helps metadata-packet load on an Earth SMP:**

- `SkipAIForNonAwareMob` + DAB — fewer entities ticking means fewer metadata
  changes (sprinting, crouching, burning flags flip less often).
- `filterClientboundSetEntityMotionPacket` — indirectly: when motion packets
  are filtered, the per-player send queue is shorter, so the metadata packets
  that *do* fire get sent faster.
- The single biggest real win for metadata packets is reducing entity count:
  cap mob-spawn-range, use RoseStacker to stack mobs, and clear dropped items
  promptly (ClearLag is in your stack — tune its interval).

---

## 5. Memory-reduction preset — what `conservative` does for your 6 GB

Your server has 6 GB RAM and runs ~70 plugins with 2 GB headroom. That's tight
but workable. The `conservative` memory-reduction preset flips 4 flags:

| Flag | Saves | Notes |
|---|---|---|
| `SleepingBlockEntity` | ~30–80 MB | Also in `donut-smp`; redundant but harmless. |
| `OptimizeBlockEntities` | ~10–30 MB | Same. |
| `SkipMapItemDataUpdates` | ~20–60 MB | Big for Earth SMPs with many maps. |
| `TileEntitySnapshotCreation` | ~10–40 MB | Defensive snapshots only when a plugin requests them. |

Total expected: **~70–200 MB** of steady-state heap reduction. On a 6 GB
server with 2 GB headroom, that's the difference between comfort and OOM risk
during a player spike.

**Do NOT enable `aggressive` memory-reduction** unless you drop below 4 GB RAM.
`aggressive` turns on `dontSavePrimedTNT` and `dontSaveFallingBlock` — these
make mid-flight TNT/falling-blocks vanish on restart. Fine for a cannon-test
server, bad for a live SMP where players will notice.

---

## 6. Startup tuning (your 70-plugin boot)

Your startup log showed ~9 s to "Default game type" — already excellent for
70+ plugins. Two things to verify:

1. **`prewarm-plugin-jars: true`** (default on). You should see
   `[Snowey-PluginPrewarm] Prewarmed N/M plugin JARs in Xms` in the startup
   log. If you don't, the prewarm failed silently — check `prewarm-threads`
   isn't 0.

2. **`log-per-plugin-load-time: true`**. Reboot and read the per-plugin lines.
   On a 70-plugin SMP, expect most plugins <200ms each. Any plugin taking >1s
   is your target — common culprits in your stack:
   - **Essentials** (userdata load)
   - **Jobs** (database schema migration on first boot)
   - **QuickShop-Hikari** (HikariCP pool init + shop loading)
   - **LuckPerms** (large permissions tree)
   - **GrimAC** (class-transforming bytecode injection at load time)

   If GrimAC is slow, that's expected — it does heavy load-time work. If
   Essentials is slow, archive old `userdata/*.yml` files.

---

## 7. What to do if you're still lagging

In this order, after 30+ min of normal play:

1. **`/spark profiler start`**, wait 60s, **`/spark profiler stop`**. Open the
   link. The top entry is your bottleneck.
   - If it's `tickEntity` / `tickPassenger` → entity count too high. Cap mob
     spawn, use RoseStacker, check for a dropped-item leak.
   - If it's `ChunkMap` / `tickChunk` → too many loaded chunks. Lower
     `view-distance` (Paper's `paper.yml`) and `simulation-distance`.
   - If it's a plugin's `onTick` → that plugin is the problem. Common: Skript,
     a custom plugin, or a misconfigured Quests/Jobs task.
   - If it's GC → check `docs/JVM-PRESETS.md` §"Verifying your GC is healthy".
     If you see full GCs, drop `-Xmx` by 512 MB or enable `--pre-touch`.

2. **Check entity counts**: `/minecraft:tps` and a spark health report. If
   entity count is >1500, that's your problem regardless of TPS.

3. **Check chunk load count**: `/spark health`. If loaded chunks >8000 for 20
   players, your `view-distance` is too high or players are too spread out.

---

## 8. Summary config for your exact server

```yaml
# config/leaf-global.yml — tuned for 6 GB Earth SMP, 70 plugins, ProtocolLib

misc:
  smp-preset:
    preset: donut-smp                    # 15 optimization flags, SMP-tuned
  memory-reduction:
    level: conservative                  # ~70-200 MB heap reduction

performance:
  reduce-packets:
    cache-entity-motion-packet: false    # OFF — you use ProtocolLib
    # (filterClientboundSetEntityMotionPacket stays true via the preset)
  plugin-load:
    prewarm-plugin-jars: true
    prewarm-threads: 4
    log-per-plugin-load-time: true

# server.properties
view-distance: 6                         # Earth SMPs don't need 10+ chunks
simulation-distance: 4                   # entities beyond this don't tick

# Generated start.sh (see docs/JVM-PRESETS.md):
#   bash scripts/generate-start-sh.sh smp-medium > start.sh
# Gives: -Xms5120m -Xmx5120m, G1GC, 2M regions, Aikar's new flags
```

This is a known-good starting point for your stack. From here, measure with
spark and adjust the one or two flags that your specific workload stresses.
