/**
 * Shared kernel: IDs, error model, pagination, configuration and correlation helpers. No business
 * logic. Every module may depend on it (declared as a Modulith shared module).
 */
@ApplicationModule(displayName = "Shared kernel")
package com.codementor.shared;

import org.springframework.modulith.ApplicationModule;
