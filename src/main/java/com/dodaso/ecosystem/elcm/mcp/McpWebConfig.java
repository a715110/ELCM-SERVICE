package com.dodaso.ecosystem.elcm.mcp;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * ADDED 2026-12-10. Registers {@link McpCallInterceptor} for the Documents library API. It runs
 * before the permission check (order -10), so a call that is denied is still written to the log.
 */
@Configuration
@RequiredArgsConstructor
public class McpWebConfig implements WebMvcConfigurer {

  private final McpCallInterceptor mcpCallInterceptor;

  @Override
  public void addInterceptors(final InterceptorRegistry registry) {
    registry.addInterceptor(mcpCallInterceptor)
        .addPathPatterns("/api/v1/pipeline/documents", "/api/v1/pipeline/documents/**")
        .order(-10);
  }
}
