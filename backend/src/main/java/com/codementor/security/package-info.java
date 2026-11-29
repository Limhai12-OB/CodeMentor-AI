/**
 * Security: local-exposure protections (loopback, Host allow-list, CORS, client header), security
 * headers, log masking (§8) and secret scanning of imported files ({@link
 * com.codementor.security.SecretScanner}, §6).
 */
@ApplicationModule(displayName = "Security", allowedDependencies = "shared")
package com.codementor.security;

import org.springframework.modulith.ApplicationModule;
