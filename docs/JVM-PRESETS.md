# JVM Preset Profiles for Snowey

Tuned Java 21 launch flags for Snowey servers, organized by RAM and player count.
Pick the row that matches your machine, copy the flags into your `start.sh`, and
you're done. Every flag below has a reason — if a flag isn't here, it's because
it's either useless for MC or actively harmful.

These presets target **Java 21 LTS** (OpenJDK 21 / Oracle 21), which is what
Snowey 1.21.11 is built and tested on. They do NOT use Java 25-only flags.

---

## TL;DR — pick your row

| Total RAM | Players  | Preset            | -Xmx        | GC         |
|-----------|----------|-------------------|-------------|------------|
| 2 GB      | 1–8      | `smp-tiny`        | 1536m       | G1GC       |
| 4 GB      | 8–20     | `smp-small`       | 3072m       | G1GC       |
| **6 GB**  | **20–50**| **`smp-medium`**  | **5120m**   | **G1GC**   |
| 8 GB      | 40–80    | `smp-large`       | 6656m       | G1GC       |
| 12 GB     | 60–120   | `smp-xlarge`      | 10g         | G1GC       |
| 16+ GB    | 100+     | `smp-huge`        | (RAM−4g)    | ZGC        |

**Your case (6 GB, ~70 plugins, Earth SMP)** → use `smp-medium`.

---

## The presets

### `smp-tiny` — 2 GB RAM, 1–8 players

For a small private SMP on a 2 GB VPS. Leaves ~512 MB for the OS and Aikar's
chunk cache. Aikar's flags are aggressive about reclaiming memory here because
the heap is tiny and GC pauses would be visible.

```bash
java -Xms1536m -Xmx1536m \
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 \
  -XX:G1HeapRegionSize=1M -XX:G1ReservePercent=20 \
  -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 \
  -XX:InitiatingHeapOccupancyPercent=15 -XX:G1RSetScanStackSize=32 \
  -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem \
  -XX:MaxTenuringThreshold=1 \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -Daikars.new.flags=true \
  -jar snowey.jar --nogui
```

### `smp-small` — 4 GB RAM, 8–20 players

Small community SMP. Same G1GC tuning as tiny but with a larger heap so the
chunk cache and per-player state have room to breathe.

```bash
java -Xms3072m -Xmx3072m \
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 \
  -XX:G1HeapRegionSize=1M -XX:G1ReservePercent=15 \
  -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 \
  -XX:InitiatingHeapOccupancyPercent=20 -XX:G1RSetScanStackSize=32 \
  -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem \
  -XX:MaxTenuringThreshold=1 \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -Daikars.new.flags=true \
  -jar snowey.jar --nogui
```

### `smp-medium` — 6 GB RAM, 20–50 players  ⭐ (your case)

The preset for a typical Earth SMP: 6 GB total RAM, ~70 plugins, 20–50
concurrent players, large pre-generated world (1:200 Earth map or similar).
Leaves ~768 MB for the OS and disk cache; the 5120m heap comfortably holds
the working set of a spread-out SMP with many loaded chunks.

The key tuning vs. `smp-small`: `G1HeapRegionSize=2M` (bigger regions reduce
humongous-object GC overhead on a larger heap), `InitiatingHeapOccupancyPercent=20`
(start concurrent marking early — at 6 GB you want to avoid fallback to
stop-the-world full GC), and `G1NewSizePercent=40` (keep the young generation
large enough to absorb per-tick allocation bursts from entity tracking).

```bash
java -Xms5120m -Xmx5120m \
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 \
  -XX:G1HeapRegionSize=2M -XX:G1ReservePercent=15 \
  -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 \
  -XX:InitiatingHeapOccupancyPercent=20 -XX:G1RSetScanStackSize=32 \
  -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem \
  -XX:MaxTenuringThreshold=1 \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -Daikars.new.flags=true \
  -jar snowey.jar --nogui
```

### `smp-large` — 8 GB RAM, 40–80 players

