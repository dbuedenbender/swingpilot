#!/usr/bin/env bash
# Downloads the SwingSet3 sources at a pinned commit, checks their hash and builds build/swingset3.jar for Java 7.
# Needs JAVA_HOME pointing to a JDK 11-19 (javac --release 7), curl and tar.
set -euo pipefail

commit="4c818d15eabdef91fd799ef631712866fc1a75d7"
sha256="cc690615d9579de44da618e4eb8243216accccf1a9d2682aae50f8045a88810d"
url="https://codeload.github.com/sjas/swingset3/tar.gz/$commit"

here="$(cd "$(dirname "$0")" && pwd)"
out="$here/build"
javac="${JAVA_HOME:?Set JAVA_HOME to a JDK 11-19}/bin/javac"
jar="$JAVA_HOME/bin/jar"

rm -rf "$out"
mkdir -p "$out/download" "$out/classes" "$out/lib"

curl -fsSL -o "$out/download/swingset3.tar.gz" "$url"
actual="$(sha256sum "$out/download/swingset3.tar.gz" | cut -c1-64)"
if [ "$actual" != "$sha256" ]; then
  echo "SHA-256 mismatch for $url: expected $sha256, got $actual" >&2
  exit 1
fi
tar -xzf "$out/download/swingset3.tar.gz" -C "$out/download"
src="$out/download/swingset3-$commit/trunk/SwingSet3"

# The mirror builds source URLs as "file://" + user.dir + "/src/...", which on Windows reads the drive letter as a
# host name. The code viewer then keeps entries without a text pane, and every look-and-feel switch throws a
# NullPointerException. Load the sources from the classpath instead; the jar contains them.
demo_java="$src/src/com/sun/swingset3/Demo.java"
broken='URL url = new URL("file://" + System.getProperty("user.dir") + "/src/" + path);'
fixed='URL url = Demo.class.getClassLoader().getResource(path); if (url == null) throw new MalformedURLException(path);'
grep -qF "$broken" "$demo_java" || { echo "Demo.java no longer contains the line to patch" >&2; exit 1; }
sed -i "s|$(printf '%s' "$broken" | sed 's/[][\.*^$/|]/\\&/g')|$fixed|" "$demo_java"

cp "$src"/lib/*.jar "$out/lib/"
classpath="$(cd "$out/lib" && ls *.jar | sed 's|^|lib/|' | tr '\n' ' ')"

(
  cd "$src/src"
  find . -name '*.java' > "$out/sources.txt"
  case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) cp_arg="$(cygpath -m "$src"/lib/*.jar | tr '\n' ';')" ;;
    *) cp_arg="$(ls "$src"/lib/*.jar | tr '\n' ':')" ;;
  esac
  "$javac" --release 7 -nowarn -encoding UTF-8 -cp "$cp_arg" -d "$out/classes" @"$out/sources.txt"
  find . -type f | while read -r file; do
    mkdir -p "$out/classes/$(dirname "$file")"
    cp "$file" "$out/classes/$file"
  done
)

printf 'Main-Class: com.sun.swingset3.SwingSet3\nClass-Path: %s\n' "$classpath" > "$out/manifest.txt"
"$jar" --create --file "$out/swingset3.jar" --manifest "$out/manifest.txt" -C "$out/classes" .
rm -rf "$out/classes" "$out/download" "$out/sources.txt" "$out/manifest.txt"
echo "Built $out/swingset3.jar"
