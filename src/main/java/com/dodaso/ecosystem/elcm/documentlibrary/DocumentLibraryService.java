package com.dodaso.ecosystem.elcm.documentlibrary;

import com.dodaso.ecosystem.auth.dto.UserDirectoryDTO;
import com.dodaso.ecosystem.common.dto.FileUploadDTO;
import com.dodaso.ecosystem.elcm.entity.lookup.LkpContractType;
import com.dodaso.ecosystem.elcm.entity.lookup.LkpDocumentRole;
import com.dodaso.ecosystem.elcm.entity.lookup.LkpPackageStatus;
import com.dodaso.ecosystem.elcm.entity.pipeline.Workspace;
import com.dodaso.ecosystem.ai.constant.ElcmSourceTypeEnum;
import com.dodaso.ecosystem.elcm.integration.ai.ElcmAiSearchRequest;
import com.dodaso.ecosystem.elcm.integration.ai.ElcmAiSearchResult;
import com.dodaso.ecosystem.elcm.integration.ai.ElcmAiSearchService;
import com.dodaso.ecosystem.elcm.integration.ecws.TaskRailAccess;
import com.dodaso.ecosystem.elcm.integration.ecws.TaskRailService;
import com.dodaso.ecosystem.elcm.repository.lookup.LkpContractTypeRepository;
import com.dodaso.ecosystem.elcm.repository.lookup.LkpDocumentRoleRepository;
import com.dodaso.ecosystem.elcm.repository.lookup.LkpPackageStatusRepository;
import com.dodaso.ecosystem.elcm.repository.pipeline.DocumentKeyValueRepository;
import com.dodaso.ecosystem.elcm.repository.pipeline.WorkspaceRepository;
import com.dodaso.ecosystem.elcm.service.pipeline.AssigneeDirectoryLookupService;
import com.dodaso.ecosystem.elcm.service.extraction.ReviewRules;
import com.dodaso.ecosystem.elcm.service.pipeline.FileUploadLookupService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADDED 2026-11-30 - the Documents library: one row per document with the packages it belongs to and
 * the key data read from it. Read only. The Mine and All rule is the one of the package list
 * (TaskRailService.canSeeAll): without the right to see all, only documents the user uploaded or
 * works on through a package are returned, and asking for one of another user's documents gives
 * "not found".
 */
@Service
@RequiredArgsConstructor
public class DocumentLibraryService {

  public static final int PAGE_SIZE = 20;
  /** Key values shown in a list row; the detail shows every field. */
  static final int LIST_KEY_VALUES = 4;
  private static final int RELATED_LIMIT = 10;
  private static final LocalDateTime EARLIEST = LocalDateTime.of(1970, 1, 1, 0, 0);
  private static final LocalDateTime LATEST = LocalDateTime.of(2999, 12, 31, 0, 0);

  private final DocumentLibraryRepository repository;
  private final FileUploadLookupService fileLookup;
  private final AssigneeDirectoryLookupService directory;
  private final LkpContractTypeRepository contractTypeRepository;
  private final WorkspaceRepository workspaceRepository;
  private final LkpDocumentRoleRepository roleRepository;
  private final LkpPackageStatusRepository packageStatusRepository;
  private final DocumentKeyValueRepository keyValueRepository;
  private final ElcmAiSearchService aiSearchService;

  /** What the user asked for; blank values mean no filter. */
  /** The saved views of the library. */
  public static final List<String> VIEWS =
      List.of("ALL", "NEEDS_REVIEW", "NOT_IN_PACKAGE", "DUPLICATES", "RECENT");
  private static final int RECENT_DAYS = 7;
  private static final int AI_LIMIT = 20;
  private static final int MAX_FIELD_FILTERS = 3;

  public record Query(String q, String type, String workspace, String role, String packageStatus,
      LocalDate from, LocalDate to, boolean mine, Integer offset, String view,
      List<String> fieldFilters) {
  }

