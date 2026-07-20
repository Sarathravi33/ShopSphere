# 0025. Memory-mapped vs sequential-buffered writes for order-history export

## Context
Phase 9's concept checklist explicitly warns against a lazy conclusion: "don't default
to 'NIO is faster,' prove it or disprove it with the benchmark." A large order-history
export feature is the vehicle for that proof — comparing `MappedByteBuffer`
(memory-mapped) writes against a plain sequential buffered write, under **both** a
purely sequential access pattern and a genuinely random-access one, since the
prompt's own framing implies the answer depends on which pattern is used, not on the
write mechanism alone.

## Decision — a real 2x2, not a single comparison
`OrderHistoryExportService` writes `rowCount` fixed-size (64-byte) synthetic
order-history records via four combinations:
1. **Sequential + buffered stream** (`BufferedOutputStream`, records written in index
   order).
2. **Sequential + memory-mapped** (`MappedByteBuffer`, records written in index
   order).
3. **Random access + `RandomAccessFile`** (`seek` + `write` per record, at a
   Fisher-Yates-shuffled record order — a fixed seed, so the access pattern is
   identical across runs and across the two random-access strategies).
4. **Random access + memory-mapped** (`MappedByteBuffer.position` + write per record,
   same shuffled order).

Each record's fixed size means every strategy can compute an exact byte offset for
any record index directly, without a separate index/lookup structure.

## Real measured numbers
`OrderHistoryExportBenchmarkTest` ran all four combinations against 500,000 records
in the same JVM run, run three times to confirm the result wasn't a fluke:

| Run | Sequential buffered | Sequential mmap | Random `RandomAccessFile` | Random mmap |
|---|---|---|---|---|
| 1 | 65 ms | 24 ms | 2313 ms | 10 ms |
| 2 | 68 ms | 27 ms | 2402 ms | 10 ms |
| 3 | 62 ms | 24 ms | 2410 ms | 9 ms |

Two distinct findings, both real:
- **Random access**: memory-mapping is dramatically faster — roughly **230-250x**
  faster than `RandomAccessFile`'s seek-then-write-per-record pattern. Each
  `RandomAccessFile.seek`+`write` is a real syscall pair; a mapped file's writes are
  plain memory copies into pages the OS flushes asynchronously, with no per-record
  syscall at all.
- **Sequential access**: memory-mapping is *still* faster here (roughly **2.5-2.8x**),
  but nowhere near the random-access margin. This is a genuinely more nuanced result
  than the initial hypothesis ("mmap shouldn't beat a plain sequential write at all")
  — real measurement corrected the assumption rather than confirming it, which is
  exactly the discipline the phase's own prompt asks for ("prove it or disprove it,"
  not assume). The actual lesson isn't "mmap never helps sequential writes" — it's
  that **mmap's advantage is far more pronounced for genuine random access than for
  sequential access** (roughly two orders of magnitude more pronounced, per the
  numbers above), which is the specific, falsifiable claim the test asserts on
  (`randomAccessSpeedup > sequentialSpeedup × 2`) rather than a cruder "mmap always
  wins" or "mmap never wins for sequential" claim either one of which the real numbers
  would have contradicted.

## Why the random-access pattern matters for this feature specifically
A real order-history export at scale is a plausible candidate for genuine random
access — e.g., a partitioned/parallel export where multiple worker threads write
non-adjacent record ranges concurrently, or writing customer-grouped records out of
their natural sequential-scan order. The `RandomAccessFile` comparison exists to show
what that access pattern costs *without* memory-mapping (a real seek+write syscall
pair per record), which is the actual alternative implementation this feature would
otherwise use.

## A genuine Windows-specific bug, caught live
While live-verifying the HTTP demo endpoint, the second call to `/order-history-export/benchmark`
against the same `rowCount` (and therefore the same output filenames) failed with a
real `FileSystemException`: *"The requested operation cannot be performed on a file
with a user-mapped section open."* Standard Java has no explicit `unmap()` on
`MappedByteBuffer` — the OS-level mapping from the *first* call's `channel.map(...)`
is only released once that buffer object becomes unreachable and is garbage
collected, and on Windows (unlike Linux) the OS actively refuses to reopen/truncate a
file while any mapping against it is still live, rather than allowing it. Reusing a
fixed filename per `rowCount` meant every second call onward hit this.

Fixed by giving every export call a unique filename (`rowCount` **and**
`System.nanoTime()`), so no call ever reopens a path a still-live `MappedByteBuffer`
might reference — verified live by calling the benchmark endpoint twice in a row
against the identical `rowCount`, which failed before the fix and succeeded after it.
This is also simply better behavior for a real export feature regardless of the
Windows-specific trigger: repeated or concurrent export calls shouldn't silently
overwrite each other's output file.

## Consequences
- `GET /api/bulk-import/order-history-export/benchmark?rowCount=N` exposes the same
  four-way comparison live over HTTP for demonstration — the real proof is the
  benchmark test's measured numbers above, not the HTTP response.
- The Fisher-Yates shuffle uses a fixed seed (`42`) specifically so the random-access
  pattern — and therefore the benchmark numbers — are reproducible run to run, not
  dependent on JVM-startup entropy.
- `mapped.force()` is called once at the end of each memory-mapped write, not per
  record — per-record forcing would reintroduce a syscall per write and defeat the
  entire point of the comparison.

## Alternatives rejected
- **Only compare sequential-buffered vs sequential-mmap** (the prompt's literal
  wording): rejected as insufficient — it can't actually answer "when does
  memory-mapping win," since neither leg exercises genuine random access, which per
  the concept checklist is specifically where mmap is expected to matter.
- **A single benchmark run**: rejected — same reasoning as docs/adr/0022's
  virtual-thread benchmark; a one-off measurement can't distinguish a reproducible
  effect from noise, and the sequential-access result specifically needed the
  repetition to trust it wasn't a fluke.
- **Assert "memory-mapping is always faster" or default to that conclusion without
  measuring**: rejected — the concept checklist explicitly calls this out as the
  wrong instinct to ship without proof; the actual assertion in the test is a
  relative-speedup comparison specifically because it's the claim the real numbers
  support, not the strongest-sounding claim.
