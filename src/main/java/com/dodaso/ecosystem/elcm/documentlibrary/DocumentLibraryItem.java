package com.dodaso.ecosystem.elcm.documentlibrary;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** ADDED 2026-11-30 - one document in the library: where it is used and what was read from it. */
@Getter
@Setter
@NoArgsConstructor
public class DocumentLibraryItem {

  private Long id;
  private Long fileUploadId;
  private String fileName;
  private String contentType;
  private String contractType;
  private String workspace;
  private Long recordId;
  private String recordCode;
  private String counterparty;
  private String uploadedByLoginId;
  private String uploadedBy;
  private String uploadedAt;
  private String contentHash;
  /** NONE, READING, READ, FAILED. */
  private String extractionState = "NONE";
  private String extractionLabel = "Not extracted yet";
  private int needsReview;
  private BigDecimal ocrPct;
  private String templateName;
  private String readAt;
  private List<PackageRef> packages = new ArrayList<>();
  private List<KeyValue> keyData = new ArrayList<>();
  /** Key values not shown in the list row (the detail shows all of them). */
  private int moreKeyData;
  /** Other documents with the same content in the same workspace. */
  private int duplicateCount;
  /** Set only for AI search results: the passage that matched and its score. */
  private String aiSnippet;
  private Double aiScore;

  @Getter
  @Setter
  @NoArgsConstructor
  public static class PackageRef {

    private Long packageId;
    private String packageCode;
    private String statusCode;
    private String statusLabel;
    private String roleLabel;
    private String assigneeLoginId;
    private String assignee;
    private String addedAt;
    private String recordCode;
  }

  @Getter
  @Setter
  @NoArgsConstructor
  public static class KeyValue {

    private Long resultId;
    private String key;
    private String label;
    private String value;
    private boolean critical;
    private boolean verified;
    private boolean needsReview;
    private boolean corrected;
    /** True when a value taken from this field is part of a contract record. */
    private boolean applied;
    private String fieldStatus;
    private String quote;
    private Integer page;
    private BigDecimal confidence;
  }
}
