package com.codementor.shared;

import java.util.List;

/** Offset page (API_CONTRACTS.md §2.3). */
public record Page<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

  public static <T> Page<T> of(List<T> items, int page, int size, long total) {
    return new Page<>(
        List.copyOf(items), page, size, total, (int) ((total + size - 1) / Math.max(size, 1)));
  }
}
