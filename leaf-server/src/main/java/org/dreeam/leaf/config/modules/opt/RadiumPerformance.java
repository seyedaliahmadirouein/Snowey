package org.dreeam.leaf.config.modules.opt;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;

/**
 * Radium-style performance optimizations ported to Leaf.
 *
 * <p>Each flag below mirrors a specific optimization from Radium Spigot
 * (a Purpur fork). They are grouped here because they share the same
 * "safe, targeted, no-behavior-change" philosophy: each one removes wasted
 * work without altering vanilla mechanics. Every flag defaults to ON
 * because the patches are designed to be invisible when the workload
 * doesn't trigger them (empty columns aren't ticked for precipitation
 * whether or not this is on; the cost is the check itself).
 *
 * <h2>Features</h2>
 * <ul>
 *   <li><b>skip-precipitation-on-empty-columns</b> — On void/skyblock worlds,
 *       most chunk columns contain only air. Skip the precipitation tick
 *       (ice/snow) for chunks whose sections are all air. No-op on normal
 *       worlds where chunks have content.</li>
 *   <li><b>inactive-unreachable-experience-orbs</b> — Experience orbs that no
 *       player can possibly reach (no player within pickup range + orb not
 *       moving toward a player) go inactive, as EAR intended. Radium
 *       benchmark: 2000 orbs, MSPT 3.8 → 1.7 ms.</li>
 *   <li><b>batch-join-player-list-packet</b> — The player-list packet sent on
 *       join is split into batches of 256 entries. Reduces per-packet
 *       allocation and lets the client process incrementally.</li>
 *   <li><b>join-chunk-send-ramp</b> — Slow chunk sending for a short window
 *       after a player joins, protecting MSPT during the join burst.
 *       Slows sending only, never loading or generation. Default off.
 *       Note: ticket updates are NOT coalesced on move — Moonrise's
 *       PlayerChunkLoaderData#update already re-evaluates only on chunk/
 *       view-distance changes, so a coalescing patch would be redundant.</li>
 * </ul>
 */
public class RadiumPerformance extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.PERF.getBaseKeyName() + ".radium-performance";
    }

    /** Skip precipitation (ice/snow) ticking for chunk columns that are entirely air. */
    public static boolean skipPrecipitationOnEmptyColumns = true;

    /** Mark experience orbs inactive when no player can reach them. */
    public static boolean inactiveUnreachableExperienceOrbs = true;

    /** Batch the join player-list packet into chunks of 256 entries. */
    public static boolean batchJoinPlayerListPacket = true;
    /** Number of entries per player-list batch packet. */
    public static int joinPlayerListBatchSize = 256;

    /** Slow chunk sending for a short time after join. */
    public static boolean joinChunkSendRampEnabled = false;
    /** Chunks per second during the ramp. */
    public static double joinChunkSendRate = 20.0;
    /** Length of the ramp in ticks. */
    public static int joinChunkSendRampTicks = 200;

    /** Test broadcast range before the costlier visibility check. */
    public static boolean positionalBroadcastRangeTestFirst = true;

    /** Size the nearby-player index radius from simulation distance (-1 = auto). */
    public static int entityActivationPlayerIndexRadius = -1;

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            Radium-style performance optimizations.
            Each flag is a targeted, behavior-preserving optimization ported
            from Radium Spigot. All default to ON because they are no-ops
            when the workload doesn't trigger them.""",
            """
            Radium 风格性能优化.
            每个开关都是从 Radium Spigot 移植的针对性优化, 不改变原版行为.
            默认全部开启, 因为在工作负载未触发时它们是空操作.""");
        skipPrecipitationOnEmptyColumns = config.getBoolean(getBasePath() + ".skip-precipitation-on-empty-columns", skipPrecipitationOnEmptyColumns);
        inactiveUnreachableExperienceOrbs = config.getBoolean(getBasePath() + ".inactive-unreachable-experience-orbs", inactiveUnreachableExperienceOrbs);
        batchJoinPlayerListPacket = config.getBoolean(getBasePath() + ".batch-join-player-list-packet", batchJoinPlayerListPacket);
        joinPlayerListBatchSize = Math.max(16, config.getInt(getBasePath() + ".join-player-list-batch-size", joinPlayerListBatchSize));
        joinChunkSendRampEnabled = config.getBoolean(getBasePath() + ".join-chunk-send-ramp.enabled", joinChunkSendRampEnabled);
        joinChunkSendRate = Math.max(1.0, config.getDouble(getBasePath() + ".join-chunk-send-ramp.chunks-per-second", joinChunkSendRate));
        joinChunkSendRampTicks = Math.max(0, config.getInt(getBasePath() + ".join-chunk-send-ramp.ticks", joinChunkSendRampTicks));
        positionalBroadcastRangeTestFirst = config.getBoolean(getBasePath() + ".positional-broadcast-range-test-first", positionalBroadcastRangeTestFirst);
        entityActivationPlayerIndexRadius = config.getInt(getBasePath() + ".entity-activation-player-index-radius", entityActivationPlayerIndexRadius);
    }
}
