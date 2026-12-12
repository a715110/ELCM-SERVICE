package com.dodaso.ecosystem.elcm.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dodaso.ecosystem.elcm.entity.pipeline.McpCallLog;
import com.dodaso.ecosystem.elcm.repository.pipeline.McpCallLogRepository;
import com.dodaso.ecosystem.elcm.security.CallerIdentityResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

class McpCallInterceptorTest {

  private McpCallLogRepository repository;
  private McpCallInterceptor interceptor;
  private MockHttpServletRequest request;
  private MockHttpServletResponse response;

  @BeforeEach
  void setUp() {
    repository = mock(McpCallLogRepository.class);
    final CallerIdentityResolver resolver = mock(CallerIdentityResolver.class);
    request = new MockHttpServletRequest("GET", "/api/v1/pipeline/documents/ai");
    response = new MockHttpServletResponse();
    when(resolver.loginIdOf(request)).thenReturn("sthompson");
    interceptor = new McpCallInterceptor(repository, resolver);
    ReflectionTestUtils.setField(interceptor, "enabled", true);
  }

  @Test
  void aCallWithoutTheHeaderIsNotLogged() throws Exception {
    assertTrue(interceptor.preHandle(request, response, new Object()));
    interceptor.afterCompletion(request, response, new Object(), null);
    verify(repository, never()).save(any());
  }

  @Test
  void aToolCallIsLoggedWithUserToolAndStatus() throws Exception {
    request.addHeader(McpCallInterceptor.TOOL_HEADER, "search_documents");
    assertTrue(interceptor.preHandle(request, response, new Object()));
    response.setStatus(200);
    interceptor.afterCompletion(request, response, new Object(), null);
    final ArgumentCaptor<McpCallLog> saved = ArgumentCaptor.forClass(McpCallLog.class);
    verify(repository).save(saved.capture());
    assertEquals("sthompson", saved.getValue().getLoginId());
    assertEquals("search_documents", saved.getValue().getTool());
    assertEquals(200, saved.getValue().getHttpStatus());
  }

  @Test
  void aToolNameThatIsNotPlainIsLoggedAsUnknown() throws Exception {
    request.addHeader(McpCallInterceptor.TOOL_HEADER, "x; drop table");
    interceptor.preHandle(request, response, new Object());
    interceptor.afterCompletion(request, response, new Object(), null);
    final ArgumentCaptor<McpCallLog> saved = ArgumentCaptor.forClass(McpCallLog.class);
    verify(repository).save(saved.capture());
    assertEquals("unknown", saved.getValue().getTool());
  }

  @Test
  void whenSwitchedOffAToolCallIsRefused() throws Exception {
    ReflectionTestUtils.setField(interceptor, "enabled", false);
    request.addHeader(McpCallInterceptor.TOOL_HEADER, "list_documents");
    assertFalse(interceptor.preHandle(request, response, new Object()));
    assertEquals(403, response.getStatus());
    verify(repository, never()).save(any());
  }

  @Test
  void aFailureToWriteTheLogDoesNotPropagate() throws Exception {
    when(repository.save(any())).thenThrow(new IllegalStateException("db down"));
    request.addHeader(McpCallInterceptor.TOOL_HEADER, "get_document");
    interceptor.preHandle(request, response, new Object());
    interceptor.afterCompletion(request, response, new Object(), null);
  }
}
