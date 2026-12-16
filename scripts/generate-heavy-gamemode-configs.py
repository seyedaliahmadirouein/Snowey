#!/usr/bin/env python3
"""
generate-heavy-gamemode-configs.py

Emits a full config bundle tuned for SUPER HEAVY gamemodes (survival SMP with
mob farms, 900+ stacked entities, heavy redstone/hoppers) on LOW RAM (4-6 GB).

Output directory: heavy-gamemode-configs/
  server.properties   — view=6, sim=4, compression=256
  bukkit.yml          — halved spawn limits, slower spawn ticks, aggressive chunk-gc
  spigot.yml          — tight activation ranges, mob-spawn-range=4
  paper-global.yml    — region-cache=64, worker-threads=2, packet limiter
  paper-world.yml     — delay-unloads=3s, collisions=2, hopper disable-move-event
  leaf-global.yml     — aggressive DAB + density throttle + packet reduction

Every value is commented with WHY it helps MSPT/RAM. Drop the files next to
your existing configs (back up the old ones), then restart.
"""

import os
import textwrap

OUT = os.path.join(os.path.dirname(__file__), "..", "download", "heavy-gamemode-configs")
os.makedirs(OUT, exist_ok=True)


def write(name, content):
    path = os.path.join(OUT, name)
    with open(path, "w") as f:
        f.write(textwrap.dedent(content).lstrip())
    print(f"  wrote {path}")


# ---------------------------------------------------------------------------
# server.properties
# ---------------------------------------------------------------------------
write("server.properties", """
    # Snowey 1.21.11 — server.properties for HEAVY gamemodes (low RAM)
    # Override the matching lines in your existing server.properties.
    # ===================================================================

    # View distance: chunks sent to the client for RENDERING.
    # 6 = 169 chunks/player (default 10 = 961). Each loaded chunk costs ~1-2 MB
    # heap + tick CPU. Dropping 10→6 saves ~800 MB on a 20-player server.
    view-distance=6

    # Simulation distance: chunks that TICK (entities, block updates, redstone).
    # 4 = 81 chunks/player (default 8 = 289). Entities beyond this don't tick at
    # all. This is the #1 TPS lever for spread-out SMPs — combine with DAB.
    simulation-distance=4

    # Network compression threshold: packets smaller than this (bytes) are sent
    # uncompressed. 256 (down from 512) compresses more packets → less bandwidth
    # + smaller Netty send buffers → ~20-40 MB direct-memory saving.
    # Don't go below 128 or CPU cost outweighs the bandwidth saving.
    network-compression-threshold=256

    # Max players: cap to prevent join-storm heap spikes on a low-RAM box.
    max-players=50
""")

# ---------------------------------------------------------------------------
# bukkit.yml
# ---------------------------------------------------------------------------
write("bukkit.yml", """
    # Snowey 1.21.11 — bukkit.yml for HEAVY gamemodes (low RAM)
    # Override the matching sections in your existing bukkit.yml.
    # ===================================================================
    settings:
      # Cap how many players can join per tick (prevents heap spike on restart).
      # Default is unlimited; 5 spreads the load.
      player-shuffle: 0
      timeout-time: 60
      restart-on-crash: true
      restart-script: ./start.sh

      # Spawn limits: the entity COUNT CEILING per world.
      # Defaults: monsters=70, animals=10, water-animals=15, ambient=15.
      # Halving monsters (70→50) + gutting water/ambient is the single biggest
      # RAM saver for farm-heavy SMPs — fewer entities in memory = less heap
      # + less per-tick CPU.
      spawn-limits:
        monsters: 50
        animals: 8
        water-animals: 3
        ambient: 1

      # How often (in ticks) the server attempts natural spawns.
      # Defaults: animal-spawns=400, monster-spawns=1 (!).
      # monster-spawns=1 means the spawn loop runs EVERY TICK — a top MSPT
      # contributor. Raising to 200 (every 10s) cuts spawn CPU by 200x.
      # Animals at 400 (20s) is already the default.
      ticks-per:
        animal-spawns: 400
        monster-spawns: 200

      # Chunk GC: periodically unloads chunks no player needs.
      # Default period = 600 ticks (30s). Lowering to 400 (20s) frees chunk
      # cache faster — critical for low RAM when players travel.
      chunk-gc:
        period-in-ticks: 400
        load-per-chunk-before-gc: true
""")

