package com.codementor.workspace;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;

/**
 * Text detection and decoding shared by the scanner and the content API, so masked-range columns
 * computed at import time line up exactly with the text the API returns.
 */
public final class TextFiles {

  private static final int SNIFF_BYTES = 8192;

  private TextFiles() {}

  /** NUL byte in the first 8 KB (and no UTF-16 BOM) means binary. */
  public static boolean looksBinary(byte[] bytes) {
    if (hasUtf16Bom(bytes)) {
      return false;
    }
    int n = Math.min(bytes.length, SNIFF_BYTES);
    for (int i = 0; i < n; i++) {
      if (bytes[i] == 0) {
        return true;
      }
    }
    return false;
  }

  /** Detected charset name: UTF-8 (strict), UTF-16 (BOM), else ISO-8859-1 (fallback). */
  public static String detectEncoding(byte[] bytes) {
    if (hasUtf16Bom(bytes)) {
      return "UTF-16";
    }
    try {
      StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes));
      return "UTF-8";
    } catch (CharacterCodingException e) {
      return "ISO-8859-1";
    }
  }

  /** Decodes with the detected encoding and drops a leading BOM. */
  public static String decode(byte[] bytes, @Nullable String encoding) {
    Charset charset = StandardCharsets.UTF_8;
    if (encoding != null) {
      try {
        charset = Charset.forName(encoding);
      } catch (RuntimeException ignored) {
        // keep UTF-8
      }
    }
    String text = new String(bytes, charset);
    return text.startsWith("﻿") ? text.substring(1) : text;
  }

  private static boolean hasUtf16Bom(byte[] b) {
    return b.length >= 2
        && ((b[0] == (byte) 0xFE && b[1] == (byte) 0xFF)
            || (b[0] == (byte) 0xFF && b[1] == (byte) 0xFE));
  }
}
