#!/bin/sh
set -eu
project_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export GRADLE_USER_HOME="${FT8YL_GRADLE_HOME:-${XDG_CACHE_HOME:-$HOME/.cache}/ft8yl-gradle}"
if [ -z "${JAVA_HOME:-}" ]; then
    for candidate in /usr/lib/jvm/java-25-openjdk-amd64 /usr/lib/jvm/java-21-openjdk-amd64; do
        if [ -x "$candidate/bin/javac" ]; then
            export JAVA_HOME="$candidate"
            break
        fi
    done
fi
exec sh "$project_dir/ft8yl/gradlew" -p "$project_dir/ft8yl" assembleDebug "$@"
