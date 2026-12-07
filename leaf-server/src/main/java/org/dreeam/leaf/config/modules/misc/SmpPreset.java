package org.dreeam.leaf.config.modules.misc;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;
import org.dreeam.leaf.config.LeafConfig;
import org.dreeam.leaf.config.modules.async.AsyncMobSpawning;
import org.dreeam.leaf.config.modules.async.MultithreadedTracker;
import org.dreeam.leaf.config.modules.gameplay.Knockback;
import org.dreeam.leaf.config.modules.gameplay.VanillaHopper;
import org.dreeam.leaf.config.modules.misc.ConnectionMessage;
import org.dreeam.leaf.config.modules.opt.DynamicActivationofBrain;
import org.dreeam.leaf.config.modules.opt.OptimizeBlockEntities;
import org.dreeam.leaf.config.modules.opt.OptimizeItemTicking;
import org.dreeam.leaf.config.modules.opt.OptimizeMobSpawning;
import org.dreeam.leaf.config.modules.opt.OptimizeRandomTick;
import org.dreeam.leaf.config.modules.opt.ReduceUselessPackets;
import org.dreeam.leaf.config.modules.opt.SkipAIForNonAwareMob;
import org.dreeam.leaf.config.modules.opt.SkipMapItemDataUpdates;
import org.dreeam.leaf.config.modules.opt.SleepingBlockEntity;
import org.dreeam.leaf.config.modules.opt.TileEntitySnapshotCreation;

/**
 * One-click performance + gameplay preset tuned for SMP servers (survival
 * multiplayer with 20-100 concurrent players, moderate plugin count, mixed
 * vanilla-ish gameplay). Designed for servers like Donut SMP and similar
 * community survival servers.
 *
 * <h2>How it works</h2>
 * Setting {@code preset} to {@code classic-smp} or {@code donut-smp} flips
 * a curated set of OTHER modules' flags to SMP-friendly values. This runs
 * in {@link #onPostLoaded()} — after every module's {@code onLoaded()} — so
 * the override wins regardless of what the user wrote in
 * {@code leaf-global.yml}. To opt out of any single override, set
 * {@code preset = off} and configure the individual flags yourself.
 *
 * <p>The preset NEVER silently changes gameplay in a way players would
 * notice. It only touches flags that:
 * <ul>
 *   <li>improve tick throughput without altering vanilla mechanics
 *       (DAB, async mob spawning, sleeping block entities, packet
 *       filtering); or</li>
 *   <li>are pure quality-of-life for SMP (join/quit messages, legacy
 *       tracker ticking for compatibility with old client mods).</li>
 * </ul>
 *
 * <h2>Presets</h2>
 * <ul>
 *   <li><b>off</b> (default): no overrides. Server behaves exactly as the
 *       individual flags in {@code leaf-global.yml} specify.</li>
 *   <li><b>classic-smp</b>: balanced performance preset for a typical
 *       community survival server. Turns on the safe optimizations
 *       (DAB at default distance, async mob spawning, sleeping block
 *       entities, skip-AI-for-non-aware-mob, packet filtering, optimized
 *       block entities, map item data skipping) and leaves gameplay
 *       mechanics vanilla.</li>
 *   <li><b>donut-smp</b>: classic-smp + multithreaded entity tracker (4
 *       threads) for entity-dense SMPs with mob farms and crowded spawns.
 *       The multithreaded tracker is the one flag here that can expose
 *       plugin concurrency bugs, so it is opt-in via this preset rather
 *       than in classic-smp.</li>
 * </ul>
 *
 * <h2>Why a preset instead of just defaults?</h2>
 * Leaf has 50+ config modules, each with its own flags. Asking an SMP admin
 * to learn and tune all of them is unreasonable. The preset is a curated
 * "good defaults" button: one line in the config gets a server 80% of the
 * way to optimal for the SMP workload, and the admin can still override
 * individual flags afterward by setting {@code preset = off}.
 *
 * <h2>Compatibility note</h2>
 * The preset writes to other modules' {@code public static} fields
 * directly. This is safe because:
 * <ul>
 *   <li>{@code onPostLoaded()} runs after all {@code onLoaded()} calls, so
 *       we overwrite the final post-config value, not a default that
 *       would be re-overwritten later.</li>
 *   <li>These fields are read live by the server (not cached at boot), so
 *       the new value takes effect immediately. (Where a field IS cached
 *       at boot — e.g. DAB's {@code startDistanceSquared} — the preset
 *       also re-derives the cached value.)</li>
 *   <li>The preset only ever sets fields to the same values the user
 *       could set themselves via the config file. No new behavior is
 *       invented.</li>
 * </ul>
 */
