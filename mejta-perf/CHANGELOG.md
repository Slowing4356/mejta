# MejtaPerf changelog

## 1.1.0

Requires MejtaCore 2.2.0 or newer, below 3.0.0.

- **Always-on watchdog defaults:** `alerts.mspt_threshold` is now `45` ms, `alerts.sustain_seconds` is `15` s, and `alerts.auto_profile` is enabled by default (no longer experimental). Added `watchdog.warn_worldgen_spikes` (`true`) and `watchdog.chunk_top_limit` (`5`, range `1..15`).
- **Top laggy chunks (`ChunkInspector`):** scans loaded entities grouped by `ChunkPos` and reports top entity-heavy chunks with exact `/tp` coordinates in lag logs, `mejtaperf.lag` notifications, and `/mperf chunks [limit]`.
- **Chunksmith / UnloadedActivity spike warnings:** recognizes `chunksmith` and `unloadedactivity` packages, mod IDs, and mixin handlers; logs a warning and includes a `worldgen_spike` field on `mejtaperf.profiler` and auto-profile `mejtaperf.lag` notifications when either reaches >= 25% of busy samples.

## 1.0.0

First release. Requires MejtaCore 1.3.0 or newer, below 2.0.0 (API version 4); built and tested against MejtaCore 1.4.0.

- **Tick monitor:**
  - TPS over 5 s, 1, 5 and 15 minutes.
  - MSPT mean, median, p95 and max.
  - Tick time per dimension.
  - It is always on and costs two clock reads per tick event.
- **Lag alerts** on `mejtaperf.lag`:
  - With sustain time, hysteresis and cooldown.
  - They list possible contributors (entities, chunks, slowest dimension, most expensive Mejta metrics) and never claim a cause.
  - A watchdog warns while one tick is stuck.
- **Profiler** (`/mperf profiler start|stop|status`):
  - Samples the server thread with Java stack traces and separates real work from waiting for the next tick.
  - Charges time to mods, counting mixin handlers for the mod that added them.
  - Saves a report with mods, hottest methods and the call tree.
  - `/mperf profiler slow <ms>` keeps only the samples of ticks that took at least that long, for lag spikes. An automatic profile on a lag alert uses it with the alert threshold.
- **`/mperf`, `/mperf entities`, `/mperf metrics [addon]`** and **`/mperf report`**: status in chat, and full text reports in `mejta-data/mejtaperf/reports/`.
- **Privacy:** no player names, addresses or secrets in notifications or reports. The one exception is that a profile report names who started it.
