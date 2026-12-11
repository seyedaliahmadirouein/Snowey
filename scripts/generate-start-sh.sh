#!/usr/bin/env bash
#
# generate-start-sh.sh — emit a ready-to-run start.sh for Snowey, tuned for
# a given RAM/player profile. See docs/JVM-PRESETS.md for the rationale
# behind each preset's flags.
#
# Usage:
#   bash scripts/generate-start-sh.sh <preset> [options]
#
#   <preset>           one of:
#                        smp-tiny   (2 GB, 1-8 players)
#                        smp-small  (4 GB, 8-20 players)
#                        smp-medium (6 GB, 20-50 players)   <-- default for Earth SMP
#                        smp-large  (8 GB, 40-80 players)
#                        smp-xlarge (12 GB, 60-120 players)
#                        smp-huge   (16+ GB, 100+ players, ZGC)
#
# Options:
#   --jar <name>       override the auto-detected jar name
#   --xmx <size>       override the preset's -Xmx (e.g. 4g, 5120m)
#   --extra-flags <s>  append extra JVM flags (quoted string)
#   --aikar-flags      force Aikar's-flag system properties on (default: on for G1GC presets)
#   --no-aikar-flags   force Aikar's-flag system properties off
#   --pre-touch        add -XX:+AlwaysPreTouch (slower boot, no first-touch stalls)
#   --help             show this help
#
# The script writes the start.sh content to stdout. Redirect to a file:
#   bash scripts/generate-start-sh.sh smp-medium > start.sh && chmod +x start.sh

set -euo pipefail

PRESET=""
JAR_OVERRIDE=""
XMX_OVERRIDE=""
EXTRA_FLAGS=""
FORCE_AIKAR=""
PRE_TOUCH=false

print_help() {
  sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'
  exit 0
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --help|-h) print_help ;;
    --jar) JAR_OVERRIDE="$2"; shift 2 ;;
    --xmx) XMX_OVERRIDE="$2"; shift 2 ;;
    --extra-flags) EXTRA_FLAGS="$2"; shift 2 ;;
    --aikar-flags) FORCE_AIKAR=on; shift ;;
    --no-aikar-flags) FORCE_AIKAR=off; shift ;;
    --pre-touch) PRE_TOUCH=true; shift ;;
    -*)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
    *)
      if [[ -z "$PRESET" ]]; then
        PRESET="$1"; shift
      else
        echo "Unexpected argument: $1 (preset already set to $PRESET)" >&2
        exit 1
      fi
      ;;
  esac
done

if [[ -z "$PRESET" ]]; then
  echo "Error: preset is required. One of: smp-tiny smp-small smp-medium smp-large smp-xlarge smp-huge" >&2
  exit 1
fi

# Each preset defines: xmx, gc family, and the GC-specific flags.
# Aikar's-flag system properties are on by default for G1GC presets; ZGC uses
# its own defaults so the properties are informational only.
declare -A PRESET_XMX=(
  [smp-tiny]="1536m"
  [smp-small]="3072m"
  [smp-medium]="5120m"
  [smp-large]="6656m"
  [smp-xlarge]="10g"
  [smp-huge]="12g"
)

# G1GC Aikar's-flag core. Region size is injected by the caller; the rest is
# constant. Returns space-separated flags (no backslashes) so the caller can
# read them into an array cleanly.
aikar_g1gc_flags() {
  echo "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 -XX:G1ReservePercent=15 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=20 -XX:G1RSetScanStackSize=32 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1"
}

zgc_flags() {
  echo "-XX:+UseZGC -XX:+ZGenerational -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+ParallelRefProcEnabled -XX:+PerfDisableSharedMem"
}

# Per-preset region size and GC family. The tiny/small presets use 1M regions
# (smaller heap → smaller regions to avoid humongous objects); medium and up
# use 2M or 4M to reduce region-bookkeeping overhead.
declare -A PRESET_REGION=(
  [smp-tiny]="1M"
  [smp-small]="1M"
  [smp-medium]="2M"
  [smp-large]="2M"
  [smp-xlarge]="4M"
  [smp-huge]=""
)

