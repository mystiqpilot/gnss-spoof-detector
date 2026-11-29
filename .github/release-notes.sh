#!/usr/bin/env bash
# Prints the GitHub release text for one version, in English and Ukrainian: the file to download, the version's
# section of CHANGELOG.md and of CHANGELOG.uk.md, the signing certificate and the checksums link. Used by release.yml.
# Usage: .github/release-notes.sh VERSION CERT_SHA256
set -euo pipefail
v="$1"
cert="$2"
repo="${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:?GITHUB_REPOSITORY not set}"

# The version's section of one changelog, its headings one level down (they sit under "What's new"). GitHub shows
# every newline of a release text as a line break, so hard-wrapped lines are joined: a line that does not start a
# heading, list item or table row continues the one before.
section() {
  local s
  s="$(awk -v head="## [$v]" '
    index($0, head) == 1 { on = 1; next }
    on && /^## \[/ { exit }
    on { print }
  ' "$1" | sed '/./,$!d' | awk '
    /^[[:space:]]*$/ { if (buf != "") print buf; print ""; buf = ""; next }
    buf != "" && !/^[[:space:]]*([#|>]|[-*+] |[0-9]+\. )/ && buf !~ /^#/ { sub(/^[[:space:]]+/, ""); buf = buf " " $0; next }
    { if (buf != "") print buf; buf = $0 }
    END { if (buf != "") print buf }
  ' | sed 's/^#/##/')"
  test -n "$s" || { echo "$1 has no [$v] section" >&2; exit 1; }
  printf '%s\n' "$s"
}
en="$(section CHANGELOG.md)"
uk="$(section CHANGELOG.uk.md)"

dl="$repo/releases/download/v$v"
apk="gnss-spoof-detector-$v.apk"

cat <<EOF2
## English

GNSS Spoof Detector $v for Android 8.0 and newer. What the app does: [README]($repo/blob/v$v/README.md#readme).

### Download

**[$apk]($dl/$apk)**: one file for every phone.

A build from another source has another key: to switch, uninstall, then install this one.

Signing certificate SHA-256:

\`\`\`text
$cert
\`\`\`

Checksum of the file: [SHA256SUMS]($dl/SHA256SUMS).

### What's new in $v

$en

All versions: [CHANGELOG.md]($repo/blob/v$v/CHANGELOG.md).

## Українська

GNSS Spoof Detector $v для Android 8.0 і новіших. Що робить застосунок: [README українською]($repo/blob/v$v/README.uk.md#readme).

### Завантажити

**[$apk]($dl/$apk)**: один файл для всіх смартфонів.

Збірка з іншого джерела має інший ключ: щоб перейти, видаліть застосунок і встановіть цю.

Сертифікат підпису SHA-256:

\`\`\`text
$cert
\`\`\`

Контрольна сума файлу: [SHA256SUMS]($dl/SHA256SUMS).

### Що нового в $v

$uk

Усі версії: [CHANGELOG.uk.md]($repo/blob/v$v/CHANGELOG.uk.md).
EOF2
