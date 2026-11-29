/**
 * Security: local-exposure protections (loopback, Host allow-list, CORS, client header), security
 * headers and log masking (SECURITY_ARCHITECTURE.md §8). Secret scanning arrives in Phase 3.
 */
@ApplicationModule(displayName = "Security", allowedDependencies = "shared")
package com.codementor.security;

import org.springframework.modulith.ApplicationModule;
