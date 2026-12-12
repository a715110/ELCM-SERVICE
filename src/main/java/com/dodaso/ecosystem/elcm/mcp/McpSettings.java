package com.dodaso.ecosystem.elcm.mcp;

import java.util.List;

/**
 * ADDED 2026-12-10 - what the Connect an assistant page shows. calledAt is ISO text in UTC.
 */
public record McpSettings(boolean enabled, String address, int rateLimitPerMinute, List<Tool> tools,
    List<Call> calls) {

  /** One document tool an assistant can use. */
  public record Tool(String name, String description) {
  }

  /** One call an assistant made for the signed-in user. */
  public record Call(String calledAt, String tool, int status, int durationMs) {
  }
}