  @Transactional(readOnly = true)
  public DocumentLibraryPage list(final TaskRailAccess.Caller caller, final Query query) {
    final boolean canSeeAll = TaskRailService.canSeeAll(caller);
    final boolean all = canSeeAll && !query.mine();
    final int from = query.offset() == null ? 0 : Math.max(0, query.offset());
    final String login = lower(caller.login());
    final Set<Long> ids = matchingIds(query.fieldFilters());
    final Page<DocumentLibraryRepository.Line> found = repository.findPage(all, login,
        like(query.q()), blank(query.type()), blank(query.workspace()), blank(query.role()),
        blank(query.packageStatus()), viewOf(query.view()), LocalDateTime.now(ZoneOffset.UTC).minusDays(RECENT_DAYS),
        ids != null, ids == null ? List.of(-1L) : (ids.isEmpty() ? List.of(-1L) : ids),
        query.from() == null ? EARLIEST : query.from().atStartOfDay(),
        query.to() == null ? LATEST : query.to().plusDays(1).atStartOfDay(),
        PageRequest.of(from / PAGE_SIZE, PAGE_SIZE));
    final DocumentLibraryPage page = new DocumentLibraryPage();
    page.getItems().addAll(build(found.getContent(), false));
    page.setTotal((int) Math.min(Integer.MAX_VALUE, found.getTotalElements()));
    final int end = from - from % PAGE_SIZE + found.getContent().size();
    page.setNextOffset(end < found.getTotalElements() ? end : null);
    page.setCanSeeAll(canSeeAll);
    return page;
  }

  /** The document with every key value, or empty when it does not exist or the user may not see it. */
  @Transactional(readOnly = true)
  public Optional<DocumentLibraryDetail> detail(final TaskRailAccess.Caller caller, final Long id) {
    final boolean all = TaskRailService.canSeeAll(caller);
    final String login = lower(caller.login());
    final List<DocumentLibraryRepository.Line> lines = repository.findVisible(id, all, login);
    if (lines.isEmpty()) {
      return Optional.empty();
    }
    final DocumentLibraryDetail detail = new DocumentLibraryDetail();
    final DocumentLibraryItem item = build(lines, true).get(0);
    detail.setDocument(item);
    final String hash = lines.get(0).getContentHash();
    if (hash != null && !hash.isBlank() && lines.get(0).getWorkspace() != null) {
      detail.getDuplicates().addAll(build(
          repository.findDuplicates(hash, lines.get(0).getWorkspace(), id, all, login), false));
    }
    if (lines.get(0).getRecordId() != null) {
      final List<DocumentLibraryRepository.Line> related = repository.findRelated(
          lines.get(0).getRecordId(), id, all, login, PageRequest.of(0, RELATED_LIMIT));
      detail.getRelated().addAll(build(related, false));
    }
    return Optional.of(detail);
  }

  /**
   * AI search over documents: the documents the AI index finds for a question, best first, that
   * the user may see. Each item carries the passage that matched. 503 when AI search is down. Not
   * in a transaction on purpose: the call to the AI service must not hold a database connection.
   */
  public DocumentLibraryPage aiSearch(final TaskRailAccess.Caller caller, final String question,
      final boolean mine) {
    final boolean canSeeAll = TaskRailService.canSeeAll(caller);
    final boolean all = canSeeAll && !mine;
    final List<ElcmAiSearchResult> hits = aiSearchService.search(new ElcmAiSearchRequest(question, null,
        List.of(ElcmSourceTypeEnum.STAGED_DOCUMENT.getSourceType()), AI_LIMIT), caller.login());
    final Map<Long, ElcmAiSearchResult> byId = new LinkedHashMap<>();
    for (final ElcmAiSearchResult hit : hits) {
      if (hit.sourceId() != null) {
        byId.putIfAbsent(hit.sourceId(), hit);
      }
    }
    final DocumentLibraryPage page = new DocumentLibraryPage();
    page.setCanSeeAll(canSeeAll);
    if (byId.isEmpty()) {
      page.setTotal(0);
      return page;
    }
    final Map<Long, DocumentLibraryItem> items = new HashMap<>();
    for (final DocumentLibraryItem item : build(repository.findVisibleByIds(byId.keySet(), all,
        lower(caller.login())), false)) {
      items.put(item.getId(), item);
    }
    for (final Map.Entry<Long, ElcmAiSearchResult> e : byId.entrySet()) {
      final DocumentLibraryItem item = items.get(e.getKey());
      if (item != null) {
        item.setAiSnippet(e.getValue().snippet());
        item.setAiScore(e.getValue().score());
        page.getItems().add(item);
      }
    }
    page.setTotal(page.getItems().size());
    return page;
  }

