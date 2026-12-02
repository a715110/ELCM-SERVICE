package com.dodaso.ecosystem.elcm.documentlibrary;

import com.dodaso.ecosystem.elcm.integration.ecws.TaskRailAccess;
import com.dodaso.ecosystem.elcm.service.contract.ContractRecordTerms;
import com.dodaso.ecosystem.elcm.service.contract.ContractTermReadService;
import com.dodaso.ecosystem.elcm.service.contract.ContractTermView;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * ADDED 2026-12-01 - builds the compare view of one record: the critical values of its documents
 * (oldest first, at most {@value #MAX_DOCUMENTS}) against the terms currently applied to it. A value
 * that differs from the document before it is CHANGED when the record already holds it and
 * NOT_APPLIED when it does not. Read only; a user who may see none of the documents gets 404.
 */
@Service
@RequiredArgsConstructor
public class DocumentCompareService {

  static final int MAX_DOCUMENTS = 6;

  private final DocumentLibraryService library;
  private final ContractTermReadService termReadService;

  @Transactional(readOnly = true)
  public DocumentCompare compare(final TaskRailAccess.Caller caller, final Long recordId) {
    final List<DocumentLibraryItem> docs = new ArrayList<>();
    for (final DocumentLibraryItem d : library.onRecord(caller, recordId, MAX_DOCUMENTS)) {
      if ("READ".equals(d.getExtractionState())) {
        docs.add(d);
      }
    }
    if (docs.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No readable documents on this record");
    }
    final ContractRecordTerms terms = termReadService.terms(recordId, false);
    final Map<String, ContractTermView> current = new HashMap<>();
    String lastApplied = null;
    for (final ContractTermView t : terms.terms()) {
      current.put(t.fieldKey(), t);
      if (t.appliedAt() != null && (lastApplied == null || t.appliedAt().compareTo(lastApplied) > 0)) {
        lastApplied = t.appliedAt();
      }
    }

    final DocumentCompare out = new DocumentCompare();
    out.setRecordId(recordId);
    out.setRecordCode(terms.record().recordCode());
    out.setCounterparty(terms.record().counterparty());

    final Map<String, String> labels = new LinkedHashMap<>();
    for (final DocumentLibraryItem d : docs) {
      out.getColumns().add(column(d));
      for (final DocumentLibraryItem.KeyValue kv : d.getKeyData()) {
        if (kv.isCritical()) {
          labels.putIfAbsent(kv.getKey(), kv.getLabel());
        }
      }
    }
    final DocumentCompare.Column now = new DocumentCompare.Column();
    now.setKind("CURRENT");
    now.setFileName("Terms applied to the record");
    now.setRoleLabel("Current terms");
    now.setWhen(lastApplied);
    out.getColumns().add(now);

    for (final Map.Entry<String, String> field : labels.entrySet()) {
      final DocumentCompare.Row row = new DocumentCompare.Row();
      row.setFieldKey(field.getKey());
      row.setLabel(field.getValue());
      final ContractTermView held = current.get(field.getKey());
      final String heldValue = held == null ? null : held.value();
      String last = null;
      boolean pending = false;
      for (final DocumentLibraryItem d : docs) {
        final DocumentCompare.Cell cell = new DocumentCompare.Cell();
        final String value = valueOf(d, field.getKey());
        cell.setValue(value);
        if (value == null) {
          cell.setState("EMPTY");
        } else if (last == null) {
          cell.setState("BASE");
        } else if (same(value, last)) {
          cell.setState("SAME");
        } else {
          cell.setPrevious(last);
          if (heldValue != null && same(value, heldValue)) {
            cell.setState("CHANGED");
          } else {
            cell.setState("NOT_APPLIED");
            pending = true;
            out.setNotApplied(out.getNotApplied() + 1);
          }
        }
        if (value != null) {
          last = value;
        }
        row.getCells().add(cell);
      }
      if (pending) {
        out.getNotAppliedLabels().add(field.getValue());
      }
      final DocumentCompare.Cell held2 = new DocumentCompare.Cell();
      held2.setValue(heldValue);
      held2.setState(heldValue == null ? "EMPTY" : "MATCH");
      row.getCells().add(held2);
      out.getRows().add(row);
    }
    return out;
  }

  private static DocumentCompare.Column column(final DocumentLibraryItem d) {
    final DocumentCompare.Column c = new DocumentCompare.Column();
    c.setKind("DOCUMENT");
    c.setDocumentId(d.getId());
    c.setFileUploadId(d.getFileUploadId());
    c.setFileName(d.getFileName());
    c.setWhen(d.getUploadedAt());
    if (!d.getPackages().isEmpty()) {
      final DocumentLibraryItem.PackageRef p = d.getPackages().get(0);
      c.setRoleLabel(p.getRoleLabel() == null || p.getRoleLabel().isBlank() ? "No role yet" : p.getRoleLabel());
      c.setPackageCode(p.getPackageCode());
      c.setPackageStatus(p.getStatusLabel());
    } else {
      c.setRoleLabel("Not in a package");
    }
    return c;
  }

  private static String valueOf(final DocumentLibraryItem d, final String key) {
    for (final DocumentLibraryItem.KeyValue kv : d.getKeyData()) {
      if (key.equals(kv.getKey()) && kv.getValue() != null && !kv.getValue().isBlank()) {
        return kv.getValue();
      }
    }
    return null;
  }

  /** Equal after ignoring case, spaces, a dollar sign and thousands commas; numbers compare by value. */
  static boolean same(final String a, final String b) {
    final String x = normal(a);
    final String y = normal(b);
    if (x.equals(y)) {
      return true;
    }
    try {
      return new BigDecimal(x).compareTo(new BigDecimal(y)) == 0;
    } catch (final NumberFormatException e) {
      return false;
    }
  }

  private static String normal(final String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace("$", "").replace(",", "")
        .replaceAll("\\s+", " ");
  }
}
