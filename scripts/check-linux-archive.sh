#!/usr/bin/env bash
# Checks the archive of Linux that `:app:packageTarGz` makes, before it is distributed (KaSH's and KaTTY's check, with KaID's files):
# - its launcher and the JVM are for the processor it is named after (the Machine field of their ELF header): a Gradle that runs on a JDK of another
#   processor would build the runtime for that one;
# - the launcher and the helper of the runtime are executable (an archive of Gradle writes every file as 0644 unless told otherwise);
# - no library of the processor, in the folders or in the jars (where Skiko is), asks for a glibc newer than the one KaID says it runs on: the one
#   of the oldest system that builds it (Ubuntu 24.04's, 2.39).
# Usage: scripts/check-linux-archive.sh <KaID-…-linux-<x64|arm64>.tar.gz> <x64|arm64> [newest glibc, 2.39 by default]
set -euo pipefail

archive="$1"
arch="$2"
glibc="${3:-2.39}"

case "$arch" in
  x64) machine="X86-64" ;;
  arm64) machine="AArch64" ;;
  *) echo "Unknown processor: $arch" >&2; exit 2 ;;
esac

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
tar -xzf "$archive" -C "$work"
root="$(find "$work" -mindepth 1 -maxdepth 1 -type d)"
if [[ "$(echo "$root" | wc -l)" -ne 1 ]]; then
  echo "::error::The archive should hold one folder, it holds: $(ls "$work")"
  exit 1
fi

failed=0
fail() {
  echo "::error::$1"
  failed=1
}

# The libraries of the jars, unpacked: the ones of every processor, which are told apart by their header.
mkdir "$work/jars"
for jar in "$root"/lib/app/*.jar; do
  unzip -qq -o "$jar" '*.so' '*.so.*' -d "$work/jars/$(basename "$jar" .jar)" 2>/dev/null || true
done

for file in "$root/bin/KaID" "$root/lib/runtime/lib/server/libjvm.so"; do
  if [[ ! -f "$file" ]]; then
    fail "${file#"$work"/} is missing: the build does not put it where it did"
    continue
  fi
  found="$(readelf -h "$file" | sed -n 's/^ *Machine: *//p')"
  echo "${file#"$work"/}: $found"
  [[ "$found" == *"$machine"* ]] || fail "${file#"$work"/} is for $found, not $machine"
done

for file in "$root/bin/KaID" "$root/lib/runtime/lib/jspawnhelper"; do
  [[ -x "$file" ]] || fail "${file#"$work"/} is not executable"
done

# The icon that the installation gives the entry of the applications menu.
[[ -f "$root/lib/KaID.png" ]] || fail "lib/KaID.png, the icon of the menu entry, is missing"

# The newest version of glibc that each ELF file of the processor asks for.
newest="0"
while IFS= read -r -d '' file; do
  head -c 4 "$file" | grep -q $'\x7fELF' || continue
  [[ "$(readelf -h "$file" 2>/dev/null | sed -n 's/^ *Machine: *//p')" == *"$machine"* ]] || continue
  # A file that asks for no glibc (a static one, or no symbol of it) gives nothing, which is not a failure.
  version="$( (objdump -T "$file" 2>/dev/null || true) | (grep -o 'GLIBC_[0-9.]*' || true) | sed 's/GLIBC_//' | sort -V | tail -1)"
  [[ -n "$version" ]] || continue
  if [[ "$(printf '%s\n%s\n' "$glibc" "$version" | sort -V | tail -1)" != "$glibc" ]]; then
    fail "${file#"$work"/} asks for glibc $version, newer than $glibc"
  fi
  newest="$(printf '%s\n%s\n' "$newest" "$version" | sort -V | tail -1)"
done < <(find "$root" "$work/jars" -type f -print0)
echo "The newest glibc that a library asks for: $newest (at most $glibc)"

exit "$failed"