  /** How many documents each saved view holds for this user (no other filter applied). */
  @Transactional(readOnly = true)
  public Map<String, Integer> viewCounts(final TaskRailAccess.Caller caller, final boolean mine) {
    final boolean all = TaskRailService.canSeeAll(caller) && !mine;
    final String login = lower(caller.login());
    final Map<String, Integer> counts = new LinkedHashMap<>();
    for (final String view : VIEWS) {
      final Page<DocumentLibraryRepository.Line> found = repository.findPage(all, login, "", "", "",
          "", "", view, LocalDateTime.now(ZoneOffset.UTC).minusDays(RECENT_DAYS), false, List.of(-1L),
          EARLIEST, LATEST,
          PageRequest.of(0, 1));
      counts.put(view, (int) Math.min(Integer.MAX_VALUE, found.getTotalElements()));
    }
    return counts;
  }

  /** The documents on one record the user may see, oldest first; used by the compare page. */
  @Transactional(readOnly = true)
  public List<DocumentLibraryItem> onRecord(final TaskRailAccess.Caller caller, final Long recordId,
      final int limit) {
    final boolean all = TaskRailService.canSeeAll(caller);
    final List<DocumentLibraryRepository.Line> lines = new ArrayList<>(repository.findRelated(
        recordId, -1L, all, lower(caller.login()), PageRequest.of(0, Math.max(1, limit))));
    java.util.Collections.reverse(lines);
    return build(lines, true);
  }

  @Transactional(readOnly = true)
  public DocumentLibraryFilters filters() {
    final DocumentLibraryFilters out = new DocumentLibraryFilters();
    for (final LkpContractType t : contractTypeRepository.findAll()) {
      if (!Boolean.FALSE.equals(t.getIsActive())) {
        out.getTypes().add(new DocumentLibraryFilters.Option(t.getCode(), t.getLabel()));
      }
    }
    for (final Workspace w : workspaceRepository.findAll()) {
      if (!Boolean.FALSE.equals(w.getIsActive())) {
        out.getWorkspaces().add(new DocumentLibraryFilters.Option(w.getCode(), w.getName()));
      }
    }
    for (final LkpDocumentRole r : roleRepository.findActiveOrdered()) {
      out.getRoles().add(new DocumentLibraryFilters.Option(r.getCode(), r.getLabel()));
    }
    for (final LkpPackageStatus s : packageStatusRepository.findAll()) {
      if (!Boolean.FALSE.equals(s.getIsActive())) {
        out.getPackageStatuses().add(new DocumentLibraryFilters.Option(s.getCode(), s.getLabel()));
      }
    }
    for (final DocumentKeyValueRepository.FieldLine f : keyValueRepository.findFields()) {
      final DocumentLibraryFilters.FieldOption o = new DocumentLibraryFilters.FieldOption();
      o.setKey(f.getFieldKey());
      o.setLabel(f.getLabel());
      o.setDataType(f.getDataType());
      o.setCritical(f.getCritical() != null && f.getCritical() > 0);
      out.getFields().add(o);
    }
    final Comparator<DocumentLibraryFilters.Option> byLabel =
        Comparator.comparing(o -> String.valueOf(o.getLabel()).toLowerCase(Locale.ROOT));
    out.getTypes().sort(byLabel);
    out.getWorkspaces().sort(byLabel);
    return out;
  }

