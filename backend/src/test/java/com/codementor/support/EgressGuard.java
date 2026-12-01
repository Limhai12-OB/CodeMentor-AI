package com.codementor.support;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Egress guard for the whole test JVM (AC-AI-07, TESTING_STRATEGY §10). Registered as the JVM's
 * name resolver through {@code META-INF/services}, it refuses to resolve any host name that isn't
 * local, so a code path that tried to reach the internet by name (GitHub, a model registry, a font
 * or telemetry host) fails the test that triggered it. Every refused name is also recorded, in case
 * a caller swallows the exception. Local names stay allowed: localhost, single-label machine names,
 * {@code *.local} and {@code *.internal} (Docker and Testcontainers hosts). IP literals don't go
 * through the resolver; tests only configure loopback ones.
 */
public final class EgressGuard extends InetAddressResolverProvider {

  /** Host names this JVM tried to resolve and was refused. */
  public static final Set<String> REFUSED = ConcurrentHashMap.newKeySet();

  static {
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(() -> {
              if (!REFUSED.isEmpty())
                System.err.println("[EgressGuard] refused non-local host names: " + REFUSED);
            }));
  }

  @Override
  public InetAddressResolver get(Configuration configuration) {
    InetAddressResolver builtin = configuration.builtinResolver();
    return new InetAddressResolver() {
      @Override
      public Stream<InetAddress> lookupByName(String host, LookupPolicy policy)
          throws UnknownHostException {
        if (!allowed(host)) {
          REFUSED.add(host);
          throw new UnknownHostException(
              "Egress guard: " + host + " is not a local host; tests must not leave this computer");
        }
        return builtin.lookupByName(host, policy);
      }

      @Override
      public String lookupByAddress(byte[] address) throws UnknownHostException {
        return builtin.lookupByAddress(address);
      }
    };
  }

  @Override
  public String name() {
    return "codementor-egress-guard";
  }

  public static boolean allowed(String host) {
    String h = host.toLowerCase(Locale.ROOT);
    if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    return h.equals("localhost")
        || h.endsWith(".localhost")
        || !h.contains(".")
        || h.endsWith(".local")
        || h.endsWith(".internal");
  }
}
