package com.dodaso.ecosystem.elcm.mcp;

import com.dodaso.ecosystem.elcm.entity.pipeline.McpCallLog;
import com.dodaso.ecosystem.elcm.repository.pipeline.McpCallLogRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** ADDED 2026-12-10 - builds what the Connect an assistant page shows for one user. */
@Service
@RequiredArgsConstructor
public class McpSettingsService {

  /** The tools MCP-SERVICE offers for the Documents library (ElcmTools). */
  static final List<McpSettings.Tool> TOOLS = List.of(
      new McpSettings.Tool("search_documents", "Find passages by meaning"),
      new McpSettings.Tool("list_documents", "Review and package lists"),
      new McpSettings.Tool("get_document", "One document's key data"),
      new McpSettings.Tool("compare_record", "Changes across a record"),
      new McpSettings.Tool("document_counts", "Counts per view"));

  private final McpCallLogRepository repository;

  @Value("${elcm.mcp.enabled:true}")
  private boolean enabled;

  @Value("${elcm.mcp.address:https://localhost/ai-mcp}")
  private String address;

  @Value("${elcm.mcp.rate-limit-per-minute:60}")
  private int rateLimitPerMinute;

  @Transactional(readOnly = true)
  public McpSettings forUser(final String loginId) {
    final List<McpSettings.Call> calls = repository
        .findTop20ByLoginIdOrderByCalledAtDescIdDesc(loginId).stream()
        .map(McpSettingsService::call)
        .toList();
    return new McpSettings(enabled, address, rateLimitPerMinute, TOOLS, calls);
  }

  private static McpSettings.Call call(final McpCallLog row) {
    return new McpSettings.Call(row.getCalledAt().toString(), row.getTool(), row.getHttpStatus(),
        row.getDurationMs());
  }
}
