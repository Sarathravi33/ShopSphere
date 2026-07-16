# Concepts not hand-implemented in ShopSphere

Everything else on the assessment sheet gets built as a real feature — see [implementation_plan.md](implementation_plan.md) §5 for the full traceability table. These two rows are the exception: they're JDK-internal mechanics you rely on by *using* `HashMap`/`ConcurrentHashMap` correctly, not something an application ever implements from scratch. Below is the depth a senior engineer should carry into a design discussion or an incident review.

They're not disconnected from the app, either — `cart-service` (Phase 2) and `inventory-service` (Phase 3) both put a `ConcurrentHashMap` on the hot path, and every design call made there (initial capacity, key design, why not `Hashtable`) rests on the internals below.

---

## HashMap Internals

### Structure
`HashMap<K,V>` is backed by an array of buckets (`Node<K,V>[] table`, default capacity 16, always a power of two). Each bucket holds a linked chain (or, since Java 8, a red-black tree once a chain gets long) of entries that hashed to that bucket index.

### The hashing path — `put(key, value)`
1. `hash(key)`: `HashMap` doesn't use `key.hashCode()` directly. It computes `h = key.hashCode(); h ^= (h >>> 16)` — XOR-folding the high 16 bits into the low 16 bits. This "hash spreading" exists because the bucket index is computed as `hash & (capacity - 1)` (a fast mask, valid only because capacity is a power of two) — using only the low bits directly would mean two keys whose `hashCode()`s differ only in high bits collide on every table size. Spreading mixes that high-bit information down before masking.
2. `index = hash & (table.length - 1)` — locate the bucket.
3. If the bucket is empty, insert directly. If not, walk the chain: compare `hash` first (cheap), then `equals()` (only if hashes match) to find an existing key to overwrite; otherwise append.

### Resize (rehashing)
A `threshold = capacity * loadFactor` (default load factor `0.75`) triggers a resize once `size > threshold`. Resize **doubles** capacity and re-buckets every entry. Because capacity is always a power of two, Java 8+ can do this without recomputing the full hash for most entries: for each old bucket, an entry either stays at the same index or moves to `index + oldCapacity`, decided by a single extra bit check (`hash & oldCapacity`) — this is why resize, while still O(n), is cheaper in Java 8+ than in Java 7.

**Why load factor 0.75 and not 1.0 or 0.5?** It's the JDK's tuned trade-off between space (lower factor = more empty buckets = more memory) and time (higher factor = longer chains = slower lookups). 0.75 keeps average chain length short (~0.75 entries/bucket at capacity) without wasting more than a quarter of the table on empty slots.

**Practical implication for `cart-service`:** if you know you're about to bulk-load N entries (e.g., hydrating a cart from Redis on cache miss), size the map up front — `new HashMap<>(expectedSize * 4/3)` — to avoid multiple resize-and-rehash passes during the load.

### Collision Handling
A collision is two keys mapping to the same bucket index (not necessarily the same `hashCode()` — different hashes can still mask to the same index).

- **Chaining (the default):** colliding entries form a singly linked list off the bucket. Lookup degrades from O(1) toward O(n) in the worst case — the classic pathological case being a poorly-designed `hashCode()` (or a malicious key set — hash-flooding was a real DoS vector against naive hash-based structures before this mitigation existed).
- **Treeification (Java 8+):** once a single bucket's chain length reaches `TREEIFY_THRESHOLD` (8) *and* the table has at least `MIN_TREEIFY_CAPACITY` (64) buckets total, that bucket's chain is converted into a small red-black tree, ordered first by hash and, if the key type implements `Comparable`, by natural ordering as a tiebreaker. This bounds worst-case lookup at that bucket to O(log n) instead of O(n). It untreeifies back to a list (`UNTREEIFY_THRESHOLD` = 6) if the bucket shrinks again.
- **Open addressing (not what `HashMap` does, worth knowing as the alternative):** some hash tables (e.g., Python's `dict`) instead probe for the next free slot in the array itself on collision, rather than chaining externally. Trade-off: better cache locality (no pointer-chasing through a linked chain) but harder deletion (needs tombstones) and more sensitive to load factor as it approaches 1.0 (probe sequences get long). `HashMap`'s designers chose chaining + treeification instead, prioritizing predictable worst-case behavior over raw cache locality.

### Why this matters for choosing `ConcurrentHashMap` (used in Phase 2/3)
`ConcurrentHashMap` shares this same bucket/chain/tree structure but replaces `HashMap`'s "no thread-safety at all" with **per-bucket locking** (a `synchronized` block scoped to the bin being modified, not a single map-wide lock) plus CAS (`compareAndSwap`) for the common lock-free reads and simple insert-into-empty-bucket case. That's the concrete reason `cart-service`'s concurrent add-to-cart merge (`compute`/`computeIfAbsent`) scales under contention where wrapping a plain `HashMap` in one `synchronized` block (or `Collections.synchronizedMap`) would serialize *all* keys through a single lock, even keys in unrelated buckets. `Hashtable` — the pre-Java-5 alternative — takes exactly that single-lock approach, which is why it's avoided here.

**Takeaway for review conversations:** "we used `ConcurrentHashMap`" is a weak answer on its own. "We used `ConcurrentHashMap` because bucket-level locking lets concurrent updates to different carts proceed without contending on the same lock, unlike a map-wide `synchronized` wrapper" is the senior-level answer — and it's exactly the ADR expected in Phase 2.