Larger community SMP. Same G1GC family, heap sized to leave ~1.2 GB for OS +
disk cache. At 8 GB total RAM G1GC is still the right choice — ZGC's overhead
isn't worth it below ~12 GB.

```bash
java -Xms6656m -Xmx6656m \
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 \
  -XX:G1HeapRegionSize=2M -XX:G1ReservePercent=15 \
  -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 \
  -XX:InitiatingHeapOccupancyPercent=20 -XX:G1RSetScanStackSize=32 \
  -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem \
  -XX:MaxTenuringThreshold=1 \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -Daikars.new.flags=true \
  -jar snowey.jar --nogui
```

### `smp-xlarge` — 12 GB RAM, 60–120 players

Big SMP. G1GC still works up to ~12 GB; above that, region bookkeeping starts
to add overhead and ZGC becomes the better choice.

```bash
java -Xms10g -Xmx10g \
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 \
  -XX:G1HeapRegionSize=4M -XX:G1ReservePercent=15 \
  -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 \
  -XX:InitiatingHeapOccupancyPercent=20 -XX:G1RSetScanStackSize=32 \
  -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem \
  -XX:MaxTenuringThreshold=1 \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -Daikars.new.flags=true \
  -jar snowey.jar --nogui
```

### `smp-huge` — 16+ GB RAM, 100+ players

At 16+ GB, switch to **ZGC** (generational, available in Java 21). ZGC's pause
times stay sub-millisecond regardless of heap size, which matters when your
heap is large enough that a G1GC mixed-GC pause could be 100–300 ms. The
throughput cost vs. G1GC is ~5–10%, well worth the pause-time guarantee.

`-Xmx` should be total RAM minus 4 GB (OS + disk cache + off-heap Netty
buffers). For a 16 GB machine: `-Xmx12g`. For 32 GB: `-Xmx28g`.

```bash
java -Xms12g -Xmx12g \
  -XX:+UseZGC -XX:+ZGenerational \
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC \
  -XX:+ParallelRefProcEnabled -XX:+AlwaysPreTouch \
  -XX:+PerfDisableSharedMem \
  -Dusing.aikars.flags=https://mcflags.emc.gs \
  -jar snowey.jar --nogui
```

> Note: ZGC does not use Aikar's G1GC-specific flags. The `-Dusing.aikars.flags`
> system property is kept so plugin authors that detect it know the server is
> GC-tuned, but the actual GC tuning is ZGC's defaults (which are excellent on
> Java 21) plus `+AlwaysPreTouch` to avoid page-fault stalls on first access.

---

## Why these flags, and why NOT some popular ones

### What's in here and why

- **`-Xms` == `-Xmx`**: forces the JVM to commit the full heap up front. Avoids
  heap-resize pauses during play. Critical for MC because a heap grow mid-tick
  can cause an MSPT spike.
- **G1GC (≤12 GB)**: Aikar's tuning is the community-standard G1GC profile for
  MC. The specific percentages above are the post-Java-16 "new Aikar's flags"
  (`-Daikars.new.flags=true`), which account for G1GC's changed defaults in
  modern JVMs.
- **ZGC + ZGenerational (≥16 GB)**: Java 21's generational ZGC is production-
  ready and gives sub-ms pauses. On huge heaps G1GC's mixed-GC pauses become
  visible (100–300 ms); ZGC eliminates them.
- **`-XX:+ParallelRefProcEnabled`**: parallelizes reference processing. MC has
  a lot of soft/weak references (chunk caches, plugin caches); this is a real
  win.
- **`-XX:+DisableExplicitGC`**: blocks plugins that call `System.gc()` from
  triggering stop-the-world full GCs. Some plugins do this defensively and it
  causes lag spikes.
- **`-XX:+PerfDisableSharedMem`**: disables the `/tmp/hsperfdata_*` shared
  memory file. Saves a tiny bit of I/O and avoids a known stalling bug on some
  NFS-mounted server hosts.
- **`-XX:MaxTenuringThreshold=1` + `SurvivorRatio=32`**: Aikar's tuning for
  short-lived MC objects. Most MC allocations die young; this promotes
  survivors quickly to avoid copying.