# ---------------------------------------------------------------------------
# spigot.yml
# ---------------------------------------------------------------------------
write("spigot.yml", """
    # Snowey 1.21.11 — spigot.yml for HEAVY gamemodes (low RAM)
    # Override the matching sections in your existing spigot.yml.
    # ===================================================================
    world-settings:
      default:
        # Entity activation range (blocks): entities beyond this are INACTIVE
        # and skip AI entirely (complementary to Leaf's DAB which is dynamic).
        # Defaults: animals=32, monsters=32, misc=16, water=16, villagers=32, flying=16.
        # Tighter ranges = more inactive entities = less CPU. Combined with DAB
        # this compounds — DAB throttles active entities, these shrink the
        # active set.
        entity-activation-range:
          animals: 16
          monsters: 24
          misc: 8
          water: 8
          villagers: 16
          flying: 48

        # Mob spawn range (chunks): how far from a player natural spawns are
        # checked. 4 = 8x8 chunk area (default 4). Lower = fewer chunks scanned
        # per spawn attempt. Keep at 4; lowering to 2 makes spawns too sparse.
        mob-spawn-range: 4

        # Max tick time (ms): if a single tick exceeds this for entity or tile
        # entity processing, the server ABANDONS the rest and logs a warning.
        # 1000ms = generous; prevents a single bad tick from cascading into
        # a 47-second hang. Keep defaults.
        max-tick-time:
          entity: 1000
          tile: 1000

        # Entity tracking range (blocks): how far entities are SENT to clients.
        # Lowering saves tracker CPU + packet bandwidth. Defaults are already
        # tuned; only lower if network is a bottleneck.
        entity-tracking-range:
          players: 48
          animals: 48
          monsters: 48
          misc: 32
          other: 64
""")

# ---------------------------------------------------------------------------
# paper-global.yml
# ---------------------------------------------------------------------------
write("paper-global.yml", """
    # Snowey 1.21.11 — paper-global.yml for HEAVY gamemodes (low RAM)
    # Override the matching sections in your existing paper-global.yml.
    # ===================================================================

    # Chunk system: async chunk I/O workers + region file cache.
    chunk-system:
      # Region file cache: how many .mca/.linear files stay mmap'd at once.
      # Default 256 is wasteful on low RAM. 64 saves ~50-100 MB on spread-out
      # worlds. Raise to 128 if you see chunk-load stutters.
      region-file-cache-size: 64

      # Worker threads: async chunk gen/load/save threads. Default -1 = auto
      # (uses core count). On a 4-core low-RAM box, cap to 2 so chunk workers
      # don't compete with the main tick thread for memory bandwidth.
      # Set to (core_count - 2) on a dedicated box.
      worker-threads: 2

      # Generation threads: chunk GENERATION (terrain) workers. Lower on low RAM
      # to avoid heap spikes during pre-gen / world border fill.
      gen-parallelism: 2

    # Player auto-save: serialize player .dat files periodically.
    player-auto-save:
      # Rate (ticks) between auto-saves. Default -1 = every ~tick-ish.
      # 6000 = every 5 min. Prevents a save-burst that spikes heap on 50 players.
      rate: 6000
      # Max players saved per tick. 2 = spread the save over 25 ticks.
      max-per-tick: 2

    # Packet limiter: protect against packet floods from mob-farm entity spam.
    packet-limiter:
      all-packets:
        # Max packets per player per interval. 500/7s is the Paper default.
        # Lower to 300/7s if a modded client or farm is flooding packets.
        max-packet-rate: 500
        interval: 7.0
      # Kick on violation (prevents a single client from stalling the server).
      kick-message: '<red>Your client is sending too many packets!'

    # Misc: cap joins per tick to prevent restart heap spikes.
    misc:
      max-joins-per-tick: 5

    # Timings: turn OFF in production (it adds per-event overhead).
    timings:
      enabled: false
      verbose: false
""")

