package com.codementor.security.internal.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Logback converter ({@code %maskedMsg}) that masks secret-looking values in every log message as a
 * last line of defence (SYSTEM_ARCHITECTURE.md §7.1). The full secret scanner arrives in Phase 3
 * and registers its patterns in {@link LogMaskingPatterns}.
 */
public class MaskingConverter extends MessageConverter {

  @Override
  public String convert(ILoggingEvent event) {
    return LogMaskingPatterns.mask(super.convert(event));
  }
}
