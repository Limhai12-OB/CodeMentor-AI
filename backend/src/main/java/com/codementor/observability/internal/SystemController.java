package com.codementor.observability.internal;

import com.codementor.shared.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code /system} endpoints (API_CONTRACTS.md §11.2). */
@RestController
@Validated
@Tag(name = "System")
@RequestMapping(ApiPaths.V1 + "/system")
class SystemController {

  private final SystemInfoService systemInfo;

  SystemController(SystemInfoService systemInfo) {
    this.systemInfo = systemInfo;
  }

  @GetMapping("/info")
  @Operation(
      operationId = "getSystemInfo",
      summary = "Version, data location, database and privacy facts")
  SystemInfo info() {
    return systemInfo.info();
  }

  @GetMapping("/errors")
  @Operation(
      operationId = "listSystemErrors",
      summary = "Most recent unexpected errors (metadata only)")
  List<ErrorEventView> errors(@RequestParam(defaultValue = "50") @Min(1) @Max(500) int limit) {
    return systemInfo.recentErrors(limit);
  }
}
