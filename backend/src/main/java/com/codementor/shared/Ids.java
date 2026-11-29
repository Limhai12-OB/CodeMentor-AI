package com.codementor.shared;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * UUIDv7 generator (RFC 9562): 48-bit Unix millisecond timestamp, version 7, variant 2, random
 * remainder. Time-ordered IDs keep B-tree indexes compact (DATABASE_DESIGN.md §2).
 */
public final class Ids {

  private static final SecureRandom RANDOM = new SecureRandom();

  private Ids() {}

  public static UUID newId() {
    return newId(Clock.systemUTC());
  }

  static UUID newId(Clock clock) {
    long millis = clock.millis();
    long randA = RANDOM.nextInt(1 << 12); // 12 bits
    long msb = (millis & 0xFFFF_FFFF_FFFFL) << 16 | 0x7000L | randA;
    long lsb = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
    return new UUID(msb, lsb);
  }

  /** Extracts the embedded millisecond timestamp of a UUIDv7. */
  public static long timestampMillis(UUID id) {
    if (id.version() != 7) {
      throw new IllegalArgumentException("Not a UUIDv7: " + id);
    }
    return id.getMostSignificantBits() >>> 16;
  }
}
