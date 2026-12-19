#!/bin/sh
# Builds the KaID application bundle and installs it in a folder that Spotlight and Raycast index, so that it can be launched from them.
# Usage: scripts/install.sh [--dest <folder>]
# The folder is ~/Applications by default (no administrator rights needed), or $KAID_INSTALL_DIR, or --dest (for instance /Applications).
set -e

usage() {
    echo "Usage: scripts/install.sh [--dest <folder>]"
    echo "Builds KaID.app and installs it in <folder> (default: \$KAID_INSTALL_DIR, else ~/Applications)."
}

fail() {
    echo "install.sh: $1" >&2
    exit 1
}

dest="${KAID_INSTALL_DIR:-$HOME/Applications}"
while [ $# -gt 0 ]; do
    case "$1" in
        --dest)
            [ $# -ge 2 ] || fail "--dest needs a folder"
            dest="$2"
            shift 2
            ;;
        -h | --help)
            usage
            exit 0
            ;;
        *)
            usage >&2
            exit 1
            ;;
    esac
done

# Gradle's tasks are those of the project, whatever the folder that the script is started from.
cd "$(dirname "$0")/.."

# The bundle is a macOS application; the code of KaID is portable, but nothing else is packaged yet.
[ "$(uname -s)" = "Darwin" ] || fail "this script installs the macOS application"

mkdir -p "$dest"
dest="$(cd "$dest" && pwd -P)"
installed="$dest/KaID.app"
staging="$dest/.KaID.app.new"

# Replacing the bundle under a program that runs from it would break it. Nothing is stopped for the user: other instances may be theirs.
# The command line of a process of the bundle starts with its path (and awk's own does not, which `pgrep -f` would match).
if ps -axo command= | awk -v path="$installed/Contents/" 'index($0, path) == 1 { found = 1 } END { exit !found }'; then
    fail "KaID is running from $installed: quit it and run this again"
fi

./gradlew :app:createDistributable

bundle="app/build/compose/binaries/main/app/KaID.app"
[ -d "$bundle" ] || fail "the build did not make $bundle"

# The new bundle is complete before the old one goes, so a copy that fails leaves the installed application as it was.
# The staging folder does not end with .app, so that Launch Services never takes it for an application.
trap 'rm -rf "$staging"' EXIT
rm -rf "$staging"
ditto "$bundle" "$staging"
rm -rf "$installed"
mv "$staging" "$installed"

# The bundle is signed ad hoc by the build (KaID is not signed with a Developer ID): a copy that lost that would not open.
codesign --verify --deep --strict "$installed" || fail "the signature of the installed $installed is not valid"

# Spotlight and Launch Services find a new application on their own, but after a delay: say it now.
mdimport "$installed" || true
lsregister="/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"
if [ -x "$lsregister" ]; then
    "$lsregister" -f "$installed" || true
fi

version="$(/usr/libexec/PlistBuddy -c "Print :CFBundleShortVersionString" "$installed/Contents/Info.plist")"
echo "Installed KaID $version in $installed"
echo "Open it from Spotlight or Raycast, or with: open -a \"$installed\""
