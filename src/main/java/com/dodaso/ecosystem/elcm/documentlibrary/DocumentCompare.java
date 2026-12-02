package com.dodaso.ecosystem.elcm.documentlibrary;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * ADDED 2026-12-01 - the documents of one record side by side: the values read from each document,
 * what changed from the document before it, and what the record holds today (last column).
 */
@Getter
@Setter
@NoArgsConstructor
public class DocumentCompare {

  private Long recordId;
  private String recordCode;
  private String counterparty;
  private List<Column> columns = new ArrayList<>();
  private List<Row> rows = new ArrayList<>();
  /** Values that differ from the record and have not been applied. */
  private int notApplied;
  private List<String> notAppliedLabels = new ArrayList<>();

  @Getter
  @Setter
  @NoArgsConstructor
  public static class Column {

    /** DOCUMENT, or CURRENT for the terms applied to the record. */
    private String kind;
    private Long documentId;
    private Long fileUploadId;
    private String fileName;
    private String roleLabel;
    private String packageCode;
    private String packageStatus;
    private String when;
  }

  @Getter
  @Setter
  @NoArgsConstructor
  public static class Row {

    private String fieldKey;
    private String label;
    private List<Cell> cells = new ArrayList<>();
  }

  @Getter
  @Setter
  @NoArgsConstructor
  public static class Cell {

    /** BASE, SAME, CHANGED, NOT_APPLIED, MATCH or EMPTY. */
    private String state;
    private String value;
    /** The value this one replaced (CHANGED and NOT_APPLIED). */
    private String previous;
  }
}