declare -A PRESET_GC=(
  [smp-tiny]="g1gc"
  [smp-small]="g1gc"
  [smp-medium]="g1gc"
  [smp-large]="g1gc"
  [smp-xlarge]="g1gc"
  [smp-huge]="zgc"
)

if [[ -z "${PRESET_XMX[$PRESET]:-}" ]]; then
  echo "Error: unknown preset '$PRESET'. Valid: ${!PRESET_XMX[*]}" >&2
  exit 1
fi

XMX="${XMX_OVERRIDE:-${PRESET_XMX[$PRESET]}}"
GC="${PRESET_GC[$PRESET]}"
REGION="${PRESET_REGION[$PRESET]}"

# Resolve the Aikar's-flag system properties.
if [[ -z "$FORCE_AIKAR" ]]; then
  if [[ "$GC" == "g1gc" ]]; then
    AIKAR_PROPS=(-Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true)
  else
    # ZGC: keep the detection property so plugins know the server is GC-tuned,
    # but not the new-flags property (that's G1GC-specific).
    AIKAR_PROPS=(-Dusing.aikars.flags=https://mcflags.emc.gs)
  fi
elif [[ "$FORCE_AIKAR" == "on" ]]; then
  AIKAR_PROPS=(-Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true)
else
  AIKAR_PROPS=()
fi

# Build the jar-name detection block for the emitted start.sh. The emitted
# script auto-detects the jar at run time so the same start.sh survives a
# jar-name change (e.g. snowey.jar -> snowey-1.21.11-17.jar after an update).
JAR_BLOCK='JAR="$(ls -1 snowey*.jar leaf*.jar 2>/dev/null | head -n1)"
if [[ -z "$JAR" ]]; then
  echo "Error: no snowey*.jar or leaf*.jar found in the current directory." >&2
  exit 1
fi'
if [[ -n "$JAR_OVERRIDE" ]]; then
  JAR_BLOCK="JAR='${JAR_OVERRIDE}'"
fi

# Build the ordered list of JVM flags as an array. This is far more robust
# than string-interpolating into a heredoc with backslash continuations.
FLAGS=()
FLAGS+=("-Xms${XMX}" "-Xmx${XMX}")
if [[ "$GC" == "g1gc" ]]; then
  read -r -a _GC_ARR <<< "$(aikar_g1gc_flags)"
  # Inject the region size right before G1ReservePercent (which the template
  # always contains), so the emitted flags read in a sensible order.
  for f in "${_GC_ARR[@]}"; do
    [[ "$f" == "-XX:G1ReservePercent=15" && -n "$REGION" ]] && FLAGS+=("-XX:G1HeapRegionSize=${REGION}")
    FLAGS+=("$f")
  done
elif [[ "$GC" == "zgc" ]]; then
  read -r -a _GC_ARR <<< "$(zgc_flags)"
  FLAGS+=("${_GC_ARR[@]}")
fi
$PRE_TOUCH && FLAGS+=("-XX:+AlwaysPreTouch")
[[ "${#AIKAR_PROPS[@]}" -gt 0 ]] && FLAGS+=("${AIKAR_PROPS[@]}")
[[ -n "$EXTRA_FLAGS" ]] && read -r -a _EXTRA_ARR <<< "$EXTRA_FLAGS" && FLAGS+=("${_EXTRA_ARR[@]}")

# Emit the start.sh header.
cat <<EOF
#!/usr/bin/env bash
#
# start.sh — generated by Snowey's generate-start-sh.sh
# Preset: ${PRESET}  (Xmx: ${XMX}, GC: ${GC}$([[ -n "$REGION" ]] && echo ", regions: $REGION"))
# See docs/JVM-PRESETS.md for the rationale behind every flag.
#
# Regenerate with:  bash scripts/generate-start-sh.sh ${PRESET}

set -euo pipefail

# Auto-detect the server jar (survives jar-name changes after updates).
${JAR_BLOCK}

echo "Starting Snowey with \$JAR (preset: ${PRESET}, Xmx: ${XMX})"

# JVM flags:
EOF

# Emit "exec java \" followed by each flag on its own line, backslash-continued,
# ending with the -jar line (no trailing backslash).
printf 'exec java \\\n'
for f in "${FLAGS[@]}"; do
  printf '  %s \\\n' "$f"
done
printf '  -jar "$JAR" --nogui\n'
