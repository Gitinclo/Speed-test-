/**
 * Zero-dependency, GC-friendly fixed-slot ring-buffer rate limiter inspired by
 * single-core compact-state networking architectures.
 *
 * Instead of allocating and filtering a fresh JS Array on every HTTP request,
 * each tracked device key maps to a reusable integer slot backed by:
 *   - flat `Uint32Array` / `Float64Array` metadata (16 bytes per slot: head, count, lastSeen)
 *   - a lazily pooled `Float64Array(maxRequests)` circular timestamp ring
 *
 * Hot-path `consume()` and `remaining()` perform O(1) amortized pointer advances
 * with zero heap array allocations.
 */
export class SlabSlidingWindowRateLimiter {
  constructor({ maxRequests = 120, windowMs = 86_400_000, maxTrackedKeys = 10_000 } = {}) {
    this.maxRequests = Math.max(1, Math.floor(maxRequests));
    this.windowMs = Math.max(1, Math.floor(windowMs));
    this.maxTrackedKeys = Math.max(1, Math.floor(maxTrackedKeys));

    // Flat typed-array metadata per slot: 4B head + 4B count + 8B lastSeen = 16 bytes/slot
    this.heads = new Uint32Array(this.maxTrackedKeys);
    this.counts = new Uint32Array(this.maxTrackedKeys);
    this.lastSeen = new Float64Array(this.maxTrackedKeys);

    // Pooled timestamp rings reused across evictions without triggering GC
    this.rings = new Array(this.maxTrackedKeys);
    this.slotKeys = new Array(this.maxTrackedKeys);
    this.keyToSlot = new Map();
    this.freeSlots = [];
    this.nextFreshSlot = 0;
    this.allocatedRings = 0;

    this.totalConsumed = 0;
    this.totalRejected = 0;
    this.totalEvicted = 0;
  }

  consume(key, nowMs = Date.now()) {
    const normalizedKey = String(key || "unknown");
    const cutoff = nowMs - this.windowMs;
    let slot = this.keyToSlot.get(normalizedKey);

    if (slot === undefined) {
      slot = this._acquireSlot(normalizedKey, cutoff, nowMs);
    } else {
      this._pruneSlot(slot, cutoff);
    }

    const ring = this.rings[slot];
    const head = this.heads[slot];
    const count = this.counts[slot];
    this.lastSeen[slot] = nowMs;

    if (count >= this.maxRequests) {
      const oldest = ring[head];
      const retryAfterSeconds = Math.max(1, Math.ceil((oldest + this.windowMs - nowMs) / 1000));
      this.totalRejected += 1;
      return {
        allowed: false,
        remaining: 0,
        retryAfterSeconds
      };
    }

    const tail = (head + count) % this.maxRequests;
    ring[tail] = nowMs;
    this.counts[slot] = count + 1;
    this.totalConsumed += 1;

    return {
      allowed: true,
      remaining: Math.max(0, this.maxRequests - (count + 1)),
      retryAfterSeconds: 0
    };
  }

  remaining(key, nowMs = Date.now()) {
    const normalizedKey = String(key || "unknown");
    const slot = this.keyToSlot.get(normalizedKey);
    if (slot === undefined) {
      return this.maxRequests;
    }
    this._pruneSlot(slot, nowMs - this.windowMs);
    return Math.max(0, this.maxRequests - this.counts[slot]);
  }

  stats() {
    const metadataBytes =
      this.heads.byteLength + this.counts.byteLength + this.lastSeen.byteLength;
    const ringBytes = this.allocatedRings * this.maxRequests * Float64Array.BYTES_PER_ELEMENT;
    const trackedKeys = this.keyToSlot.size;
    return {
      implementation: "typed-array-ring-slab",
      trackedKeys,
      maxTrackedKeys: this.maxTrackedKeys,
      maxRequestsPerWindow: this.maxRequests,
      metadataBytesPerSlot: 16,
      ringBytesPerSlot: this.maxRequests * Float64Array.BYTES_PER_ELEMENT,
      slabAllocatedBytes: metadataBytes + ringBytes,
      allocatedRings: this.allocatedRings,
      totalConsumed: this.totalConsumed,
      totalRejected: this.totalRejected,
      totalEvicted: this.totalEvicted
    };
  }

  _pruneSlot(slot, cutoff) {
    let head = this.heads[slot];
    let count = this.counts[slot];
    const ring = this.rings[slot];
    while (count > 0 && ring[head] <= cutoff) {
      head = (head + 1) % this.maxRequests;
      count -= 1;
    }
    this.heads[slot] = head;
    this.counts[slot] = count;
  }

  _acquireSlot(key, cutoff, nowMs) {
    let slot;
    if (this.freeSlots.length > 0) {
      slot = this.freeSlots.pop();
    } else if (this.nextFreshSlot < this.maxTrackedKeys) {
      slot = this.nextFreshSlot++;
      this.rings[slot] = new Float64Array(this.maxRequests);
      this.allocatedRings += 1;
    } else {
      slot = this._evictExpiredOrLruSlot(cutoff);
    }

    this.heads[slot] = 0;
    this.counts[slot] = 0;
    this.lastSeen[slot] = nowMs;
    this.slotKeys[slot] = key;
    this.keyToSlot.set(key, slot);
    return slot;
  }

  _evictExpiredOrLruSlot(cutoff) {
    let oldestSlot = 0;
    let oldestTimestamp = Number.POSITIVE_INFINITY;

    for (let slot = 0; slot < this.nextFreshSlot; slot += 1) {
      this._pruneSlot(slot, cutoff);
      if (this.counts[slot] === 0) {
        const expiredKey = this.slotKeys[slot];
        if (expiredKey !== undefined) {
          this.keyToSlot.delete(expiredKey);
          this.slotKeys[slot] = undefined;
          this.totalEvicted += 1;
        }
        return slot;
      }
      if (this.lastSeen[slot] < oldestTimestamp) {
        oldestTimestamp = this.lastSeen[slot];
        oldestSlot = slot;
      }
    }

    const victimKey = this.slotKeys[oldestSlot];
    if (victimKey !== undefined) {
      this.keyToSlot.delete(victimKey);
      this.slotKeys[oldestSlot] = undefined;
      this.totalEvicted += 1;
    }
    return oldestSlot;
  }
}
