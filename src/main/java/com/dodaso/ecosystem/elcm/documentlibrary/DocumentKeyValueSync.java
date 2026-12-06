package com.dodaso.ecosystem.elcm.documentlibrary;

import com.dodaso.ecosystem.elcm.entity.extraction.ExtractionFieldResult;
import com.dodaso.ecosystem.elcm.entity.extraction.ExtractionJob;
import com.dodaso.ecosystem.elcm.entity.extraction.ExtractionTemplateField;
import com.dodaso.ecosystem.elcm.entity.pipeline.DocumentKeyValue;
import com.dodaso.ecosystem.elcm.repository.extraction.ExtractionFieldResultRepository;
import com.dodaso.ecosystem.elcm.repository.extraction.ExtractionJobRepository;
import com.dodaso.ecosystem.elcm.repository.pipeline.DocumentKeyValueRepository;
import com.dodaso.ecosystem.elcm.service.extraction.ExtractionStore;
import com.dodaso.ecosystem.elcm.service.extraction.ReviewRules;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADDED 2026-12-02 - keeps document_key_value current: the values of a document's newest extraction
 * job, in typed columns. Called when an extraction job completes and when a reviewer saves a field;
 * rebuildAll() fills the table from the extractions that already exist. A reviewer's corrected
 * value wins over the extracted one. A failure here is logged and never stops the extraction or the
 * review that called it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentKeyValueSync {

  private static final int MAX_TEXT = 2000;

  private final ExtractionJobRepository jobRepository;
  private final ExtractionFieldResultRepository resultRepository;
  private final DocumentKeyValueRepository repository;

  /** Rebuilds the rows of the document of this job, unless a newer job of the document exists. */
  @Transactional
  public void refreshJob(final Long jobId) {
    try {
      final ExtractionJob job = jobRepository.findById(jobId).orElse(null);
      if (job == null || job.getStagedDocument() == null) {
        return;
      }
      write(job);
    } catch (final RuntimeException e) {
      log.warn("Key values of job {} were not refreshed: {}", jobId, e.toString());
    }
  }

  /** Rebuilds every document from its newest completed job; returns the number of documents. */
  @Transactional
  public int rebuildAll() {
    final Map<Long, ExtractionJob> newest = new HashMap<>();
    for (final ExtractionJob job : jobRepository.findAll()) {
      if (job.getStagedDocument() == null || !completed(job)) {
        continue;
      }
      newest.merge(job.getStagedDocument().getId(), job, (a, b) -> a.getId() > b.getId() ? a : b);
    }
    int done = 0;
    for (final ExtractionJob job : newest.values()) {
      try {
        write(job);
        done++;
      } catch (final RuntimeException e) {
        log.warn("Key values of job {} were not rebuilt: {}", job.getId(), e.toString());
      }
    }
    return done;
  }

  private void write(final ExtractionJob job) {
    final Long documentId = job.getStagedDocument().getId();
    final ExtractionJob newest = jobRepository
        .findFirstByStagedDocument_IdOrderByIdDesc(documentId).orElse(job);
    if (!newest.getId().equals(job.getId())) {
      return;
    }
    if (superseded(job)) {
      // Declined or sent to be read again: the old values no longer describe the document.
      repository.deleteAllFor(documentId);
      return;
    }
    if (!completed(job)) {
      return;
    }
    final List<DocumentKeyValue> rows = new ArrayList<>();
    final LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    for (final ExtractionFieldResult r : resultRepository.findDetailedByJobId(job.getId())) {
      final String text = textOf(r);
      if (text == null) {
        continue;
      }
      final ExtractionTemplateField f = r.getTemplateField();
      final String type = f.getDataType() == null || f.getDataType().getCode() == null ? "STRING"
          : f.getDataType().getCode();
      final DocumentKeyValue kv = new DocumentKeyValue();
      kv.setStagedDocumentId(documentId);
      kv.setJobId(job.getId());
      kv.setFieldKey(f.getFieldKey());
      kv.setLabel(f.getLabel());
      kv.setDataType(type);
      kv.setValueText(text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text);
      typed(kv, type, text);
      kv.setCritical(Boolean.TRUE.equals(f.getIsCritical()));
      kv.setVerified(Boolean.TRUE.equals(r.getVerifiedFlag()));
      kv.setSourceFieldResultId(r.getId());
      kv.setUpdatedAt(now);
      rows.add(kv);
    }
    repository.deleteAllFor(documentId);
    repository.saveAll(rows);
  }

  private static boolean superseded(final ExtractionJob job) {
    return job.getStatus() != null
        && ExtractionStore.JOB_SUPERSEDED.equals(job.getStatus().getCode());
  }

  private static boolean completed(final ExtractionJob job) {
    return job.getStatus() != null && ExtractionStore.JOB_COMPLETED.equals(job.getStatus().getCode());
  }

  /** The reviewer's corrected value when there is one, else the extracted value; null when blank. */
  static String textOf(final ExtractionFieldResult r) {
    final String corrected = r.getCorrectedValue() == null ? "" : r.getCorrectedValue().trim();
    if (!corrected.isEmpty()) {
      return corrected;
    }
    final String extracted = r.getExtractedValue() == null ? "" : r.getExtractedValue().trim();
    return extracted.isEmpty() ? null : extracted;
  }

  /** Fills the typed column of the type; a value that does not parse stays text only. */
  static void typed(final DocumentKeyValue kv, final String type, final String text) {
    try {
      switch (type) {
        case "NUMBER" -> {
          final String plain = ReviewRules.normalize("NUMBER", text);
          kv.setValueNumber(plain == null ? null : new BigDecimal(plain));
        }
        case "DATE" -> kv.setValueDate(LocalDate.parse(text));
        case "BOOLEAN" -> {
          final String t = text.toLowerCase(Locale.ROOT);
          if ("true".equals(t) || "yes".equals(t)) {
            kv.setValueBoolean(true);
          } else if ("false".equals(t) || "no".equals(t)) {
            kv.setValueBoolean(false);
          }
        }
        default -> {
        }
      }
    } catch (final NumberFormatException | DateTimeParseException e) {
      // not a valid value of its type: kept as text, never matches a typed filter
    }
  }
}
