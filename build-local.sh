#!/bin/bash
set -euo pipefail
project="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_USER_HOME="${ANDROID_USER_HOME:-$project/.android-local}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$project/../android/gradle-home}"
cd "$project"
./gradlew --offline --no-watch-fs --console=plain assembleDebug "$@"
