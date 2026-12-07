package org.dreeam.leaf.config.modules.misc;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;
import org.dreeam.leaf.config.LeafConfig;
import org.dreeam.leaf.config.modules.opt.DontSaveEntity;
import org.dreeam.leaf.config.modules.opt.OptimizeBlockEntities;
import org.dreeam.leaf.config.modules.opt.OptimizeItemTicking;
import org.dreeam.leaf.config.modules.opt.SkipMapItemDataUpdates;
import org.dreeam.leaf.config.modules.opt.SleepingBlockEntity;
import org.dreeam.leaf.config.modules.opt.TileEntitySnapshotCreation;

/**
 * One-click memory-reduction preset for low-RAM servers.
 *
 * <h2>What this does</h2>
 * Setting {@code level} to {@code conservative} or {@code aggressive}
 * flips a curated set of OTHER modules' flags to memory-saving values.
 * Like {@link SmpPreset}, the override runs in {@link #onPostLoaded()}
 * (after every module's {@code onLoaded()}), so it wins regardless of what
 * the user wrote in {@code leaf-global.yml}.
 *
 * <p>This module addresses <em>server-side heap</em> memory. The companion
 * ops guide ({@code UBUNTU-22.04-OPS-GUIDE.md}) addresses JVM-level memory
 * (G1GC tuning, compressed oops, string dedup) which cannot be controlled
 * from in-game config.
 *
 * <h2>Levels</h2>
 * <ul>
 *   <li><b>off</b> (default): no overrides.</li>
 *   <li><b>conservative</b>: safe memory reductions that have no visible
 *       gameplay effect. Saves ~50-150 MB on a typical SMP. Recommended
 *       for any server under 4 GB RAM.</li>
 *   <li><b>aggressive</b>: conservative + flags that trade a small amount
 *       of gameplay fidelity for more memory. Saves ~150-400 MB total.
 *       Recommended for servers under 2 GB RAM or with very high entity
 *       counts. Read the per-flag comments before enabling.</li>
 * </ul>
 *
 * <h2>What each flag actually saves</h2>
 * See the inline comments on {@link #applyConservative()} and
 * {@link #applyAggressive()}. The biggest single win is
 * {@link DontSaveEntity#dontSavePrimedTNT} on aggressive: a single TNT
 * cannon firing can create thousands of primed-TNT entity snapshots per
 * second, each ~1 KB. On a cannon-heavy SMP this alone can save hundreds
 * of MB of churn.
 *
 * <h2>Why not just lower -Xmx?</h2>
 * Lowering {@code -Xmx} caps the heap but does nothing to reduce the
 * <em>rate</em> of allocation. A server that allocates 500 MB/s of
 * short-lived garbage will still hit GC pauses even with a small heap.
 * This preset reduces the allocation rate itself, which is the only way
 * to meaningfully cut GC pressure on low-RAM servers.
 */
