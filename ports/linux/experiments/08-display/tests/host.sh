#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -r -- "$out"' EXIT
javac --release 11 -d "$out" guest/src/org/modavd/unityrefresh/{UnityLayout,DisplayLease,FrameFeedback}.java tests/PolicyTest.java
java -cp "$out" org.modavd.unityrefresh.PolicyTest "$out" "$@"
