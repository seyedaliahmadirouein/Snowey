package org.dreeam.leaf.config.modules.opt;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;
import org.dreeam.leaf.util.FirstJoinWarmupRunner;

/**
 * First-join warmup ({@code /forceloadsv}).
 *
 * <h2>The problem</h2>
 * The very first player to join after a restart causes a large TPS dip (often
 * down to 6 TPS for tens of seconds) because everything the join path needs is
 * cold: ~40 join-path packet/codec classes must be loaded and JIT-compiled,
 * the recipe and tag synchronization snapshots are computed for the first
 * time, and a full view-distance ring of chunks around the player is read
 * from disk, decompressed and lit. Once warm, the same join costs a fraction
 * of that — hence "after a while it goes back to 20 TPS".
 *
 * <h2>The fix</h2>
 * {@code /forceloadsv} (console: {@code forceloadsv}) performs all of that
 * work <b>before</b> anyone joins: classloading + codec warmup, recipe/tag
 * snapshot precomputation, and a wave-batched async preload of spawn chunks
 * through the production chunk pipeline. The first real join then finds
 * everything warm.
 *
 * <p>With {@code auto-run-on-boot: true} (default), the same warmup runs
 * automatically a few seconds after the server finishes booting, so nobody
 * has to type the command after a restart.
 *
 * <p>This is a <b>warmup</b>, not a permanent forceload: preloaded chunks are
 * not ticketed and may unload again per {@code chunks.delay-chunk-unloads-by}.
 * The OS page cache, region-file cache, light engine data and JIT code stay
 * warm regardless, which is where the first-join spike actually comes from.
 */
public class FirstJoinWarmup extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.PERF.getBaseKeyName() + ".first-join-warmup";
    }

    /** Run the warmup automatically once the server has booted. */
    public static boolean autoRunOnBoot = true;

    /** How many ticks to wait after boot before the auto warmup starts. */
    public static int bootDelayTicks = 100;

    /**
     * Chunk radius preloaded around each world's spawn.
     * -1 = auto: min(view distance, 16), i.e. what a joining player would load.
     */
    public static int chunkRadius = -1;

    /** How many chunk loads are in flight per wave. Lower = gentler on MSPT. */
    public static int chunksPerWave = 8;

    /** Preload + initialize the join-path packet/codec classes. */
    public static boolean warmClassLoading = true;

    /** Precompute the recipe packet snapshots (a top first-join MSPT cost). */
    public static boolean warmRecipes = true;

    /** Precompute the tag network serialization for registries. */
    public static boolean warmTags = true;

    /** Construct the per-level join-state packets on the main thread. */
    public static boolean warmJoinPackets = true;

    /** Log progress (percent per world, final summary). */
    public static boolean logProgress = true;

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            First-join warmup (/forceloadsv).
            The first player to join after a restart tanks TPS because the join
            path is completely cold: ~40 packet/codec classes load and JIT-compile,
            recipe/tag snapshots compute for the first time, and a view-distance
            ring of chunks reads from disk. This warmup does all of that BEFORE
            anyone joins, so the first join is smooth. auto-run-on-boot runs it
            automatically shortly after boot (no command needed). This is a
            warmup, not a permanent forceload - chunks may still unload later,
            but page cache, region cache, light data and JIT code stay warm.""",
            """
            首次加入预热 (/forceloadsv)。
            重启后第一个玩家加入时 TPS 暴跌, 因为加入路径完全是冷的: 约 40 个
            数据包/编解码类需要加载并 JIT 编译, 配方/标签快照第一次计算,
            视距范围内一圈区块需要从磁盘读取。此预热在任何人加入之前完成
            上述全部工作, 使首次加入流畅。auto-run-on-boot 会在启动后自动
            执行 (无需手动输命令)。这是预热而非永久强制加载 - 区块之后仍可能
            卸载, 但页缓存、区域文件缓存、光照数据和 JIT 代码保持热态。""");

        autoRunOnBoot = config.getBoolean(getBasePath() + ".auto-run-on-boot", autoRunOnBoot,
            config.pickStringRegionBased(
                "Run the warmup automatically a few seconds after the server boots.",
                "服务器启动完成几秒后自动执行预热。"));

        bootDelayTicks = config.getInt(getBasePath() + ".boot-delay-ticks", bootDelayTicks,
            config.pickStringRegionBased(
                "Ticks to wait after boot before the automatic warmup starts (100 = 5s).",
                "自动预热启动前等待的 tick 数 (100 = 5 秒)。"));

        chunkRadius = config.getInt(getBasePath() + ".chunk-radius", chunkRadius,
            config.pickStringRegionBased(
                "Chunk radius preloaded around each world spawn. -1 = auto (view distance, capped at 16).",
                "在每个世界出生点周围预加载的区块半径。 -1 = 自动 (视距, 上限 16)。"));

        chunksPerWave = config.getInt(getBasePath() + ".chunks-per-wave", chunksPerWave,
            config.pickStringRegionBased(
                "Chunk loads in flight per wave. Lower = gentler on boot-time MSPT.",
                "每波并发加载的区块数。越低对 MSPT 越温和。"));

        warmClassLoading = config.getBoolean(getBasePath() + ".warm-classloading", warmClassLoading,
            config.pickStringRegionBased(
                "Preload and initialize the join-path packet/codec classes.",
                "预加载并初始化加入路径的数据包/编解码类。"));

        warmRecipes = config.getBoolean(getBasePath() + ".warm-recipes", warmRecipes,
            config.pickStringRegionBased(
                "Precompute the recipe packet snapshots (a top first-join MSPT cost).",
                "预计算配方数据包快照 (首次加入的主要 MSPT 开销之一)。"));

        warmTags = config.getBoolean(getBasePath() + ".warm-tags", warmTags,
            config.pickStringRegionBased(
                "Precompute the tag network serialization for registries.",
                "预计算注册表的标签网络序列化。"));

        warmJoinPackets = config.getBoolean(getBasePath() + ".warm-join-packets", warmJoinPackets,
            config.pickStringRegionBased(
                "Construct the per-level join-state packets on the main thread.",
                "在主线程构造各世界的加入状态数据包。"));

        logProgress = config.getBoolean(getBasePath() + ".log-progress", logProgress,
            config.pickStringRegionBased(
                "Log per-world progress percentages and the final summary.",
                "打印每个世界的进度百分比与最终汇总。"));
    }

    @Override
    public void onPostLoaded() {
        // Kick off the boot auto-warmup. The runner's daemon thread waits for
        // the dedicated server to finish booting, then waits boot-delay-ticks,
        // then runs the warmup (classes, recipes, tags, packets, spawn chunks).
        // Safe during config load: it only starts a daemon thread and returns.
        FirstJoinWarmupRunner.scheduleBootWarmup();
    }
}