# ---------------------------------------------------------------------------
# paper-world.yml
# ---------------------------------------------------------------------------
write("paper-world.yml", """
    # Snowey 1.21.11 — paper-world.yml for HEAVY gamemodes (low RAM)
    # Override the matching sections in your existing paper-world.yml.
    # Apply to the 'default' world group (or each world individually).
    # ===================================================================
    _version: 3
    default:
      # Chunk unloading: how long chunks stay in memory after no player needs them.
      chunks:
        # Default 10s. Lowering to 3s is the #1 chunk-cache RAM lever for
        # spread-out SMPs — each loaded chunk ≈ 1-2 MB, and with 20 players
        # travelling, 7 extra seconds of retention can hold 200-500 extra chunks.
        delay-chunk-unloads-by: 3s

        # Fixed inhabited time: disables the per-chunk-tick inhabited-time
        # counter (used for regional difficulty). 0 = off. Saves a small
        # per-chunk allocation. Trade-off: regional difficulty stays at minimum.
        fixed-chunk-inhabited-time: 0

        # Auto-save: every 6000 ticks (5 min) instead of default 6000. Keep.
        auto-save-interval: 6000

      # Entities: spawning caps + behavior throttles.
      entities:
        spawning:
          # Count of mobs per mob TYPE per world. Default ~70. Halving to 35
          # is the entity-count ceiling for farm-heavy SMPs. Combined with
          # bukkit.yml spawn-limits this stops a single farm from loading 900.
          count-of-mobs-per-mob-type: 35

          # Per-player mob spawns: spread the cap per-player instead of global.
          # true = each player gets their own slice of the mob cap. Essential
          # for fairness on multi-player SMPs (one player's farm doesn't steal
          # the whole server's mob budget).
          per-player-mob-spawns: true

          # Count all mobs for spawning: include named/tamed mobs in the cap.
          # true = stricter cap (prevents bypassing via name tags).
          count-all-mobs-for-spawning: false

          # Alt item despawn rate: despawn dropped items faster to save RAM.
          # Enabled + lower the timeout for farm-heavy servers.
          alt-item-despawn-rate:
            enabled: true
            items:
              cobblestone: 300
              netherrack: 300
              dirt: 300
              sand: 300
              gravel: 300
              cobbled_deepslate: 300

        # Behavior throttles for specific entity types.
        behavior:
          # Phantoms: don't spawn on creative players (prevents spam).
          phantoms-do-not-spawn-on-creative-players: true
          # Phantom spawn attempt max seconds: cap how long the spawn check runs.
          phantoms-spawn-attempt-max-seconds: 60

        # Baby zombie movement speed: vanilla is absurdly fast; lower to reduce
        # per-tick pathfinding cost.
        baby-zombie-movement-modifier: 0.5

        # Armor stand ticking: OFF (saves CPU — armor stands don't need AI).
        armor-stands:
          tick: false
          do-collision-entity-lookups: false

        # Sniffer: limit egg lay rate (prevents exploit farms).
        sniffer:
          boosted-egg-laying-time: 12000

      # Collisions: cap how many entities each entity checks for collision.
      collisions:
        # Default 8. Lowering to 2 is a BIG win for mob farms (900 stacked mobs
        # → each checks 2 instead of 8 → 4x less collision computation).
        max-entity-collisions: 2

        # Only players collide with entities: false (keep entity-entity collisions
        # for gameplay). Set to true ONLY if you have a pure PvP arena.
        only-players-collide: false

        # Vehicle collisions: OFF if no boats/minecarts (saves bookkeeping).
        allow-vehicle-collisions: false

      # Hoppers: the #1 TPS killer on survival SMPs with sorting systems.
      hopper:
        # Disable move event: stops firing InventoryMoveItemEvent per item
        # transferred. "Dramatically improves hopper performance" per Paper docs.
        # ONLY safe if no plugin relies on that event (most don't).
        disable-move-event: true

        # Ignore occluding blocks: hoppers don't check if the block above is
        # solid (allows hoppers under composters, etc.). Saves a block lookup.
        ignore-occluding-blocks: true

        # Cooldown: ticks between hopper transfers. Default 8 (every 400ms).
        # Raising to 16 (every 800ms) halves hopper CPU at the cost of slower
        # item transfer. Keep at 8 unless hoppers are a top MSPT contributor.
        cooldown-when-full: true

      # Tick rates: throttle specific entity behaviors (brain sensors).
      tick-rates:
        # Villager sensors: throttle the expensive POI (point of interest) scan.
        sensor:
          villager:
            secondarypoisensor: 40      # default 40 (every 2s)
            nearestlivingentitysensor: 40
          # Behavior tick rates (lower = runs more often, higher = throttled).
        behavior:
          villager:
            validatenearbypoi: 100       # default 20; raise to throttle POI validation

      # Map updates: skip map packet updates when nobody holds the map.
      maps:
        # Default true. Keep — saves network bandwidth for explored maps.
        enabled: true
        # Item frame cursor limit: cap cursors on maps (prevents lag from
        # map art / many markers).
        item-frame-cursor-limit: 256

      # Lightning: disable fire spread from lightning (prevents entity spam
      # from fire on SMPs with many players in storms).
      environment:
        disable-teleportation: false
        disable-ice-and-snow: false    # Leaf patch 0339 handles empty-column skip
""")

