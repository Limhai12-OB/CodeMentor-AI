package com.codementor.indexing.internal;

import java.util.Locale;

/** pgvector text format: {@code [0.1,0.2,…]}. Values are finite floats produced by the app. */
final class Vectors {

  private Vectors() {}

  static String literal(float[] v) {
    StringBuilder b = new StringBuilder(v.length * 10).append('[');
    for (int i = 0; i < v.length; i++) {
      if (!Float.isFinite(v[i])) throw new IllegalArgumentException("Non-finite vector component");
      if (i > 0) b.append(',');
      b.append(String.format(Locale.ROOT, "%s", v[i]));
    }
    return b.append(']').toString();
  }

  static float[] parse(String text) {
    String body = text.substring(1, text.length() - 1);
    if (body.isEmpty()) return new float[0];
    String[] parts = body.split(",");
    float[] v = new float[parts.length];
    for (int i = 0; i < parts.length; i++) v[i] = Float.parseFloat(parts[i]);
    return v;
  }
}
