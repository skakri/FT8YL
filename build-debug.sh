#!/bin/sh
set -eu
project_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export GRADLE_USER_HOME="${FT8YL_GRADLE_HOME:-${XDG_CACHE_HOME:-$HOME/.cache}/ft8yl-gradle}"
if [ -z "${JAVA_HOME:-}" ] && [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
    export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
fi
exec sh "$project_dir/ft8cn/gradlew" -p "$project_dir/ft8cn" assembleDebug "$@"