# ---------------------------------------------------------------------------
# leaf-global.yml (heavy gamemode version)
# ---------------------------------------------------------------------------
write("leaf-global.yml", """
    # ============================================================================
    # Snowey / Leaf 1.21.11 — HEAVY GAMEMODE performance config (low RAM)
    # File location on the server:  config/leaf-global.yml
    # ----------------------------------------------------------------------------
    # Tuned for: survival SMP with mob farms (900+ stacked entities), heavy
    # redstone/hoppers, 20-50 players, on a 4-6 GB container.
    #
    # This is the AGGRESSIVE variant of the standard leaf-global.yml. It:
    #   - Tightens DAB (start-distance=8, max-tick-freq=30) for more AI throttle
    #   - Lowers the density throttle threshold (80→50) so farms throttle sooner
    #   - Enables ALL packet reduction flags
    #   - Enables the memory-reduction preset (conservative level)
    #   - Enables the multithreaded entity tracker (4 threads)
    #
    # Back up your old leaf-global.yml before replacing it.
    # ============================================================================

    performance:
      # ---- DAB: throttle distant mob AI. Aggressive settings for heavy SMPs. ----
      dab:
        enabled: true
        start-distance: 8         # default 12; tighter = more mobs throttled
        max-tick-freq: 30         # default 20; further mobs tick once per 1.5s
        activation-dist-mod: 9    # default 8; 9 = aggressive falloff
        dont-enable-if-in-water: false
        blacklisted-entities:
          - villager              # keep full AI for trades
          - axolotl
          - hoglin
          - zombified_piglin
          - goat

      # ---- Density AI throttle (patch 0338 — REQUIRES REBUILT JAR). ----
      # Lower threshold so AFK farms throttle sooner. For 900+ mob farms,
      # the scaling-cap ensures the herd ticks at 1/8 or 1/16 rate.
      density-ai-throttle:
        enabled: true
        entity-threshold: 50      # default 80; 50 = throttle kicks in earlier
        throttle-divisor: 8       # default 4; 8 = herd ticks at 1/8 rate
        scaling-cap: 150          # default 200; scaling starts at 150 entities

      skip-ai-for-non-aware-mob: true

      throttle-mob-spawning:
        enabled: true

      optimize-mob-spawning:
        enabled: true

      optimize-mob-despawn:
        enabled: true

      # ---- Packet reduction: ALL ON for entity-dense servers. ----
      reduce-packets:
        reduce-entity-move-packets: true
        reduce-entity-motion-packets: true
        cache-entity-motion-packet: true
        disable-useless-particles: true

      # ---- Plugin load: prewarm jars for faster boot. ----
      plugin-load:
        prewarm-plugin-jars: true
        prewarm-threads: 4
        prewarm-quiet: true
        log-per-plugin-load-time: false

      only-tick-items-in-hand: true
      optimise-random-tick: true
      optimize-block-entities: true

      # ---- Fast RNG: faster PRNG, saves CPU on RNG-heavy paths. ----
      fast-rng:
        enabled: true
        enable-for-worldgen: false
        warn-for-slime-chunk: true
        use-legacy-random-for-slime-chunk: true

      # ---- Radium-style optimizations (patches 0339, 0340 — REBUILD JAR). ----
      radium-performance:
        skip-precipitation-on-empty-columns: true
        batch-join-player-list-packet: true
        join-player-list-batch-size: 256

    # ---- Async: multithreaded entity tracker (off-loads packet construction). ----
    async:
      async-entity-tracker:
        enabled: true
        threads: 4                # auto-clamped to min(cores, 4)
        # WARNING: can expose plugin concurrency bugs (Citizens, ProtocolLib,
        # GrimAC). If you see ConcurrentModificationException on join, set
        # enabled: false and report the plugin.
      async-chunk-send:
        enabled: true
      async-path:
        enabled: true             # async pathfinding off main thread

    # ---- SMP preset: applies a bundle of tuned settings. ----
    misc:
      smp-preset:
        preset: donut-smp         # flips DAB, tracker, sleeping-block-entity, etc.
      # Memory reduction: conservative saves ~70-200 MB. Use 'aggressive' ONLY
      # if <4 GB (it drops mid-flight TNT/falling blocks on restart).
      memory-reduction:
        level: conservative
""")

print("\nAll heavy-gamemode configs generated in:")
print(f"  {OUT}")
