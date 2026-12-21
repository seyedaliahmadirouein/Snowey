package org.dreeam.leaf.util;

import io.papermc.paper.FeatureHooks;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.gamerules.GameRules;
import org.dreeam.leaf.config.LeafConfig;
import org.dreeam.leaf.config.modules.opt.FirstJoinWarmup;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Preloads everything the first player join loads — but BEFORE anyone joins.
 * Backs the {@code /forceloadsv} command; see {@link FirstJoinWarmup} for why.
 *
 * <h2>What runs where</h2>
 * <ul>
 *   <li><b>Main-thread phase</b> (a few ms, via {@code MinecraftServer.execute}):
 *       join-path classloading, recipe snapshot, tags snapshot and the
 *       per-level join packets (border / time / spawn position). These read
 *       game state, so they must run on the tick thread.</li>
 *   <li><b>Chunk phase</b> (background daemon thread): wave-batched preload
 *       of spawn chunks through {@code World#getChunkAtAsync} — the exact same
 *       production pipeline a real join uses, so every cache the first join
 *       touches (region file cache, page cache, light data, chunk GC
 *       generation) is warm when the real player arrives.</li>
 * </ul>
 *
 * <h2>Safety</h2>
 * Every step is wrapped so a failure logs and the warmup continues; the
 * warmup can never break booting, ticking or joining. Chunks loaded here are
 * not ticketed, so they unload naturally per
 * {@code chunks.delay-chunk-unloads-by} — this is a warmup, not a forceload.
 */
public final class FirstJoinWarmupRunner {

    private FirstJoinWarmupRunner() {
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile boolean doneOnce = false;
    private static volatile String lastSummary = "not run yet";

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static boolean hasRun() {
        return doneOnce;
    }

    public static String getLastSummary() {
        return lastSummary;
    }

    // -------------------------------------------------------------------------
    // Entry points
    // -------------------------------------------------------------------------

    /**
     * Boot auto-warmup: a daemon thread that waits for the server to start
     * ticking, then waits {@link FirstJoinWarmup#bootDelayTicks} more ticks
     * and fires the warmup. Uses no Bukkit scheduler so it is safe to start
     * from config load, before the world is even up.
     */
    public static void scheduleBootWarmup() {
        if (!FirstJoinWarmup.autoRunOnBoot || FirstJoinWarmup.bootDelayTicks < 0) {
            return;
        }
        final Thread boot = new Thread(() -> {
            try {
                // Wait for the dedicated server to come up (getServer() is null
                // while main() is still in early bootstrap).
                MinecraftServer server = null;
                for (int i = 0; i < 3600 && server == null; i++) { // up to 30 min
                    server = MinecraftServer.getServer();
                    if (server == null) {
                        TimeUnit.MILLISECONDS.sleep(500);
                    }
                }
                if (server == null) {
                    return; // never booted / shutting down
                }
                // Wait boot-delay-ticks of actual server ticks.
                final int startTick = MinecraftServer.currentTick;
                while (MinecraftServer.currentTick - startTick < FirstJoinWarmup.bootDelayTicks) {
                    TimeUnit.MILLISECONDS.sleep(100);
                    final MinecraftServer check = MinecraftServer.getServer();
                    if (check == null || check.isStopped()) {
                        return; // server stopped before the warmup fired
                    }
                }
                runWarmup("boot auto-warmup");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable t) {
                LeafConfig.LOGGER.warn("[forceloadsv] Boot auto-warmup skipped: {}", t.toString());
            }
        }, "Leaf-FirstJoinWarmup-Boot");
        boot.setDaemon(true);
        boot.start();
    }

    /** Kick off the warmup (command or boot auto-run). */
    public static void runWarmup(final String source) {
        if (!RUNNING.compareAndSet(false, true)) {
            LeafConfig.LOGGER.warn("[forceloadsv] Warmup already running (triggered by {}), ignoring.", source);
            return;
        }
        LeafConfig.LOGGER.info("[forceloadsv] First-join warmup starting ({}): preloading join-path classes, "
            + "recipes, tags, packets and spawn chunks in the background...", source);

        // Phase 1 (main thread): class + snapshot + packet warmup, then hand
        // over to the chunk phase on a background thread.
        MinecraftServer.getServer().execute(() -> {
            int classes = 0, levels = 0;
            long startNs = System.nanoTime();
            try {
                if (FirstJoinWarmup.warmClassLoading) {
                    classes = warmJoinPathClasses();
                }
                if (FirstJoinWarmup.warmRecipes) {
                    final RecipeManager recipeManager = MinecraftServer.getServer().getRecipeManager();
                    recipeManager.getSynchronizedItemProperties();
                    recipeManager.getSynchronizedStonecutterRecipes();
                }
                if (FirstJoinWarmup.warmTags) {
                    TagNetworkSerialization.serializeTagsToNetwork(MinecraftServer.getServer().registries());
                }
                if (FirstJoinWarmup.warmJoinPackets) {
                    for (final ServerLevel level : MinecraftServer.getServer().getAllLevels()) {
                        warmLevelPackets(level);
                        levels++;
                    }
                }
            } catch (Throwable t) {
                LeafConfig.LOGGER.error("[forceloadsv] Main-thread warmup step failed (continuing):", t);
            }
            final double ms = (System.nanoTime() - startNs) / 1e6;
            LeafConfig.LOGGER.info("[forceloadsv] Main-thread phase done in {} ms ({} classes, {} levels warmed)",
                String.format(Locale.ROOT, "%.1f", ms), classes, levels);

            // Phase 2 (background): chunk preload.
            final Thread chunks = new Thread(() -> {
                long chunkStartNs = System.nanoTime();
                int loaded = 0;
                try {
                    loaded = runChunkPhase();
                } catch (Throwable t) {
                    LeafConfig.LOGGER.error("[forceloadsv] Chunk preload failed (warmup so far stays valid):", t);
                } finally {
                    doneOnce = true;
                    RUNNING.set(false);
                    final double chunkMs = (System.nanoTime() - chunkStartNs) / 1e6;
                    lastSummary = String.format(Locale.ROOT, "%d chunks warmed in %.1f s",
                        loaded, chunkMs / 1000.0);
                    if (FirstJoinWarmup.logProgress) {
                        LeafConfig.LOGGER.info("[forceloadsv] Done. {}. First join will be warm.", lastSummary);
                    }
                }
            }, "Leaf-FirstJoinWarmup-Chunks");
            chunks.setDaemon(true);
            chunks.start();
        });
    }

    // -------------------------------------------------------------------------
    // Phase 1: class / snapshot / packet warmup (main thread)
    // -------------------------------------------------------------------------

    /**
     * Load + initialize the packet and codec classes the join path touches.
     * Each entry is optional: {@code Class.forName} failures are skipped so
     * a renamed class in a future MC version degrades gracefully instead of
     * breaking the warmup.
     */
    private static int warmJoinPathClasses() {
        final String[] classNames = {
            // Login / config packets sent to every joining player
            "net.minecraft.network.protocol.game.ClientboundLoginPacket",
            "net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket",
            "net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket",
            "net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket",
            "net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket",
            "net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket",
            "net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket",
            "net.minecraft.network.protocol.game.ClientboundSetExperiencePacket",
            "net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket",
            "net.minecraft.network.protocol.game.ClientboundRotateHeadPacket",
            // Player info list (a known first-join allocation spike on big servers)
            "net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket",
            "net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket",
            // Level info + chunk send pipeline
            "net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket",
            "net.minecraft.network.protocol.game.ClientboundSetTimePacket",
            "net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket",
            "net.minecraft.network.protocol.game.ClientboundGameEventPacket",
            "net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket",
            "net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket",
            "net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket",
            "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData",
            "net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData",
            "net.minecraft.network.protocol.game.ClientboundCommandsPacket",
            // Entity tracking packets fired as the player's chunks stream in
            "net.minecraft.network.protocol.game.ClientboundAddEntityPacket",
            "net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket",
            "net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket",
            "net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket",
            "net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket",
            "net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket",
            "net.minecraft.network.protocol.game.ClientboundSoundPacket",
            "net.minecraft.network.protocol.game.ClientboundEntityEventPacket",
            // Serverbound packets the client fires right after join
            "net.minecraft.network.protocol.game.ServerboundMovePlayerPacket",
            "net.minecraft.network.protocol.game.ServerboundPlayerActionPacket",
            "net.minecraft.network.protocol.game.ServerboundInteractPacket",
            "net.minecraft.network.protocol.game.ServerboundContainerClickPacket",
            "net.minecraft.network.protocol.game.ServerboundSetCreativeItemSlotPacket",
            "net.minecraft.network.protocol.game.ServerboundUseItemPacket",
            "net.minecraft.network.protocol.game.ServerboundUseItemOnPacket",
            // Codecs / protocol machinery
            "net.minecraft.network.RegistryFriendlyByteBuf",
            "net.minecraft.network.protocol.game.GameProtocols",
            "net.minecraft.tags.TagNetworkSerialization",
        };
        int loaded = 0;
        for (final String name : classNames) {
            try {
                Class.forName(name, true, FirstJoinWarmupRunner.class.getClassLoader());
                loaded++;
            } catch (Throwable ignored) {
                // Optional: class may have been renamed in this MC version.
            }
        }
        return loaded;
    }

    /** Build the join-state packets {@code sendLevelInfo} sends, per level. */
    private static void warmLevelPackets(final ServerLevel level) {
        try {
            new ClientboundInitializeBorderPacket(level.getWorldBorder());
            new ClientboundSetTimePacket(level.getGameTime(), level.getDayTime(),
                level.getGameRules().get(GameRules.ADVANCE_TIME));
            new ClientboundSetDefaultSpawnPositionPacket(level.getRespawnData());
            new ClientboundGameEventPacket(ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START, 0.0F);
        } catch (Throwable t) {
            LeafConfig.LOGGER.warn("[forceloadsv] Packet warmup skipped for level {}: {}",
                level.getWorld().getName(), t.toString());
        }
    }

    // -------------------------------------------------------------------------
    // Phase 2: chunk preload (background thread)
    // -------------------------------------------------------------------------

    /**
     * Wave-batched spawn-chunk preload via Paper's async chunk API. Chunks are
     * ordered in expanding rings around spawn so the spawn-adjacent chunks
     * (what the first join actually needs) complete first. Each wave waits for
     * all its futures, then pauses briefly so the main thread breathes.
     */
    private static int runChunkPhase() throws InterruptedException {
        final MinecraftServer server = MinecraftServer.getServer();
        int totalLoaded = 0;

        for (final ServerLevel level : server.getAllLevels()) {
            if (server.isStopped()) {
                return totalLoaded;
            }
            final World world = level.getWorld();
            final Location spawn = world.getSpawnLocation();

            final int radius = FirstJoinWarmup.chunkRadius >= 0
                ? FirstJoinWarmup.chunkRadius
                : Math.min(FeatureHooks.getViewDistance(level), 16);
            if (radius < 0) {
                continue;
            }

            final int centerCX = spawn.getBlockX() >> 4;
            final int centerCZ = spawn.getBlockZ() >> 4;

            // Collect ring coordinates: (r, x, z) for every chunk in radius.
            final List<int[]> coords = new ArrayList<>((2 * radius + 1) * (2 * radius + 1));
            for (int r = 0; r <= radius; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
                            coords.add(new int[]{centerCX + dx, centerCZ + dz});
                        }
                    }
                }
            }
            final int total = coords.size();
            int loadedForWorld = 0;

            if (FirstJoinWarmup.logProgress) {
                LeafConfig.LOGGER.info("[forceloadsv] Preloading {} spawn chunks (radius {}) for '{}'...",
                    total, radius, world.getName());
            }

            final int waveSize = Math.max(1, FirstJoinWarmup.chunksPerWave);
            for (int i = 0; i < coords.size(); i += waveSize) {
                if (server.isStopped()) {
                    return totalLoaded;
                }
                final List<int[]> wave = coords.subList(i, Math.min(i + waveSize, coords.size()));
                final List<CompletableFuture<org.bukkit.Chunk>> futures = new ArrayList<>(wave.size());
                for (final int[] pos : wave) {
                    futures.add(world.getChunkAtAsync(pos[0], pos[1]));
                }
                try {
                    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
                    loadedForWorld += wave.size();
                } catch (Throwable t) {
                    LeafConfig.LOGGER.warn("[forceloadsv] A chunk failed to preload in '{}': {}",
                        world.getName(), t.toString());
                }
                // Pace between waves so chunk-system work interleaves with the
                // (empty) tick loop instead of spiking it.
                TimeUnit.MILLISECONDS.sleep(50);

                if (FirstJoinWarmup.logProgress && total >= 100
                    && (i / waveSize) % Math.max(1, (total / waveSize) / 5) == 0) {
                    LeafConfig.LOGGER.info("[forceloadsv] '{}': {}/{} chunks",
                        world.getName(), loadedForWorld, total);
                }
            }

            totalLoaded += loadedForWorld;
            if (FirstJoinWarmup.logProgress) {
                LeafConfig.LOGGER.info("[forceloadsv] '{}' warm: {}/{} chunks", world.getName(), loadedForWorld, total);
            }
        }
        return totalLoaded;
    }
}
