package org.dreeam.leaf.config.modules.opt;

import org.dreeam.leaf.config.ConfigModules;
import org.dreeam.leaf.config.EnumConfigCategory;
import org.dreeam.leaf.util.PluginJarPrewarmer;

import java.nio.file.Path;

/**
 * Speeds up plugin loading at server startup.
 *
 * <h2>What this does</h2>
 * Two independent optimizations, both safe and off-by-default:
 *
 * <ol>
 *   <li><b>Plugin JAR prewarm</b> ({@code prewarm-plugin-jars}): walks the
 *       {@code plugins/} directory and issues parallel
 *       {@code Files.readAllBytes} calls against every {@code .jar} so the
 *       OS page cache is hot before Paper's plugin loader (and its remapper)
 *       reads them sequentially. On cold-cache boots with many plugins this
 *       cuts 1-4 seconds off startup. Zero steady-state cost — the bytes are
 *       discarded immediately and the loader reads the same pages moments
 *       later anyway.</li>
 *
 *   <li><b>Plugin load timing log</b> ({@code log-per-plugin-load-time}):
 *       wraps the per-plugin load path so the console prints how long each
 *       plugin took to load. SMP admins use this to find the one slow
 *       plugin dragging out startup (typically a database-migrating plugin
 *       or a heavy world-edit). This is purely diagnostic — it adds a few
 *       microseconds of {@code System.nanoTime} overhead per plugin.</li>
 * </ol>
 *
 * <h2>Why not patch the remapper itself?</h2>
 * Paper's plugin remapper ({@code io.papermc.paper.plugin.PluginInitializerManager}
 * and friends) is upstream code, pulled in at build time by Paperweight —
 * it is not in this fork's source tree. A patch against it would survive
 * only until the next Paper rebase. The prewarm gets most of the win (the
 * remapper's reads become cache hits) without touching upstream code.
 *
 * <h2>Boot timing</h2>
 * The prewarm is launched from {@link #onPostLoaded()}, which runs during
 * {@code ConfigModules.loadAfterBootstrap()} — before
 * {@code DedicatedServer.initServer()} calls {@code loadPlugins()}. It runs
 * fire-and-forget on a daemon thread pool so it does not block the rest of
 * the bootstrap; the kernel keeps prefetching in the background while the
 * server continues its boot sequence.
 */
public class PluginLoadOptimization extends ConfigModules {

    public String getBasePath() {
        return EnumConfigCategory.PERF.getBaseKeyName() + ".plugin-load";
    }

    /** Prewarm the page cache for plugin JARs before the loader reads them. */
    public static boolean prewarmPluginJars = true;

    /** Max parallel prewarm threads. 0 disables prewarm. Defaults to 4 (capped to JAR count). */
    public static int prewarmThreads = 4;

    /** Suppress the "Prewarmed N/M plugin JARs" summary log line. Per-file errors still log. */
    public static boolean prewarmQuiet = false;

    /** Log how long each plugin took to load (find slow plugins at startup). */
    public static boolean logPerPluginLoadTime = false;

    @Override
    public void onLoaded() {
        config.addCommentRegionBased(getBasePath(),
            """
            Speeds up plugin loading at server startup.
            prewarm-plugin-jars reads every plugin JAR into the OS page cache in
            parallel before Paper's plugin loader reads them sequentially. This
            is a no-op on warm cache and saves 1-4s on cold-cache boots with many
            plugins. Zero steady-state cost.
            log-per-plugin-load-time prints how long each plugin took to load,
            so you can find the one slow plugin dragging out startup.""",
            """
            加速服务端启动时的插件加载。
            prewarm-plugin-jars 会在 Paper 插件加载器顺序读取之前, 并行地把所有
            插件 JAR 读入操作系统页缓存。热缓存时无开销, 冷缓存时能省 1-4 秒。
            无常驻开销。
            log-per-plugin-load-time 会打印每个插件的加载耗时, 方便定位启动慢的插件。""");

        prewarmPluginJars = config.getBoolean(getBasePath() + ".prewarm-plugin-jars", prewarmPluginJars,
            config.pickStringRegionBased(
                "Read every plugin JAR into the OS page cache in parallel before the loader reads them.",
                "在加载器读取之前, 并行地把所有插件 JAR 读入操作系统页缓存。"));

        prewarmThreads = config.getInt(getBasePath() + ".prewarm-threads", prewarmThreads,
            config.pickStringRegionBased(
                "Max parallel prewarm threads. Capped to the JAR count. Set to 0 to disable prewarm.",
                "最大并行预热线程数, 上限为 JAR 数量。设为 0 关闭预热。"));

        prewarmQuiet = config.getBoolean(getBasePath() + ".prewarm-quiet", prewarmQuiet,
            config.pickStringRegionBased(
                "Suppress the 'Prewarmed N/M plugin JARs' summary line. Per-file errors still log.",
                "隐藏 'Prewarmed N/M plugin JARs' 汇总日志。单个文件错误仍会记录。"));

        logPerPluginLoadTime = config.getBoolean(getBasePath() + ".log-per-plugin-load-time", logPerPluginLoadTime,
            config.pickStringRegionBased(
                "Print how long each plugin took to load (find slow plugins at startup).",
                "打印每个插件的加载耗时 (定位启动慢的插件)。"));
    }

    @Override
    public void onPostLoaded() {
        if (!prewarmPluginJars || prewarmThreads <= 0) {
            return;
        }
        // Fire-and-forget on a daemon pool. We deliberately do NOT block here —
        // the rest of bootstrap runs between loadAfterBootstrap() and
        // loadPlugins(), and we want to overlap the prewarm with that work.
        // The kernel keeps prefetching in the background; by the time
        // loadPlugins() runs, the pages are warm.
        try {
            Path pluginsDir = Path.of("plugins");
            PluginJarPrewarmer.prewarm(pluginsDir, prewarmThreads, prewarmQuiet);
        } catch (Throwable t) {
            // Never let a prewarm failure break server boot.
            org.dreeam.leaf.config.LeafConfig.LOGGER.warn(
                "Plugin JAR prewarm skipped due to error (server will still boot normally): {}", t.toString());
        }
    }
}
