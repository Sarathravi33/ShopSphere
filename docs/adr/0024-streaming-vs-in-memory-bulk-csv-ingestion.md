# 0024. Streaming, backpressured CSV ingestion instead of whole-file-in-memory

## Context
Phase 9's concept checklist asks for a real, reproduced demonstration of streaming vs
in-memory I/O: a merchant bulk product upload (target: multi-GB CSV) that a naive
`Files.readAllLines()` implementation genuinely can't handle, followed by a
`BufferedReader`-based streaming rewrite with real backpressure into the downstream
sink (a staging table batch-service, Phase 10, will later read from for its bulk
price-update job).

## Decision — `NaiveBulkCsvReader` reproduces the failure, on purpose
`NaiveBulkCsvReader.readAll` calls `Files.readAllLines(path)`, which materializes
every line of the file as a `List<String>` in heap simultaneously, then builds a
second `List<BulkProductRow>` on top of that — memory use is O(file size), not O(row
being processed). It is **never wired to an HTTP endpoint** — exposing a
guaranteed-OOM code path in a running service would be a genuine self-inflicted
denial of service, not a demonstration. Its only purpose is
`NaiveVsStreamingImportOomTest`.

## Real, reproduced OOM evidence
`NaiveVsStreamingImportOomTest` generates a real ~120MB, 2,000,000-row CSV file, then
forks **two separate `java -Xmx128m` subprocesses** against the identical file: one
running `NaiveBulkCsvReader.readAll`, one running `StreamingBulkCsvReader.streamAll`.
Both readers are deliberately framework-free (no Spring dependency) specifically so
this fork is possible — a 128MB heap may not even survive booting a Spring context,
and that's not what's under test here anyway. Real, observed result:
- **Naive**: the forked subprocess crashes; stderr contains `OutOfMemoryError`.
- **Streaming**: the forked subprocess, same file, same 128MB heap, exits 0 and
  reports `STREAMING_OK rows=2000000` — every row processed successfully.

This is the strongest form of this proof available: not a mocked failure, not a
hypothetical description, but the exact same file failing one implementation and
succeeding the other under an identical, deliberately small heap.

## Decision — `StreamingBulkCsvReader`: bounded queue is what makes it backpressured
`StreamingBulkCsvReader.streamAll` reads the file one line at a time via a single
`BufferedReader`, accumulating rows into fixed-size batches (`batch-size`, default
500). Each completed batch is hand off to a **separate writer thread** through a
bounded `ArrayBlockingQueue` (`queue-capacity`, default 4). Memory use is O(queueCapacity
× batchSize), independent of file size.

The bound is what makes this genuinely **backpressured**, not merely "streamed":
`BlockingQueue.put` on a full queue blocks the reader thread until the writer drains a
slot. A slow downstream sink (a slow database, in production) directly throttles how
fast the reader consumes the file — unconsumed batches cannot pile up unboundedly in
heap while the writer falls behind, which is exactly the failure mode a naive
unbounded producer/consumer pipeline (e.g. an unbounded `LinkedBlockingQueue`, or a
`Thread` per batch with no cap) would reintroduce in a different shape.

## Downstream sink: a staging table, not a direct catalog write
`BulkProductImportService` persists each batch as a real JDBC batch insert
(`hibernate.jdbc.batch_size: 500`, `order_inserts: true`) into `staged_product_row`, in
bulk-import-service's **own** database (`bulk_import_db`) — not catalog-service's
`products` table. This mirrors every other service's data-isolation convention and
gives batch-service (Phase 10) a concrete, already-durable source to read from for its
bulk price-update job, rather than that job needing its own separate ingestion path.

## A genuine race condition, caught live — `DropFolderWatcherService`
While live-verifying the drop-folder feature (`WatchService` + `FileChannel`), a file
dropped via a shell redirect was picked up and imported with `rowsRead=0` — the
service had genuinely copied an **empty** file. `ENTRY_CREATE` fires the instant a
file's directory entry appears, not once its writer has finished flushing content;
the watcher's `handleNewFile` ran `FileChannel.transferTo` at the literal instant the
file was created, before a single byte had landed.

Fixed with a stability check (`waitUntilSizeStable`): after an `ENTRY_CREATE` event,
the watcher polls `Files.size(file)` every 100ms until two consecutive checks agree
(capped at 5s), only then performing the move. Re-verified live with the identical
drop: the file's full content (`rowsRead=1, rowsImported=1`) was correctly captured
after the fix, where the same drop had produced `rowsRead=0` before it. The more
robust real-world convention — producers write to a temp name and atomically `rename`
into `incoming-dir`, so `ENTRY_CREATE` only ever fires for a fully-formed file — isn't
something this service can enforce on an arbitrary external producer, so the
size-stability poll is the pragmatic mitigation actually shipped.

## Consequences
- The naive reader stays in the codebase, unreachable from any endpoint, purely as
  living proof for `NaiveVsStreamingImportOomTest` — a real, load-bearing test, not a
  scratch file.
- `queue-capacity` and `batch-size` are both tunable (`bulk-import.streaming.*`) — a
  slower real downstream (a remote DB over a WAN link, say) would want a larger queue
  to smooth over latency spikes; a memory-constrained deployment would want a smaller
  one.
- `DropFolderWatcherService`'s stability check adds up to `STABILITY_MAX_CHECKS ×
  STABILITY_CHECK_INTERVAL_MS` (5s) of latency before a dropped file is picked up —
  an acceptable trade against silently ingesting a partially-written file.

## Alternatives rejected
- **Fix the naive path in place (make it stream) rather than keep two readers**:
  rejected — the whole point of the exercise is a genuine, reproducible before/after;
  deleting the "before" would remove the evidence the ADR itself cites.
- **Unbounded `LinkedBlockingQueue` between reader and writer**: rejected — removes
  exactly the backpressure property being demonstrated; an unbounded queue just moves
  the O(file size) memory growth from "one big list" to "one big queue," rather than
  eliminating it.
- **Require producers to use the atomic write-then-rename convention and treat a
  mid-write file as the caller's problem**: rejected as the sole fix — it's the more
  correct convention in principle, but this service doesn't control what external
  systems drop into its folder, so shipping only a doc note without the stability
  check would leave the genuinely-reproduced bug live in production.
