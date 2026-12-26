# Measuring courier planning

Run from the repository root with JDK 11 and the project's Gradle dependencies cached. The comparison uses JUnit in headless mode. It needs no RuneLite login, game client, or network access.

```sh
./compare-planner.sh d3a5e3f
```

The script extracts only the reference revision's main sources and resources into a temporary directory under `build/`. It runs the same fixtures against both versions, checks the results and leaves `build/planner-before.log` and `build/planner-after.log`. Pass a different local Git revision to compare another baseline. The default is local `master`.

For a single revision or a CPU profile, run one of these commands.

```sh
./gradlew --offline test
./gradlew --offline plannerBenchmark -Psamples=100 -Pwarmup=20
./gradlew --offline plannerBenchmark -PprofilePlanner
"$JAVA_HOME/bin/jfr" print --events jdk.ExecutionSample build/planner.jfr
```

Keep profiling separate from timing. The normal test suite excludes both opt-in tasks and has no wall-clock assertions.

## What is measured

Each sample creates a new optimizer and plans a complete courier cycle from Port Sarim. The graph snapshot and bundled sloop route data are prepared before timing, as they are before the background planner runs. The offers and XP are synthetic. Mixed travel adds the bundled charter network, an Aldarin teleport and a boat summon. Each scenario warms for at least two seconds and 20 calls by default. The test JVM uses a fixed 512 MiB heap.

The report gives nearest-rank p50 and p90 wall time, mean bytes allocated on the planning thread, selected offer IDs, XP per hour and distance. Allocation measures cumulative bytes across a call. Repeat runs on the same machine for small differences. These numbers exclude rendering, client events, and finding a new path through open water.

The separate `plannerParity` task writes 4,800 records from 600 seeded examples, two travel modes and four queries each. They cover complete planning, forced and unrestricted first stops, and fixed offer bundles. Cases vary held cargo, boarding, slots, reset timing, accrued XP and elapsed time. The script compares stops, actions, quantities, travel steps and scoring byte for byte. It also checks the six timed decisions.

## Where the time went

- Journey lookups in the travel planner built a list key on every transition. Docked transitions now index a sparse table by player port, boat port, destination and cargo rules. Offshore starts keep their position in the cache key.
- The two planners repeatedly decoded the same task progress for every bundle. They now share legal transitions for matching task lengths, initial cargo, slots and reset timing. Sailing compares only possible predecessors and reuses its time and parent arrays.
- Partial bundles keep the original eight best entries in stable order. A partial route can be dropped once its travel time exceeds the budget for the eighth entry. At the last depth the budget uses the best complete plan. A tick of slack protects equal-rate ties. Offers that cannot fit before reset are excluded up front.

## Local measurements

One paired run against `d3a5e3f` on Temurin 11.0.28 used 100 timed samples per row per revision. The near-reset cases had one free slot and two completions left. The others had three slots and eight completions left.

| Mode | Offers | Original p90 (ms) | Optimized p90 (ms) | Time saved | Mean allocation saved |
|---|---:|---:|---:|---:|---:|
| Sailing | 4 | 0.187 | 0.109 | 41.7% | 8.0% |
| Sailing | 12 | 25.962 | 4.023 | 84.5% | 82.2% |
| Sailing | 12 near reset | 1.024 | 0.166 | 83.8% | 78.4% |
| Mixed | 4 | 0.710 | 0.278 | 60.8% | 73.2% |
| Mixed | 12 | 144.471 | 24.666 | 82.9% | 92.1% |
| Mixed | 12 near reset | 1.455 | 0.342 | 76.5% | 82.1% |

All 4,800 route records and six benchmark decisions matched. The largest mixed-travel case allocated 182.5 MiB per call before and 14.4 MiB after. These fixtures measure the planner in isolation. They do not estimate how often each case occurs during play.
