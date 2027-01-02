#!/usr/bin/env bash
# Fails when a doc names a SwingPilot Maven artifact version that does not exist on Maven Central, unless the same
# doc says that version is not yet published/unreleased. This keeps the docs from advertising artifacts that
# cannot be downloaded (for example the Maven plugin, which starts with 0.4.0).
set -euo pipefail

cd "$(dirname "$0")/.."

base="https://repo1.maven.org/maven2/io/github/dbuedenbender"
files=()
while IFS= read -r file; do
  files+=("$file")
done < <(git ls-files -- '*.md' '*.txt')

refs="$(mktemp)"
trap 'rm -f "$refs"' EXIT

# Maven coordinates in prose, code and shell commands (io.github.dbuedenbender:<artifact>:<version>).
perl -ne '
  if (!defined $prev || $ARGV ne $prev) { $line = 0; $prev = $ARGV; }
  $line++;
  while (/io\.github\.dbuedenbender:([A-Za-z0-9_.-]+):([0-9][0-9A-Za-z._+-]*)/g) {
    print "$ARGV\t$line\t$1\t$2\tcoordinate\n";
  }
  while (/repo1\.maven\.org\/maven2\/io\/github\/dbuedenbender\/([A-Za-z0-9_.-]+)\/([0-9][0-9A-Za-z._+-]*)/g) {
    print "$ARGV\t$line\t$1\t$2\turl\n";
  }
' "${files[@]}" > "$refs"

# Maven XML snippets with our groupId, artifactId and version on separate lines.
perl -0777 -ne '
  while (/<groupId>io\.github\.dbuedenbender<\/groupId>\s*<artifactId>([^<\s]+)<\/artifactId>\s*<version>([0-9][^<\s]*)<\/version>/g) {
    my $line = 1 + (substr($_, 0, $-[0]) =~ tr/\n//);
    print "$ARGV\t$line\t$1\t$2\tpom\n";
  }
' "${files[@]}" >> "$refs"

declare -A checked=()
declare -A seen=()
status=0

while IFS=$'\t' read -r file line artifact version source; do
  key="$file:$line:$artifact:$version"
  if [ -n "${seen[$key]:-}" ]; then
    continue
  fi
  seen[$key]=1

  coordinate="$artifact:$version"
  if [ -z "${checked[$coordinate]:-}" ]; then
    url="$base/$artifact/$version/$artifact-$version.pom"
    checked[$coordinate]="$(curl --silent --show-error --output /dev/null --write-out '%{http_code}' \
      --max-time 30 --retry 3 --retry-delay 2 "$url" || echo 000)"
  fi
  code="${checked[$coordinate]}"
  if [ "$code" = "200" ]; then
    continue
  fi
  if [ "$code" != "404" ]; then
    echo "::error::Could not check $coordinate on Maven Central (HTTP $code) for $file:$line" >&2
    status=1
    continue
  fi

  # Allow a version that does not exist yet only when the doc explicitly says that version is not yet published.
  if VERSION="$version" perl -0777 -ne '
      my $v = quotemeta $ENV{VERSION};
      my $notReady = qr/(?:unreleased|not\s+yet(?:\s+published)?|not\s+published|not\s+on\s+Maven\s+Central|not\s+available)/i;
      my $after = qr/\b$v\b\s*(?:\([^)]*\)\s*)?(?:is\s+)?$notReady/;
      my $before = qr/$notReady\s+(?:version\s+)?\b$v\b/;
      exit(/(?:$after|$before)/s ? 0 : 1);
    ' "$file"; then
    continue
  fi

  echo "::error file=$file,line=$line::$coordinate (from $source) does not exist on Maven Central, and $file does not say it is unreleased or not yet published" >&2
  status=1
done < "$refs"

if [ "$status" -ne 0 ]; then
  echo "Doc artifact version check failed; update the version or mark it as unreleased." >&2
  exit 1
fi

echo "Doc artifact versions OK (${#checked[@]} artifact versions checked)"