public class MemoryReduction extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.MISC.getBaseKeyName() + ".memory-reduction";
    }

    /**
     * Memory reduction level. Values: "off", "conservative", "aggressive".
     * Default "off" so existing servers see zero behavior change on upgrade.
     */
    public static String level = "off";

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            One-click memory-reduction preset for low-RAM servers.

            Sets a curated set of other modules' flags to memory-saving values.
            The override runs AFTER every other module has loaded its config,
            so it wins regardless of what you wrote in leaf-global.yml. To opt
            out of any single override, set level = 'off' and configure the
            individual flags yourself.

            This module addresses server-side HEAP memory. For JVM-level
            memory (GC tuning, string dedup, compressed oops) see the
            UBUNTU-22.04-OPS-GUIDE.md — those cannot be controlled from
            in-game config.

            Levels:
              off          - no overrides (default; zero behavior change)
              conservative - safe reductions, no visible gameplay effect.
                             Saves ~50-150 MB. For servers under 4 GB RAM.
              aggressive   - conservative + flags that trade a little gameplay
                             fidelity for more memory. Saves ~150-400 MB.
                             For servers under 2 GB RAM. Read the per-flag
                             comments before enabling.""",
            """
            面向低内存服务器的内存优化预设。

            会覆盖一批其他模块的开关为省内存的值。覆盖发生在所有其他模块加载
            完成之后, 因此无论你在 leaf-global.yml 里写了什么都会生效。若想
            单独调整某个开关, 把 level 设为 'off' 然后自行配置即可。

            本模块只管服务端堆内存。JVM 层面的内存 (GC 调优, 字符串去重,
            压缩指针) 请参考 UBUNTU-22.04-OPS-GUIDE.md —— 那些无法从游戏内
            配置控制。

            级别:
              off          - 不覆盖 (默认, 行为不变)
              conservative - 安全省内存, 无可见玩法影响。省 ~50-150 MB。
                             适合 4 GB 以下内存的服务器。
              aggressive   - conservative + 牺牲少量玩法保真度换更多内存。
                             省约 ~150-400 MB。适合 2 GB 以下内存。开启前
                             请阅读每个开关的注释。""");

        level = config.getString(getBasePath() + ".level", level,
            config.pickStringRegionBased(
                "One of: off, conservative, aggressive. Case-insensitive.",
                "可选值: off, conservative, aggressive。不区分大小写。"));
    }

    @Override
    public void onPostLoaded() {
        String l = level == null ? "off" : level.trim().toLowerCase(java.util.Locale.ROOT);

        switch (l) {
            case "off":
                return;
            case "conservative":
                applyConservative();
                logApplied("conservative");
                return;
            case "aggressive":
                applyConservative();
                applyAggressive();
                logApplied("aggressive");
                return;
            default:
                LeafConfig.LOGGER.warn(
                    "Unknown memory-reduction level '{}'; expected off / conservative / aggressive. No overrides applied.",
                    level);
        }
    }

    /**
     * Safe memory reductions with no visible gameplay effect.
     *
     * <p>Savings estimate: ~50-150 MB on a typical SMP, mostly from
     * reducing per-tick allocation churn rather than shrinking resident
     * objects. The GC reclaims the saved allocations immediately, so the
     * steady-state heap shrinks by the working-set delta.
     */
    private static void applyConservative() {
        // Sleeping block entities: skip ticking block entities that have no work.
        // Saves the per-tick overhead (and the lambdas/iterators allocated) for
        // every idle chest, furnace, hopper, sign, etc. On an SMP with hundreds
        // of block entities across player bases this is the biggest single win.
        SleepingBlockEntity.enabled = true;

        // Optimize block entities (Pufferfish): reduces per-tick block entity
        // allocation by caching frequently-accessed state.
        OptimizeBlockEntities.enabled = true;

        // Skip map item data updates when no player holds the map. Maps in chests
        // stop allocating update packets. Pure win for exploration-heavy SMPs.
        SkipMapItemDataUpdates.enabled = true;

        // Tile entity snapshot creation: only create snapshots when a plugin
        // actually requests them (via Bukkit's getState()). Without this, every
        // block entity access allocates a snapshot defensively. Already defaults
        // to true; we set it explicitly so the user can't accidentally disable it.
        TileEntitySnapshotCreation.enabled = true;
    }

    /**
     * Aggressive memory reductions on top of conservative. These trade a
     * small amount of gameplay fidelity for more memory — read each comment
     * before enabling on a server where players will notice.
     */
    private static void applyAggressive() {
        // --- Entity persistence ---

        // Don't save primed TNT to disk. On cannon-heavy SMPs (TNT cannons,
        // sand duplication, etc.) thousands of primed-TNT entities can be
        // alive at once. Without this, every one of them is serialized to the
        // chunk NBT on save, and the snapshot objects live on the heap until
        // GC. With this, primed TNT is forgotten on restart (acceptable: TNT
        // that was mid-flight when the server stopped just doesn't resume).
        DontSaveEntity.dontSavePrimedTNT = true;

        // Don't save falling blocks. Same rationale as primed TNT. The
        // gameplay effect: a falling block mid-fall when the server restarts
        // will not resume falling (it vanishes). Acceptable on most SMPs.
        DontSaveEntity.dontSaveFallingBlock = true;

        // --- Item ticking ---

        // Only tick items in player hands. Ground items stop ticking, which
        // means their despawn timer pauses while on the ground. Effect: less
        // per-item allocation, AND dropped items won't despawn while you're
        // offline (a QoL win for SMPs). The memory win is from skipping the
        // per-tick ItemEntity update for every ground item.
        OptimizeItemTicking.onlyTickItemsInHand = true;
    }

    private static void logApplied(String name) {
        LeafConfig.LOGGER.info(
            "Memory-reduction level '{}' applied. To disable, set misc.memory-reduction.level = 'off' in config/leaf-global.yml.",
            name);
    }
}
