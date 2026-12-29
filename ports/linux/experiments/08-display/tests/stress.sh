#!/usr/bin/env bash
# Offline lifecycle and feedback tests. No Android SDK or device needed.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
src=guest/src/org/modavd/unityrefresh
# Redirect Android imports only. The actual event handling, policy, rollback,
# callback identities and status formatter all run from the production sources.
for name in RefreshApp TaskProbe StatusReceiver; do
    sed -E 's/^import android\..*\.([[:alnum:]_]+);$/import org.modavd.unityrefresh.RuntimeStress.\1;/' \
        "$src/$name.java" > "$out/$name.java"
done
javac -J-XX:ActiveProcessorCount=2 -J-XX:+UseSerialGC --release 11 -d "$out" \
    "$src"/{DisplayLease,FrameFeedback,UnityLayout}.java "$out"/*.java tests/RuntimeStress.java
java -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -cp "$out" \
    org.modavd.unityrefresh.RuntimeStress "$out" "$@"
