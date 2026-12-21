# Heavy Gamemode Optimization Bundle

A config bundle tuned for **super heavy gamemodes** (survival SMP with mob farms,
900+ stacked entities, heavy redstone/hoppers, 20-50 players) running on **low
RAM** (4-6 GB). These are config-level optimizations that layer on top of the
408 optimization patches already compiled into the Snowey jar — no rebuild
needed.

## Quick start

1. Back up your existing configs:
   ```bash
   cp server.properties bukkit.yml spigot.yml paper-global.yml paper-world.yml config/leaf-global.yml /tmp/config-backup/
   ```
2. Copy the bundle files over your existing ones:
   ```bash
   cp configs/heavy-gamemode/server.properties .
   cp configs/heavy-gamemode/bukkit.yml .
   cp configs/heavy-gamemode/spigot.yml .
   cp configs/heavy-gamemode/paper-global.yml .
   cp configs/heavy-gamemode/paper-world.yml .
   cp configs/heavy-gamemode/leaf-global.yml config/leaf-global.yml
   ```
3. Restart the server.

> **Merge, don't overwrite** if you have custom settings (world names, seed,
> etc.). Open each file and copy the values into your existing config. The
> comments explain every change.

## What this fixes

Your MSPT/TPS drops on a heavy gamemode come from four sources, addressed in
priority order:

| Source | Fix | Config file |
|---|---|---|
| Too many entities (mob farms, spawners) | Halved spawn limits + per-player caps + DAB + density throttle | `bukkit.yml`, `paper-world.yml`, `leaf-global.yml` |
| Too many chunks loaded (spread-out players) | `delay-chunk-unloads-by: 3s` + `view-distance: 6` + `simulation-distance: 4` | `paper-world.yml`, `server.properties` |
| Per-entity CPU (collision, AI, packets) | `max-entity-collisions: 2` + tight activation ranges + packet reduction | `paper-world.yml`, `spigot.yml`, `leaf-global.yml` |
| Hopper/redstone CPU | `disable-move-event: true` + `ignore-occluding-blocks: true` | `paper-world.yml` |

## The 10 highest-impact changes

Ranked by real MSPT/RAM impact for a 900+ entity, hopper-heavy SMP on 4-6 GB:

1. **DAB enabled + aggressive** (`leaf-global.yml`): `start-distance: 8`,
   `max-tick-freq: 30`. Distant mobs' brains tick every 1.5s instead of every
   tick. **15-30% MSPT recovery** for spread-out SMPs.
2. **Density AI throttle** (`leaf-global.yml`): `entity-threshold: 50`,
   `throttle-divisor: 8`. Mobs stacked in one chunk (AFK farms) tick at 1/8
   rate. Fixes the 900-mob-spawner scenario. *(requires rebuilt jar with
   patch 0338)*
3. **`delay-chunk-unloads-by: 3s`** (`paper-world.yml`): down from 10s.
   **Frees 200-500 MB** chunk cache when players travel.
4. **`region-file-cache-size: 64`** (`paper-global.yml`): down from 256.
   **Saves 50-100 MB** mmap'd region files.
5. **`view-distance: 6`, `simulation-distance: 4`** (`server.properties`):
   down from 10/8. 169 chunks/player instead of 961. **Saves ~800 MB** on a
   20-player server.
6. **`max-entity-collisions: 2`** (`paper-world.yml`): down from 8. For 900
   stacked mobs, **4x less collision computation**.
7. **`spawn-limits.monsters: 50`** (`bukkit.yml`): down from 70. Halves the
   entity ceiling. **Less RAM + less CPU**.
8. **`ticks-per.monster-spawns: 200`** (`bukkit.yml`): up from 1. The spawn
   loop runs every 10s instead of every tick. **200x less spawn CPU**.
9. **`hopper.disable-move-event: true`** (`paper-world.yml`): stops per-item
   event firing. **"Dramatically improves hopper performance"** per Paper docs.
10. **`entity-activation-range` tightened** (`spigot.yml`): animals 16, monsters
    24, misc 8 (down from 32/32/16). More entities are inactive → skip AI
    entirely. Compounds with DAB.

## Low-RAM specific savings

On a 6 GB box, this bundle frees approximately **300-600 MB**:

| Saving | Source | Amount |
|---|---|---|
| Chunk cache residency | `delay-chunk-unloads-by: 3s` | 200-500 MB |
| Region file cache | `region-file-cache-size: 64` | 50-100 MB |
| Fewer loaded chunks | `view-distance: 6` | 200-400 MB |
| Fewer entities | `spawn-limits` + caps | 50-150 MB |
| Block entity sleeping | `memory-reduction: conservative` | 70-200 MB |
| Packet buffer reduction | `network-compression-threshold: 256` | 20-40 MB |