  List<DocumentLibraryItem> build(final List<DocumentLibraryRepository.Line> lines,
      final boolean allFields) {
    if (lines.isEmpty()) {
      return List.of();
    }
    final Set<Long> ids = new LinkedHashSet<>();
    final Set<Long> fileIds = new HashSet<>();
    for (final DocumentLibraryRepository.Line line : lines) {
      ids.add(line.getId());
      if (line.getFileUploadId() != null) {
        fileIds.add(line.getFileUploadId());
      }
    }
    final Map<Long, FileUploadDTO> files = fileLookup.findByIds(fileIds);
    final Map<String, Long> sameContent = new HashMap<>();
    final Set<String> hashes = new HashSet<>();
    for (final DocumentLibraryRepository.Line line : lines) {
      if (line.getContentHash() != null && !line.getContentHash().isBlank()) {
        hashes.add(line.getContentHash());
      }
    }
    if (!hashes.isEmpty()) {
      for (final DocumentLibraryRepository.DuplicateCountLine c : repository.countByHash(hashes)) {
        sameContent.put(c.getHash() + "|" + c.getWorkspace(), c.getTotal());
      }
    }
    final Map<String, String> names = new HashMap<>();

    final Map<Long, List<DocumentLibraryItem.PackageRef>> packages = new HashMap<>();
    for (final DocumentLibraryRepository.PackageLine p : repository.findPackages(ids)) {
      final DocumentLibraryItem.PackageRef ref = new DocumentLibraryItem.PackageRef();
      ref.setPackageId(p.getPackageId());
      ref.setPackageCode(p.getPackageCode());
      ref.setStatusCode(p.getStatusCode());
      ref.setStatusLabel(p.getStatusLabel());
      ref.setRoleLabel(p.getRoleLabel());
      ref.setAssigneeLoginId(p.getAssigneeId());
      ref.setAssignee(nameOf(p.getAssigneeId(), names));
      ref.setAddedAt(p.getAddedAt() == null ? null : p.getAddedAt().toString());
      ref.setRecordCode(p.getRecordCode());
      packages.computeIfAbsent(p.getDocumentId(), k -> new ArrayList<>()).add(ref);
    }

    // The newest extraction job of each document is the one whose values count.
    final Map<Long, DocumentLibraryRepository.JobLine> latest = new HashMap<>();
    for (final DocumentLibraryRepository.JobLine job : repository.findJobs(ids)) {
      latest.put(job.getDocumentId(), job);
    }
    final Map<Long, List<DocumentLibraryRepository.FieldLine>> fieldsByJob = new HashMap<>();
    final Set<Long> appliedIds = new HashSet<>();
    if (!latest.isEmpty()) {
      final Set<Long> jobIds = new HashSet<>();
      for (final DocumentLibraryRepository.JobLine job : latest.values()) {
        jobIds.add(job.getId());
      }
      final List<DocumentLibraryRepository.FieldLine> fields =
          repository.findFields(jobIds, !allFields);
      final Set<Long> resultIds = new HashSet<>();
      for (final DocumentLibraryRepository.FieldLine f : fields) {
        fieldsByJob.computeIfAbsent(f.getJobId(), k -> new ArrayList<>()).add(f);
        resultIds.add(f.getId());
      }
      if (!resultIds.isEmpty()) {
        appliedIds.addAll(repository.findAppliedResultIds(resultIds));
      }
    }

    final Map<Long, DocumentLibraryItem> byId = new LinkedHashMap<>();
    for (final DocumentLibraryRepository.Line line : lines) {
      final DocumentLibraryItem item = new DocumentLibraryItem();
      item.setId(line.getId());
      item.setFileUploadId(line.getFileUploadId());
      final FileUploadDTO file = files.get(line.getFileUploadId());
      item.setFileName(file != null && file.getFileName() != null ? file.getFileName()
          : "Document " + line.getId());
      item.setContentType(file == null ? null : file.getContentType());
      item.setContractType(line.getContractType());
      item.setWorkspace(line.getWorkspace());
      item.setRecordId(line.getRecordId());
      item.setRecordCode(line.getRecordCode());
      item.setCounterparty(line.getCounterparty());
      item.setUploadedByLoginId(line.getUploadedBy());
      item.setUploadedBy(nameOf(line.getUploadedBy(), names));
      item.setUploadedAt(line.getUploadedAt() == null ? null : line.getUploadedAt().toString());
      item.setContentHash(line.getContentHash());
      final Long same = sameContent.get(line.getContentHash() + "|" + line.getWorkspace());
      item.setDuplicateCount(same == null || same < 2 ? 0 : (int) (same - 1));
      item.setPackages(packages.getOrDefault(line.getId(), new ArrayList<>()));
      final DocumentLibraryRepository.JobLine job = latest.get(line.getId());
      if (job != null) {
        applyJob(item, job);
        if (!"SUPERSEDED".equals(job.getStatusCode())) {
          final List<DocumentLibraryRepository.FieldLine> fields =
              fieldsByJob.getOrDefault(job.getId(), List.of());
          fill(item, fields, appliedIds, allFields);
        }
      }
      byId.put(line.getId(), item);
    }
    return new ArrayList<>(byId.values());
  }

