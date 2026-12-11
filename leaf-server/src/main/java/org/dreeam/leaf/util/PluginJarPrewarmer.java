package org.dreeam.leaf.util;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Warms the OS page cache for plugin JARs in parallel before the Paper plugin
 * loader (and its remapper) reads them.
 *
 * <h2>Why this exists</h2>
 * The Paper plugin loader ({@code io.papermc.paper.plugin.PluginInitializerManager})
 * reads every plugin JAR sequentially at server startup. On cold cache each
 * read blocks on disk I/O, and the remapper (which rewrites plugin bytecode
 * for reflection access to NMS) then re-reads the same JAR. On servers with
 * 30-80 plugins (typical for SMPs running essentials, world-edit, economy,
 * protection, etc.) this sequential cold-cache read dominates startup time.
 *
 * <p>By issuing parallel {@link Files#readAllBytes} calls against all plugin
 * JARs in the {@code plugins/} directory before {@code loadPlugins()} runs,
 * we hand the OS kernel the full list of files to prefetch at once. The
 * kernel's readahead can then stream them into the page cache in parallel
 * across the disk's queue depth, and by the time the loader reads them
 * sequentially they are already in RAM. The bytes are immediately discarded
 * (we never keep them), so the steady-state memory cost is zero — the pages
 * remain in cache only because the loader itself will read them moments
 * later.
 *
 * <h2>Boot timing</h2>
 * This class is invoked from {@code PluginLoadOptimization.onPostLoaded()},
 * which runs during {@code ConfigModules.loadAfterBootstrap()} — this is
 * guaranteed to run <em>before</em> {@code DedicatedServer.initServer()}
 * calls {@code this.server.loadPlugins()}, because the load order in
 * {@code net.minecraft.server.Main} is:
 * <ol>
 *   <li>{@code LeafConfig.loadConfig()} → all modules' {@code onLoaded()}</li>
 *   <li>{@code ConfigModules.loadAfterBootstrap()} → all modules' {@code onPostLoaded()} ← prewarm starts here</li>
 *   <li>{@code new DedicatedServer(...).initServer()} → {@code loadPlugins()}</li>
 * </ol>
 *
 * <p>The prewarm is fire-and-forget on a bounded thread pool. We do NOT
 * block {@code loadAfterBootstrap()} — doing so would just move the I/O
 * cost earlier without overlapping it with the rest of the bootstrap work
 * that runs between {@code loadAfterBootstrap()} and {@code loadPlugins()}.
 * Instead we let the kernel keep prefetching in the background while the
 * server continues booting, and the loader naturally picks up cached pages.
 *
 * <h2>Cost and safety</h2>
 * <ul>
 *   <li><b>Disk I/O:</b> one extra sequential read of each plugin JAR. On a
 *       warm cache this is a no-op (the kernel reports the pages as already
 *       present). On a cold cache it is the same bytes the loader would read
 *       moments later — total disk bytes read does not increase, only the
 *       timing changes (parallel-then-sequential vs sequential-on-demand).</li>
 *   <li><b>CPU:</b> negligible — {@code readAllBytes} is I/O-bound.</li>
 *   <li><b>Memory:</b> transient. Each worker allocates a byte[] sized to its
 *       JAR (typically 0.5–10 MB), discards it immediately, and the GC
 *       reclaims it. With the default pool size of {@code min(4, cores)} at
 *       most that many buffers exist at once.</li>
 *   <li><b>Failure isolation:</b> any {@link IOException} from a single JAR
 *       is logged and swallowed — it cannot break server startup, and the
 *       plugin loader will report the same I/O error with better context
 *       moments later.</li>
 *   <li><b>Thread safety:</b> the worker pool is shut down after all futures
 *       complete (or the timeout elapses). No state is shared between
 *       workers except the atomic counters.</li>
 * </ul>
 *
 * <h2>What this does NOT do</h2>
 * This class does not modify the Paper remapper, does not cache remapped
 * output, and does not skip the remap step. The remapper is upstream Paper
 * code (not in this fork's source tree); modifying it would require an
 * upstream patch that survives Paper rebases. The prewarm is the
 * highest-leverage in-fork optimization available: it removes the cold-cache
 * penalty from the remapper's reads without touching upstream code.
 */
public final class PluginJarPrewarmer {

    private static final Logger LOGGER = LogManager.getLogger("Snowey-PluginPrewarm"); // Snowey - display rename

    private PluginJarPrewarmer() {
    }

    /**
     * Warm the page cache for every {@code .jar} file under {@code plugins/}
     * (recursively, so nested {@code plugins/update/} JARs are covered too).
     *
     * @param pluginsDir       the server's {@code plugins/} directory
     * @param maxThreads       max parallelism (capped to JAR count); 0 or negative disables
     * @param quiet            if true, suppress the summary log line (per-file errors still log)
     * @return a future that completes when all prewarm reads finish (or the pool shuts down).
     *         Never completes exceptionally — failures are logged and swallowed.
     */
    public static CompletableFuture<Void> prewarm(Path pluginsDir, int maxThreads, boolean quiet) {
        if (maxThreads <= 0) {
            return CompletableFuture.completedFuture(null);
        }
        if (pluginsDir == null || !Files.isDirectory(pluginsDir)) {
            // No plugins dir yet (fresh install) — nothing to warm. This is not an error.
            return CompletableFuture.completedFuture(null);
        }

        final List<Path> jars = collectPluginJars(pluginsDir);
        if (jars.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }

        // Cap parallelism to the JAR count — no point having 8 threads for 2 JARs.
        final int poolSize = Math.min(maxThreads, jars.size());

        // Named daemon threads so they don't keep the JVM alive after shutdown.
        final ThreadFactory factory = r -> {
            Thread t = new Thread(r, "Leaf-PluginPrewarm-" + PREWARM_THREAD_ID.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);  // yield to bootstrap threads
            return t;
        };
        final Executor pool = Executors.newFixedThreadPool(poolSize, factory);

        final long startNanos = System.nanoTime();
        final AtomicLong bytesRead = new AtomicLong(0);
        final AtomicInteger succeeded = new AtomicInteger(0);
        final AtomicInteger failed = new AtomicInteger(0);

        // Submit one future per JAR, all sharing the pool.
        CompletableFuture<?>[] futures = jars.stream()
            .map(jar -> CompletableFuture.runAsync(() -> {
                try {
                    byte[] bytes = Files.readAllBytes(jar);
                    bytesRead.addAndGet(bytes.length);
                    succeeded.incrementAndGet();
                } catch (IOException e) {
                    failed.incrementAndGet();
                    LOGGER.warn("Prewarm failed for {}: {}", jar, e.toString());
                } catch (Throwable t) {
                    // Defensive: never let an unexpected exception escape the pool.
                    failed.incrementAndGet();
                    LOGGER.warn("Prewarm threw for {}", jar, t);
                }
                // The byte[] goes out of scope here and is eligible for GC immediately.
                // The OS keeps the pages in cache because we just read them.
            }, pool))
            .toArray(CompletableFuture[]::new);

        // When all prewarm reads finish, shut down the pool and log a summary.
        CompletableFuture<Void> allDone = CompletableFuture.allOf(futures);
        allDone.whenComplete((v, ex) -> {
            ((java.util.concurrent.ExecutorService) pool).shutdown();
            try {
                // Don't block bootstrap indefinitely — give workers a moment to drain.
                if (!((java.util.concurrent.ExecutorService) pool).awaitTermination(2, TimeUnit.SECONDS)) {
                    ((java.util.concurrent.ExecutorService) pool).shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                ((java.util.concurrent.ExecutorService) pool).shutdownNow();
            }

            if (!quiet) {
                long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
                long kb = bytesRead.get() / 1024;
                LOGGER.info("Prewarmed {}/{} plugin JARs ({} KB) in {}ms using {} thread(s){}",
                    succeeded.get(), jars.size(), kb, elapsedMs, poolSize,
                    failed.get() > 0 ? "; " + failed.get() + " failed" : "");
            }
        });

        return allDone;
    }

    /**
     * Recursively collect every {@code .jar} file under {@code dir}.
     * {@code .jar} only — we skip {@code .jar.disabled} and other suffixes
     * because Paper's loader ignores them too.
     */
    private static List<Path> collectPluginJars(Path dir) {
        List<Path> jars = new ArrayList<>();
        try (var stream = Files.walk(dir)) {
            stream.filter(Files::isRegularFile)
                  .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                  .forEach(jars::add);
        } catch (IOException e) {
            LOGGER.warn("Failed to walk plugin directory {}: {}", dir, e.toString());
        }
        return jars;
    }

    private static final AtomicInteger PREWARM_THREAD_ID = new AtomicInteger(0);
}
