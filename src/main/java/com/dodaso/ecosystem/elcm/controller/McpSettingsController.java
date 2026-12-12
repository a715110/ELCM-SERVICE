package com.dodaso.ecosystem.elcm.controller;

import com.dodaso.ecosystem.elcm.mcp.McpSettings;
import com.dodaso.ecosystem.elcm.mcp.McpSettingsService;
import com.dodaso.ecosystem.elcm.security.CallerIdentityResolver;
import com.dodaso.ecosystem.elcm.security.ElcmPermission;
import com.dodaso.ecosystem.elcm.security.RequiresPermission;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ADDED 2026-12-10 - the Connect an assistant page: where an assistant connects, the tools it gets
 * and the calls it recently made for the signed-in user. Read only; a user sees their own calls.
 */
@RestController
@RequestMapping("/api/v1/pipeline/mcp")
@RequiredArgsConstructor
public class McpSettingsController {

  private final McpSettingsService mcpSettingsService;
  private final CallerIdentityResolver callerIdentityResolver;

  @GetMapping("/settings")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public McpSettings settings(final HttpServletRequest request) {
    return mcpSettingsService.forUser(callerIdentityResolver.loginIdOf(request));
  }
}
