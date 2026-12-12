package com.dodaso.ecosystem.elcm.mcp;

import com.dodaso.ecosystem.elcm.entity.pipeline.McpCallLog;
import com.dodaso.ecosystem.elcm.repository.pipeline.McpCallLogRepository;
import com.dodaso.ecosystem.elcm.security.CallerIdentityResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * ADDED 2026-12-10. Sees the calls MCP-SERVICE makes for an assistant: they carry the X-Mcp-Tool
 * header with the tool name. With elcm.mcp.enabled=false such a call is refused with 403; otherwise
 * it is written to mcp_call_log when it ends. The header is a label for the log, not proof of
 * anything: access is still decided by the token and {@code RequiresPermission}, as for every call.
 * A failure to write the log never changes the answer.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class McpCallInterceptor implements HandlerInterceptor {

  public static final String TOOL_HEADER = "X-Mcp-Tool";
  private static final String STARTED = McpCallInterceptor.class.getName() + ".started";
  private static final Pattern TOOL_NAME = Pattern.compile("[a-z][a-z0-9_]{0,59}");

  private final McpCallLogRepository repository;
  private final CallerIdentityResolver callerIdentityResolver;

  @Value("${elcm.mcp.enabled:true}")
  private boolean enabled;

  @Override
  public boolean preHandle(final HttpServletRequest request, final HttpServletResponse response,
      final Object handler) throws Exception {
    if (request.getHeader(TOOL_HEADER) == null) {
      return true;
    }
    if (!enabled) {
      response.sendError(HttpServletResponse.SC_FORBIDDEN, "Assistant access is switched off");
      return false;
    }
    request.setAttribute(STARTED, System.nanoTime());
    return true;
  }

  @Override
  public void afterCompletion(final HttpServletRequest request, final HttpServletResponse response,
      final Object handler, final Exception ex) {
    final String header = request.getHeader(TOOL_HEADER);
    final Object started = request.getAttribute(STARTED);
    if (header == null || !(started instanceof Long start)) {
      return;
    }
    try {
      final McpCallLog entry = new McpCallLog();
      entry.setLoginId(callerIdentityResolver.loginIdOf(request));
      entry.setTool(TOOL_NAME.matcher(header).matches() ? header : "unknown");
      entry.setHttpStatus(response.getStatus());
      entry.setDurationMs((int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - start) / 1_000_000L));
      entry.setCalledAt(LocalDateTime.now(ZoneOffset.UTC));
      repository.save(entry);
    } catch (final RuntimeException e) {
      log.warn("Could not write the assistant call log: {}", e.toString());
    }
  }
}
