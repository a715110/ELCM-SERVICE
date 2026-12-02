package com.dodaso.ecosystem.elcm.controller;

import com.dodaso.ecosystem.elcm.documentlibrary.DocumentCompare;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentCompareService;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentKeyValueSync;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentLibraryDetail;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentLibraryFilters;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentLibraryPage;
import com.dodaso.ecosystem.elcm.documentlibrary.DocumentLibraryService;
import com.dodaso.ecosystem.elcm.integration.ecws.TaskRailAccess;
import com.dodaso.ecosystem.elcm.integration.ecws.TaskRailService;
import com.dodaso.ecosystem.elcm.security.CallerIdentityResolver;
import com.dodaso.ecosystem.elcm.security.CallerRoleService;
import com.dodaso.ecosystem.elcm.security.ElcmPermission;
import com.dodaso.ecosystem.elcm.security.RequiresPermission;
import com.dodaso.ecosystem.elcm.security.VerifiedCaller;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * ADDED 2026-11-30 - the Documents library of ELCM: documents with the packages they belong to and
 * the key data read from them. Read only; same permission and same Mine and All rule as the
 * package list.
 */
@RestController
@RequestMapping("/api/v1/pipeline/documents")
@RequiredArgsConstructor
public class DocumentLibraryController {

  private static final String SYSTEM_USER = "system";

  private final DocumentLibraryService documentLibraryService;
  private final DocumentCompareService documentCompareService;
  private final DocumentKeyValueSync documentKeyValueSync;
  private final TaskRailService taskRailService;
  private final CallerIdentityResolver callerIdentityResolver;
  private final CallerRoleService callerRoleService;

  @GetMapping
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public DocumentLibraryPage list(@RequestParam(required = false) final String q,
      @RequestParam(required = false) final String type,
      @RequestParam(required = false) final String workspace,
      @RequestParam(required = false) final String role,
      @RequestParam(required = false) final String packageStatus,
      @RequestParam(required = false) final String from,
      @RequestParam(required = false) final String to,
      @RequestParam(required = false) final String view,
      @RequestParam(required = false) final List<String> fv,
      @RequestParam(defaultValue = "true") final boolean mine,
      @RequestParam(required = false) final Integer offset, final HttpServletRequest request) {
    return documentLibraryService.list(caller(request), new DocumentLibraryService.Query(q, type,
        workspace, role, packageStatus, date(from), date(to), mine, offset, view, fv));
  }

  @GetMapping("/views")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public Map<String, Integer> views(@RequestParam(defaultValue = "true") final boolean mine,
      final HttpServletRequest request) {
    return documentLibraryService.viewCounts(caller(request), mine);
  }

  @GetMapping("/ai")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public DocumentLibraryPage ask(@RequestParam final String q,
      @RequestParam(defaultValue = "true") final boolean mine, final HttpServletRequest request) {
    return documentLibraryService.aiSearch(caller(request), q, mine);
  }

  /** Fills document_key_value from the extractions that already exist (run once after the table is created). */
  @PostMapping("/key-values/rebuild")
  @RequiresPermission(ElcmPermission.TEMPLATE_MANAGE)
  public Map<String, Integer> rebuildKeyValues() {
    return Map.of("documents", documentKeyValueSync.rebuildAll());
  }

  @GetMapping("/compare")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public DocumentCompare compare(@RequestParam final Long recordId, final HttpServletRequest request) {
    return documentCompareService.compare(caller(request), recordId);
  }

  @GetMapping("/filters")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public DocumentLibraryFilters filters() {
    return documentLibraryService.filters();
  }

  @GetMapping("/{id}")
  @RequiresPermission(ElcmPermission.PIPELINE_VIEW)
  public DocumentLibraryDetail detail(@PathVariable final Long id, final HttpServletRequest request) {
    return documentLibraryService.detail(caller(request), id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
  }

  private static LocalDate date(final String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(text.trim());
    } catch (final DateTimeParseException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates are written yyyy-MM-dd");
    }
  }

  private TaskRailAccess.Caller caller(final HttpServletRequest request) {
    final String login = callerIdentityResolver.loginIdOf(request);
    final List<String> roles;
    final Object verified = request.getAttribute(VerifiedCaller.ATTRIBUTE);
    if (verified instanceof VerifiedCaller vc) {
      roles = vc.roles();
    } else {
      roles = SYSTEM_USER.equalsIgnoreCase(login) ? List.of() : callerRoleService.rolesOf(login);
    }
    return taskRailService.callerOf(login, roles);
  }
}
