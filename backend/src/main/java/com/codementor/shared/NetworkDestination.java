package com.codementor.shared;

/**
 * An outbound destination the application may contact (PRD FR-140, NFR-031). Modules that make
 * outbound calls expose a {@link Provider} bean so the Privacy page lists them truthfully.
 *
 * @param host host:port contacted
 * @param purpose what the connection is for
 * @param when when the connection happens
 * @param local whether the destination is this computer
 */
public record NetworkDestination(String host, String purpose, String when, boolean local) {

  /** Implemented by modules that make outbound connections. */
  public interface Provider {
    NetworkDestination networkDestination();
  }
}
