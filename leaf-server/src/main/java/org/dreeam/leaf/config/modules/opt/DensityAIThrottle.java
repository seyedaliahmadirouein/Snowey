package org.dreeam.leaf.config.modules.opt;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;

/**
 * Density-based AI throttle.
 *
 * <h2>What this does</h2>
 * DAB (Dynamic Activation of Brain) throttles entity AI based on <b>distance
 * from the player</b>. But when mobs are stacked <b>near</b> a player — an
 * AFK mob farm, a raid grinder, a spawner room — every entity is "close", so
 * DAB ticks them all at full rate. At 900+ stacked entities this collapses
 * MSPT to 100+ and TPS to 7, exactly the Earth SMP scenario this fork targets.
 *
 * <p>This module adds a <b>density</b> throttle on top of DAB. When the number
 * of entities in the entity's chunk exceeds {@link #entityThreshold}, the
 * entity's {@code activatedPriority} is bumped to {@link #throttleDivisor} —
 * so its brain ticks once every {@code throttleDivisor} ticks instead of
 * every tick. The closer a mob is to a player the more it should tick, but
 * once a chunk is saturated with stacked mobs, no individual mob's full-rate
 * AI matters; throttling the herd keeps the game playable.
 *
 * <h2>Why chunk-level, not region-level</h2>
 * Chunk-granularity is the cheapest signal we already compute (the EAR
 * activation loop visits entities grouped by chunk). Region scans would add
 * a per-tick cost that defeats the purpose. A 16×16×384 chunk holding 900
 * mobs is the farm case; a 3×3 region with 900 spread-out mobs is normal
 * gameplay and should NOT be throttled.
 *
 * <h2>Safety</h2>
 * - Off by default (experimental). Enable in {@code config/leaf-global.yml}.
 * - Only affects brain-tick frequency, never despawn/physics/persistence.
 * - Skips entities in the blacklist (named/key mobs) by type id.
 * - The throttle only ever <i>raises</i> {@code activatedPriority}; it never
 *   lowers it below what DAB or the default (1) set.
 */
public class DensityAIThrottle extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.PERF.getBaseKeyName() + ".density-ai-throttle";
    }

    /** Master switch. Off by default — this is an experimental optimization. */
    public static boolean enabled = false;

    /**
     * Per-chunk entity count above which the throttle kicks in. A typical
     * mob farm stacks 100-1000 mobs in one chunk; a normal busy chunk holds
     * 20-60. 80 is a conservative default that leaves farms alone until they
     * get heavy, then throttles hard.
     */
    public static int entityThreshold = 80;

    /**
     * When throttled, the entity's brain ticks once every N ticks.
     * 4 = quarter-rate (matches Paper's old inactive 1/4 behavior).
     * 8 = eighth-rate, aggressive but keeps villagers/animals minimally alive.
     */
    public static int throttleDivisor = 4;

    /**
     * Hard cap: if a chunk somehow holds more than this many entities, the
     * throttle divisor is scaled up linearly so a 900-mob chunk throttles
     * harder than a 100-mob chunk. Prevents pathological farms from still
     * running N/4 ticks. 0 = disabled (use flat throttleDivisor always).
     */
    public static int scalingCap = 200;

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            Density-based entity AI throttle.
            DAB throttles mob AI by distance from the player, but mobs stacked
            NEAR a player (AFK mob farms, spawner rooms, raid grinders) are all
            "close" so DAB ticks them at full rate. At 900+ stacked entities
            this collapses MSPT. This module bumps each entity's
            activatedPriority when its chunk holds more than entity-threshold
            entities, so the herd ticks at 1/N rate instead of full rate.
            Only affects brain-tick frequency, never despawn or physics.""",
            """
            基于密度的实体 AI 节流。
            DAB 按距离节流生物 AI, 但堆叠在玩家附近的生物 (AFK 刷怪塔、刷怪笼房间、
            袭击农场) 都 "很近", 所以 DAB 全速 tick 它们。900+ 实体堆叠时 MSPT 崩溃。
            本模块在实体所在区块实体数超过 entity-threshold 时, 提高其
            activatedPriority, 让整群以 1/N 速率 tick。
            只影响 AI 大脑 tick 频率, 不影响消失或物理。""");

        enabled = config.getBoolean(getBasePath() + ".enabled", enabled,
            config.pickStringRegionBased(
                "Enable density-based AI throttle for stacked entities.",
                "为堆叠实体启用基于密度的 AI 节流。"));

        entityThreshold = config.getInt(getBasePath() + ".entity-threshold", entityThreshold,
            config.pickStringRegionBased(
                "Per-chunk entity count above which the throttle activates. 80 = conservative.",
                "触发节流的每区块实体数阈值。80 = 保守。"));

        throttleDivisor = config.getInt(getBasePath() + ".throttle-divisor", throttleDivisor,
            config.pickStringRegionBased(
                "When throttled, brain ticks once every N ticks. 4 = quarter rate.",
                "节流时每 N tick 执行一次 AI。4 = 1/4 速率。"));

        scalingCap = config.getInt(getBasePath() + ".scaling-cap", scalingCap,
            config.pickStringRegionBased(
                "Above this chunk entity count, the divisor scales up linearly so very large farms throttle harder. 0 = off (flat divisor).",
                "超过此区块实体数时节流倍率线性增加, 让大型农场节流更狠。0 = 关闭 (固定倍率)。"));
    }
}