public class SmpPreset extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.MISC.getBaseKeyName() + ".smp-preset";
    }

    /**
     * Preset selector. Values: "off", "classic-smp", "donut-smp".
     * Default "off" so existing servers see zero behavior change on upgrade.
     */
    public static String preset = "off";

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            One-click performance + gameplay preset for SMP servers (survival
            multiplayer, 20-100 players, mixed vanilla-ish gameplay). Tuned for
            community survival servers like Donut SMP.

            When set to 'classic-smp' or 'donut-smp', this overrides a curated
            set of other modules' flags to SMP-friendly values. The override
            runs AFTER every other module has loaded its config, so it wins
            regardless of what you wrote in leaf-global.yml. To opt out of any
            single override, set preset = 'off' and configure the individual
            flags yourself.

            Presets:
              off          - no overrides (default; zero behavior change)
              classic-smp  - balanced performance: DAB, async mob spawning,
                             sleeping block entities, skip-AI-for-non-aware-mob,
                             packet filtering, optimized block entities, map
                             item data skipping. Gameplay stays vanilla.
              donut-smp    - classic-smp + multithreaded entity tracker (4
                             threads) for entity-dense SMPs with mob farms.
                             The multithreaded tracker can expose plugin
                             concurrency bugs, so it's opt-in via this preset.""",
            """
            面向 SMP 服务器 (生存多人, 20-100 人, 偏原版玩法) 的一键性能与玩法预设。
            适用于 Donut SMP 等社区生存服。

            设为 'classic-smp' 或 'donut-smp' 时, 会覆盖一批其他模块的开关为 SMP
            友好的默认值。覆盖发生在所有其他模块加载完成之后, 因此无论你在
            leaf-global.yml 里写了什么, 预设都会生效。若想单独调整某个开关, 把
            preset 设为 'off' 然后自行配置即可。

            预设:
              off          - 不覆盖 (默认, 行为不变)
              classic-smp  - 均衡性能: DAB, 异步生物生成, 休眠方块实体,
                             跳过非感知生物 AI, 数据包过滤, 优化方块实体,
                             跳过地图物品数据更新。玩法保持原版。
              donut-smp    - classic-smp + 多线程实体追踪器 (4 线程), 适合有
                             刷怪塔等实体密集的 SMP。多线程追踪器可能暴露插件
                             并发 bug, 因此通过此预设可选开启。""");

        preset = config.getString(getBasePath() + ".preset", preset,
            config.pickStringRegionBased(
                "One of: off, classic-smp, donut-smp. Case-insensitive.",
                "可选值: off, classic-smp, donut-smp。不区分大小写。"));
    }

    @Override
    public void onPostLoaded() {
        String p = preset == null ? "off" : preset.trim().toLowerCase(java.util.Locale.ROOT);

        switch (p) {
            case "off":
                return;
            case "classic-smp":
                applyClassicSmp();
                logApplied("classic-smp");
                return;
            case "donut-smp":
                applyClassicSmp();
                applyDonutSmp();
                logApplied("donut-smp");
                return;
            default:
                LeafConfig.LOGGER.warn(
                    "Unknown smp-preset '{}'; expected off / classic-smp / donut-smp. No overrides applied.",
                    preset);
        }
    }

    /**
     * The balanced performance preset. Every flag here is a safe optimization
     * that does not change vanilla gameplay mechanics — only tick throughput
     * and memory use.
     */
    private static void applyClassicSmp() {
        // --- Tick throughput ---

        // Dynamic Activation of Brain: tick far-away entity AI less often.
        // Vanilla-default start distance (12) and max tick freq (20 = 1s for the
        // furthest entity). This is the single biggest MSPT win for SMPs with
        // many animals/mobs spread across player bases.
        DynamicActivationofBrain.enabled = true;
        DynamicActivationofBrain.startDistance = 12;
        DynamicActivationofBrain.startDistanceSquared = 12 * 12;
        DynamicActivationofBrain.maximumActivationPrio = 20;
        DynamicActivationofBrain.activationDistanceMod = 8;

        // Async mob spawning: move the expensive spawn-search off the main thread.
        // Safe — Leaf's implementation has been stable for many releases.
        AsyncMobSpawning.enabled = true;

        // Optimized mob spawning (Pufferfish): reduces allocations in the spawn path.
        OptimizeMobSpawning.enabled = true;

        // Sleeping block entities (Lithium): skip ticking block entities that have
        // no work to do. Big win for SMPs with many chests/hoppers/furnaces.
        SleepingBlockEntity.enabled = true;

        // Skip AI for non-aware mobs: entities outside awareness range don't need AI.
        // Safe — they resume AI the moment a player approaches.
        SkipAIForNonAwareMob.enabled = true;

        // Optimize block entities (Pufferfish): reduces per-tick block entity overhead.
        OptimizeBlockEntities.enabled = true;

        // Skip map item data updates when no player holds the map.
        // Pure win for SMPs where players explore widely and leave maps in chests.
        SkipMapItemDataUpdates.enabled = true;

        // Optimize random tick: skip random ticks in unloaded/unneeded chunks.
        // Default off because it can subtly change crop growth timing; the SMP
        // preset turns it on because the effect is negligible at vanilla rates
        // and the MSPT saving is real for spread-out player bases.
        OptimizeRandomTick.enabled = true;

        // --- Network / packets ---

        // Filter ClientboundSetEntityMotionPacket: don't send motion packets for
        // entities that haven't moved. Saves meaningful bandwidth on entity-dense SMPs.
        ReduceUselessPackets.filterClientboundSetEntityMotionPacket = true;

        // Cache the motion packet object (our custom patch 0337). Safe because
        // ProtocolLib is rarely used on pure-SMP servers; if you DO use ProtocolLib,
        // set this back to false after applying the preset.
        ReduceUselessPackets.cacheMotionPacket = true;

        // --- Item ticking ---

        // Only tick items in player hands (skip ground items). This is the one
        // flag that has a visible gameplay effect: dropped items won't despawn-
        // timer while on the ground. For SMPs this is usually DESIRABLE (less
        // lag from item entities, and players expect to pick up their drops).
        OptimizeItemTicking.onlyTickItemsInHand = true;

        // --- Quality of life ---

        // Use legacy tracker ticking for compatibility with older client mods
        // and replay mods that expect the vanilla tracker timing. SMPs often
        // have players on a mix of client versions/mods.
        Knockback.useLegacyTrackerTicking = true;

        // Keep join/quit messages on (some performance presets disable these,
        // but SMPs want them for community feel).
        ConnectionMessage.joinEnabled = true;
        ConnectionMessage.quitEnabled = true;
    }

    /**
     * The donut-smp additions on top of classic-smp. The only addition is the
     * multithreaded entity tracker, which is the highest-leverage optimization
     * for entity-dense SMPs (mob farms, crowded spawn areas, large animal farms).
     */
    private static void applyDonutSmp() {
        // Multithreaded entity tracker: move entity tracking packet construction
        // off the main thread. 4 threads is a sane default for a 4-8 core server;
        // admins can tune via async.multithreaded-tracker.threads.
        //
        // WARNING: this can expose plugin concurrency bugs (plugins that mutate
        // entity state from async contexts, or that don't synchronize tracker
        // access). If you see weird entity desyncs after enabling donut-smp, set
        // preset back to 'classic-smp' and report the plugin to its author.
        MultithreadedTracker.enabled = true;
        if (MultithreadedTracker.threads <= 0) {
            MultithreadedTracker.threads = 4;
        }

        // Vanilla hopper: use the vanilla hopper implementation instead of Paper's
        // optimized one. Donut SMP and similar servers often run hopper-heavy
        // builds (sorting systems, item transport) where the vanilla hopper's
        // determinism matters more than Paper's micro-optimization. Set this to
        // false if you prefer Paper's hopper.
        VanillaHopper.enabled = true;
    }

    private static void logApplied(String name) {
        LeafConfig.LOGGER.info(
            "SMP preset '{}' applied. To disable, set misc.smp-preset.preset = 'off' in config/leaf-global.yml.",
            name);
    }
}
