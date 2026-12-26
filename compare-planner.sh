#!/usr/bin/env bash
# Run the same headless JUnit fixtures against an earlier revision and this checkout.
set -euo pipefail
cd "$(dirname "$0")"
base=$(git rev-parse --verify "${1:-master}^{commit}")
mkdir -p build
baseline=$(mktemp -d "$PWD/build/planner-base.XXXXXX")
trap 'rm -rf -- "$baseline"' EXIT
git archive "$base" src/main | tar -x -C "$baseline"
cp build.gradle settings.gradle runelite-plugin.properties "$baseline/"
tests=src/test/java/com/harbourmaster
mkdir -p "$baseline/$tests/optimizer"
cp "$tests/Fixtures.java" "$baseline/$tests/"
cp "$tests/optimizer/"{PlannerBenchmark,PlannerParity}.java "$baseline/$tests/optimizer/"
printf 'Comparing with %s\n' "$base"
./gradlew --offline -p "$baseline" plannerParity plannerBenchmark | tee build/planner-before.log
./gradlew --offline plannerParity plannerBenchmark | tee build/planner-after.log
cmp "$baseline/build/planner-routes.txt" build/planner-routes.txt
printf 'All %s route records match.\n' "$(wc -l < build/planner-routes.txt)"

# Check the larger board decisions as well as the randomized cases above.
for side in before after; do
    grep ' p90=' "build/planner-$side.log" | sed -E 's/ p50=.* result=/ result=/' > "build/planner-$side.txt"
done
diff -u build/planner-{before,after}.txt