  private static void applyJob(final DocumentLibraryItem item,
      final DocumentLibraryRepository.JobLine job) {
    final String code = job.getStatusCode() == null ? "" : job.getStatusCode();
    switch (code) {
      case "COMPLETED" -> {
        item.setExtractionState("READ");
        item.setExtractionLabel(job.getNeedsReview() != null && job.getNeedsReview() > 0
            ? "Extracted, " + job.getNeedsReview() + " to review" : "Extracted");
      }
      case "SUPERSEDED" -> {
        item.setExtractionState("READING");
        item.setExtractionLabel("Set aside, will be extracted again");
      }
      case "FAILED" -> {
        item.setExtractionState("FAILED");
        item.setExtractionLabel("Extraction failed");
      }
      default -> {
        item.setExtractionState("READING");
        item.setExtractionLabel("Extracting");
      }
    }
    item.setNeedsReview(job.getNeedsReview() == null ? 0 : job.getNeedsReview());
    item.setOcrPct(job.getOcrPct());
    item.setTemplateName(job.getTemplateName());
    item.setReadAt(job.getCompletedAt() == null ? null : job.getCompletedAt().toString());
  }

  private static void fill(final DocumentLibraryItem item,
      final List<DocumentLibraryRepository.FieldLine> fields, final Set<Long> appliedIds,
      final boolean allFields) {
    int shown = 0;
    int hidden = 0;
    for (final DocumentLibraryRepository.FieldLine f : fields) {
      final String corrected = trimToNull(f.getCorrectedValue());
      final String value = corrected != null ? corrected : trimToNull(f.getExtractedValue());
      if (!allFields && (value == null || shown >= LIST_KEY_VALUES)) {
        if (value != null) {
          hidden++;
        }
        continue;
      }
      final DocumentLibraryItem.KeyValue kv = new DocumentLibraryItem.KeyValue();
      kv.setResultId(f.getId());
      kv.setKey(f.getFieldKey());
      kv.setLabel(f.getLabel());
      kv.setValue(value);
      kv.setCritical(Boolean.TRUE.equals(f.getCritical()));
      kv.setVerified(Boolean.TRUE.equals(f.getVerified()));
      kv.setNeedsReview(Boolean.TRUE.equals(f.getNeedsReview()));
      kv.setCorrected(corrected != null);
      kv.setApplied(appliedIds.contains(f.getId()));
      kv.setFieldStatus(f.getFieldStatus());
      kv.setQuote(f.getQuote());
      kv.setPage(f.getPageNo());
      kv.setConfidence(f.getConfidence());
      item.getKeyData().add(kv);
      shown++;
    }
    item.setMoreKeyData(hidden);
  }