- **`-XX:MetaspaceSize=512M` + `-XX:MaxMetaspaceSize=1G`** (in the standalone
  `jvm-args/unix_args*.txt` profiles, not the generated `start.sh`): 83 plugins
  + dynamic lambdas load a lot of classes. Capping at 512M (the old value)
  caused catastrophic 47-second main-thread hangs — the JVM ran full metadata
  GCs before defining new lambda classes (`defineClass0` stalls seen in
  voicechat's `cleanupGroups` and the JDK HttpClient error path). The 1G cap
  stops the stalls; metaspace grows on demand so actual usage is ~400–600M,
  not the full 1G. If you use the generated `start.sh` (which omits metaspace
  flags), the JVM defaults to unlimited metaspace — also fine, but watch the
  cgroup on a tight box.

### What's NOT in here and why

- **`-XX:+UseLargePages`**: requires OS-level huge-page configuration
  (`sysctl vm.nr_hugepages`). Without it the flag is silently ignored; with it
  misconfigured it can *worsen* performance. Not included by default — see the
  "Advanced" section if you want to set it up.
- **`-XX:+AlwaysPreTouch` on G1GC**: pre-touches every heap page at startup,
  adding 10–30 s to boot. Useful on dedicated bare-metal with slow first-touch,
  harmful on VPSes where the hypervisor overcommits. Opt-in via the generator
  script; not in the default presets.
- **`-XX:+AggressiveOpts` / `-XX:+UseFastAccessorMethods`**: removed in Java 9.
  If you see these in a 2019 tutorial, the tutorial is stale.
- **`-Xincgc`**: removed in Java 9. Same.
- **String deduplication (`-XX:+UseStringDeduplication`)**: sounds great for MC
  (lots of duplicate strings from item names, locales, etc.) but in practice
  adds CPU overhead on the GC thread that outweighs the ~1–2% heap saving on
  most SMP workloads. Not included.
- **`-XX:+UseNUMA`**: only helps on multi-socket NUMA hardware. On a typical
  single-socket VPS or dedi it does nothing or slightly hurts. Not included.

---

## Advanced: large pages (optional, dedicated hosts only)

If you're on a dedicated bare-metal host and want to squeeze out another 2–5%
throughput, enable transparent huge pages for the JVM:

```bash
# As root, before starting the server:
echo 4096 > /proc/sys/vm/nr_hugepages
# Then add to your java flags:
#   -XX:+UseLargePages -XX:LargePageSizeInBytes=2M
```

Do NOT do this on a VPS — the hypervisor will fight you and you'll get
fragmentation stalls. Test with `cat /proc/meminfo | grep Huge` to confirm the
pages were actually allocated.

---

## Verifying your GC is healthy

After booting with a preset, run for 30+ minutes under normal load, then check:

```bash
# Take a 60-second GC sampling with spark (bundled with Snowey):
/spark profiler start --thread server --only-gc
# ... wait 60s ...
/spark profiler stop
```

Healthy numbers (G1GC, smp-medium):
- **Average GC pause**: < 50 ms
- **99th percentile pause**: < 200 ms
- **GC time as % of wall time**: < 5%
- **Full GC count**: 0 (if you see any full GCs, something is wrong — usually
  a plugin leak or `-Xmx` too low)

If your full-GC count is non-zero after 30 minutes, drop `-Xmx` by 512 MB and
add `-XX:+AlwaysPreTouch`, or switch up to the next preset.

---

## The generator script

`scripts/generate-start-sh.sh` in this repo produces a ready-to-run `start.sh`
for any of the presets above. Usage:

```bash
bash scripts/generate-start-sh.sh smp-medium > start.sh
chmod +x start.sh
./start.sh
```

The generator auto-detects the Snowey JAR name (looks for `snowey*.jar` or
`leaf*.jar` in the current directory) and writes the flags for the requested
preset. It also accepts an optional override for the jar name and Aikar's-flag
system properties.