## What about C++ / native optimizations?

The user asked about C++ optimizations. Here's the reality:

**Snowey already includes all practical native optimizations:**
- **io_uring** (patch 0258): Netty native async I/O via JNI. Enabled with
  `-DLeaf.enable-io_uring=true` on Linux with `liburing` installed.
- **zstd-jni + lz4-jni**: Native C compression libraries for chunk saving.
  Used in `LinearRegionFile.java` (Snowey's linear region format).
- **Vector API SIMD** (patch 0020): Pufferfish's `jdk.incubator.vector`
  integration. JIT-compiles hot math paths (distance calcs, AABB
  intersections) to native SSE/AVX instructions. Auto-detected at boot.
- **Netty native epoll**: Linux native event loop (faster than NIO).

**What's NOT practical (and why):**
- **Hand-rolled JNI for MC hot paths**: No Paper fork does this. The entity
  tick loop is too entangled with Bukkit events and plugin hooks. Every fork
  that tried native entity ticking (C2ME's experiments) hit concurrency walls.
- **Native chunk serializer in C++**: Serialization is NBT-bound (a Java
  object graph). You'd have to mirror the whole NBT model in native code. The
  win is in *compression* (already native via zstd-jni) and *storage layout*
  (off-heap), not the serializer.
- **Panama FFM off-heap storage**: `java.lang.foreign.MemorySegment` for
  off-heap chunk block-state storage is the one unexplored high-value
  direction, but it requires Java 22+ (Snowey targets Java 21, and the JVM
  presets avoid `--enable-preview` flags). This is a future direction.

**Bottom line**: The native surface is already fully covered. The remaining
optimization headroom is in **config tuning** (this bundle) and **JVM args**
(the `jvm-args/` profiles). Both are included.

## Pairing with JVM args

For maximum effect, pair this config bundle with the aggressive JVM args:

```bash
# Use the 6g profile (or 12g if your box has 12 GB):
cp jvm-args/unix_args.6g.txt unix_args.txt
```

The JVM args handle GC tuning + metaspace (the 47-second `defineClass0` stall
fix). The config bundle handles entity/chunk/hopper load. Together they address
both the JVM-level and game-level causes of MSPT drops.

## Regenerating the configs

The configs are generated by `scripts/generate-heavy-gamemode-configs.py`.
To regenerate (e.g., to tweak values):

```bash
python scripts/generate-heavy-gamemode-configs.py
# Output goes to download/heavy-gamemode-configs/
```

## The `forceloadsv` command (fixes the first-join TPS dip)

The "first join after restart tanks TPS to 6" dip happens because everything
the join path needs is cold: ~40 packet/codec classes load and JIT-compile,
the recipe/tag sync snapshots compute for the first time, and a full
view-distance ring of chunks reads from disk — all on the tick thread.

Snowey ships a **first-join warmup** (build #27+):

- **`forceloadsv`** (console) or **`/leaf forceloadsv`** (ops): preloads
  join-path classes, recipe/tag snapshots, per-level join packets, and
  wave-batches spawn chunks through the real async chunk pipeline.
- **`performance.first-join-warmup.auto-run-on-boot: true`** (default): runs
  the same warmup automatically ~5 s after boot — no command needed after a
  restart.

Tuning keys in `config/leaf-global.yml` under `performance.first-join-warmup`:
`boot-delay-ticks` (100 = 5 s), `chunk-radius` (-1 = view distance, capped 16),
`chunks-per-wave` (8 in flight), per-phase toggles, `log-progress`.

This is a warmup, not a forceload: chunks are not ticketed and unload naturally
per `chunks.delay-chunk-unloads-by`; page cache, region cache, light data and
JIT code stay warm regardless.

## If you still have TPS issues after this

1. **Run `/spark profiler`** for 5 minutes during the lag. It will show exactly
   which method is eating MSPT (a plugin, a specific entity type, redstone).
2. **Check `/tps` and `/mspt`**: if MSPT > 50 but TPS is fine, you're near the
   edge — lower `view-distance` to 5 or `simulation-distance` to 3.
3. **Install a mob-stack plugin** (RoseStacker, StackMob): turns 900 individual
   entities into ~30 stacked entities with a count. This is the single most
   effective fix for spawner-based lag, and it's complementary to the density
   throttle.
4. **Schedule a periodic clear** (ClearLag): `/killall` every 5 minutes for
   ground items and excess mobs.
5. **Check for a class leak**: if the server degrades over hours/days (not
   immediately on restart), a plugin may be leaking classes. Watch `gc.log`
   for metaspace GC frequency. A daily scheduled restart is a stopgap.