  private String nameOf(final String login, final Map<String, String> cache) {
    if (login == null || login.isBlank()) {
      return "";
    }
    return cache.computeIfAbsent(login, key -> directory.findByAssigneeId(key)
        .map(UserDirectoryDTO::getDisplayName)
        .filter(name -> name != null && !name.isBlank())
        .orElse(key));
  }

  private static String like(final String q) {
    final String t = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    return t.isEmpty() ? "" : "%" + t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
  }

  /**
   * Ids of the documents that pass every field filter, or null when there is none. A filter is
   * written key|op|value with op HAS, LT, GT, EQ or CONTAINS; which ops are valid depends on the
   * type of the field (dates and numbers take LT, GT and EQ, text takes CONTAINS and EQ).
   */
  private Set<Long> matchingIds(final List<String> filters) {
    if (filters == null || filters.isEmpty()) {
      return null;
    }
    if (filters.size() > MAX_FIELD_FILTERS) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "Use at most " + MAX_FIELD_FILTERS + " field filters");
    }
    final Map<String, String> types = new HashMap<>();
    for (final DocumentKeyValueRepository.FieldLine f : keyValueRepository.findFields()) {
      types.put(f.getFieldKey(), f.getDataType());
    }
    Set<Long> result = null;
    for (final String raw : filters) {
      final String[] part = raw == null ? new String[0] : raw.split("\\|", 3);
      if (part.length < 2 || part[0].isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A field filter is written field|op|value");
      }
      final String key = part[0].trim();
      final String op = part[1].trim().toUpperCase(Locale.ROOT);
      final String value = part.length > 2 ? part[2].trim() : "";
      final String type = types.get(key);
      final Set<Long> ids = new HashSet<>();
      if (type != null) {
        ids.addAll(idsFor(key, type, op, value));
      }
      if (result == null) {
        result = ids;
      } else {
        result.retainAll(ids);
      }
    }
    return result;
  }

  private List<Long> idsFor(final String key, final String type, final String op, final String value) {
    final LocalDate noDate = LocalDate.of(1970, 1, 1);
    if ("HAS".equals(op)) {
      return keyValueRepository.findDocumentIds(key, "HAS", noDate, BigDecimal.ZERO, "");
    }
    if ("DATE".equals(type) && List.of("LT", "GT", "EQ").contains(op)) {
      try {
        return keyValueRepository.findDocumentIds(key, "D_" + op, LocalDate.parse(value), BigDecimal.ZERO, "");
      } catch (final DateTimeParseException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write the date as yyyy-mm-dd");
      }
    }
    if ("NUMBER".equals(type) && List.of("LT", "GT", "EQ").contains(op)) {
      try {
        final String plain = ReviewRules.normalize("NUMBER", value);
        return keyValueRepository.findDocumentIds(key, "N_" + op, noDate, new BigDecimal(plain), "");
      } catch (final NumberFormatException | NullPointerException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write the amount as a plain number");
      }
    }
    if (!"DATE".equals(type) && !"NUMBER".equals(type)) {
      final String text = value.toLowerCase(Locale.ROOT);
      if ("CONTAINS".equals(op)) {
        return keyValueRepository.findDocumentIds(key, "T_CONTAINS", noDate, BigDecimal.ZERO,
            "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
      }
      if ("EQ".equals(op)) {
        return keyValueRepository.findDocumentIds(key, "T_EQ", noDate, BigDecimal.ZERO, text);
      }
    }
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That test does not fit this field");
  }

  private static String viewOf(final String view) {
    final String v = view == null ? "" : view.trim().toUpperCase(Locale.ROOT);
    return VIEWS.contains(v) ? v : "ALL";
  }

  private static String blank(final String s) {
    return s == null ? "" : s.trim();
  }

  private static String lower(final String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  private static String trimToNull(final String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }
}
