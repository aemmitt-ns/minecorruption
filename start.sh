#!/bin/sh
# Launches Minecraft with the mod loaded (development client: no launcher, no login).
cd "$(dirname "$0")" || exit 1

# java is not on the PATH on this Mac; use Homebrew's JDK 25 unless JAVA_HOME is already set
if [ -z "$JAVA_HOME" ]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
fi
if [ ! -x "$JAVA_HOME/bin/java" ]; then
    echo "No Java found at $JAVA_HOME. Install JDK 25 (brew install openjdk) or set JAVA_HOME." >&2
    exit 1
fi

exec ./gradlew :mod:runClient "$@"
