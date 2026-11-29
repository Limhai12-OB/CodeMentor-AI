package com.codementor.ai.internal;

import com.codementor.shared.ApiException;
import com.codementor.shared.ErrorCode;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.IntSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Limits concurrent generations (default 1, FR-137) with two-level priority: interactive requests
 * (explanations, chat, lessons) are served before background ones (path/quiz generation, grading).
 * FIFO within a level. Waiting longer than the timeout fails with {@code GENERATION_BUSY}.
 */
@Component
class GenerationGate {

  /** Held while generating; release exactly once. */
  final class Permit implements AutoCloseable {
    private boolean released;
    private final boolean interactive;

    Permit(boolean interactive) {
      this.interactive = interactive;
    }

    @Override
    public void close() {
      lock.lock();
      try {
        if (!released) {
          released = true;
          active--;
          if (interactive) activeInteractive--;
          available.signalAll();
        }
      } finally {
        lock.unlock();
      }
    }
  }

  private final ReentrantLock lock = new ReentrantLock(true);
  private final Condition available = lock.newCondition();
  private final Deque<Object> interactiveQueue = new ArrayDeque<>();
  private final Deque<Object> backgroundQueue = new ArrayDeque<>();
  private final IntSupplier maxPermits;
  private int active;
  private int activeInteractive;

  @Autowired
  GenerationGate(AiSettingsStore settings) {
    this(() -> settings.runtime().maxConcurrentGenerations());
  }

  GenerationGate(IntSupplier maxPermits) {
    this.maxPermits = maxPermits;
  }

  Permit acquire(boolean interactive, Duration timeout) {
    Object ticket = new Object();
    long deadline = System.nanoTime() + timeout.toNanos();
    lock.lock();
    try {
      (interactive ? interactiveQueue : backgroundQueue).addLast(ticket);
      try {
        while (!canEnter(ticket, interactive)) {
          long remaining = deadline - System.nanoTime();
          if (remaining <= 0) {
            throw new ApiException(
                ErrorCode.GENERATION_BUSY,
                "Another AI task is still running.",
                "Try again in a moment.");
          }
          available.awaitNanos(remaining);
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new ApiException(
            ErrorCode.GENERATION_INTERRUPTED, "Interrupted while waiting for the model.");
      } finally {
        interactiveQueue.remove(ticket);
        backgroundQueue.remove(ticket);
        available.signalAll();
      }
      active++;
      if (interactive) activeInteractive++;
      return new Permit(interactive);
    } finally {
      lock.unlock();
    }
  }

  /** Position in line (1 = next) for queue feedback; 0 if not waiting. */
  int waiting() {
    lock.lock();
    try {
      return interactiveQueue.size() + backgroundQueue.size();
    } finally {
      lock.unlock();
    }
  }

  private boolean canEnter(Object ticket, boolean interactive) {
    if (active >= Math.max(1, maxPermits.getAsInt())) {
      return false;
    }
    if (interactive) {
      return interactiveQueue.peekFirst() == ticket;
    }
    return interactiveQueue.isEmpty() && backgroundQueue.peekFirst() == ticket;
  }

  /** Interactive requests waiting, or any generation running (background embedding yields). */
  boolean interactiveBusy() {
    lock.lock();
    try {
      return !interactiveQueue.isEmpty() || activeInteractive > 0;
    } finally {
      lock.unlock();
    }
  }

  int active() {
    lock.lock();
    try {
      return active;
    } finally {
      lock.unlock();
    }
  }
}
