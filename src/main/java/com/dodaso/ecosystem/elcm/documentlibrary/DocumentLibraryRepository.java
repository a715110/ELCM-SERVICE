package com.dodaso.ecosystem.elcm.documentlibrary;

import com.dodaso.ecosystem.elcm.entity.pipeline.StagedDocument;
import com.dodaso.ecosystem.elcm.integration.packagerail.PackageRailRepository;
import com.dodaso.ecosystem.elcm.service.extraction.ExtractionStore;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * ADDED 2026-11-30 - reads for the Documents library (one row per document, not per package).
 * Read only. Empty-string and far-date sentinels stand for "no filter", so every query has the same
 * parameters whatever the user chose.
 */
public interface DocumentLibraryRepository extends Repository<StagedDocument, Long> {

  String COLUMNS = "select d.id as id, d.fileUploadId as fileUploadId, ct.label as contractType,"
      + " w.code as workspace, r.id as recordId, r.recordCode as recordCode, cp.name as counterparty,"
      + " d.uploadedBy as uploadedBy, d.uploadedAt as uploadedAt, d.contentHash as contentHash";

  String FROM = " from StagedDocument d left join d.contractType ct left join d.workspace w"
      + " left join d.targetRecord r left join r.counterparty cp where d.deletedAt is null";

  /** Same Mine rule as the package list: a document is yours when you uploaded it or work on a package it is in. */
  String ACCESS = " and (:all = true or lower(d.uploadedBy) = :login or lower(d.createdBy) = :login"
      + " or d.id in (select pdm.stagedDocument.id from PackageDocument pdm join pdm.contractPackage p"
      + " where " + PackageRailRepository.MINE_RULE + "))";

  String FILTERS = " and (:like = '' or lower(r.recordCode) like :like or lower(cp.name) like :like"
      + " or lower(ct.label) like :like"
      + " or d.id in (select pdq.stagedDocument.id from PackageDocument pdq"
      + " where lower(pdq.contractPackage.packageCode) like :like)"
      + " or d.id in (select fr.job.stagedDocument.id from ExtractionFieldResult fr"
      + " where lower(coalesce(fr.correctedValue, fr.extractedValue)) like :like))"
      + " and (:type = '' or ct.code = :type)"
      + " and (:workspace = '' or w.code = :workspace)"
      + " and (:role = '' or d.id in (select pdr.stagedDocument.id from PackageDocument pdr"
      + " where pdr.documentRole.code = :role))"
      + " and (:packageStatus = '' or d.id in (select pds.stagedDocument.id from PackageDocument pds"
      + " where pds.contractPackage.status.code = :packageStatus))"
      + " and (:view = 'ALL'"
      + " or (:view = 'NOT_IN_PACKAGE' and d.id not in"
      + " (select pdn.stagedDocument.id from PackageDocument pdn))"
      + " or (:view = 'DUPLICATES' and d.contentHash is not null and d.contentHash <> ''"
      + " and exists (select 1 from StagedDocument d2 where d2.contentHash = d.contentHash"
      + " and d2.id <> d.id and d2.deletedAt is null and d2.workspace = d.workspace))"
      + " or (:view = 'RECENT' and coalesce(d.uploadedAt, d.createdAt) >= :since)"
      + " or (:view = 'NEEDS_REVIEW' and d.id in (select jr.stagedDocument.id from ExtractionJob jr"
      + " where jr.needsReviewCount > 0 and jr.status.code = '" + ExtractionStore.JOB_COMPLETED + "'"
      + " and jr.id = (select max(jm.id) from ExtractionJob jm"
      + " where jm.stagedDocument.id = jr.stagedDocument.id))))"
      + " and (:useIds = false or d.id in :ids)"
      + " and coalesce(d.uploadedAt, d.createdAt) >= :from and coalesce(d.uploadedAt, d.createdAt) < :to";

  @Query(value = COLUMNS + FROM + ACCESS + FILTERS + " order by d.uploadedAt desc, d.id desc",
      countQuery = "select count(d)" + FROM + ACCESS + FILTERS)
  Page<Line> findPage(@Param("all") boolean all, @Param("login") String login,
      @Param("like") String like, @Param("type") String type, @Param("workspace") String workspace,
      @Param("role") String role, @Param("packageStatus") String packageStatus,
      @Param("view") String view, @Param("since") LocalDateTime since,
      @Param("useIds") boolean useIds, @Param("ids") Collection<Long> ids,
      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable page);

  /** Documents with the same content in the same workspace, newest first, that the caller may see. */
  @Query(COLUMNS + FROM + ACCESS + " and d.contentHash = :hash and d.id <> :id and w.code = :workspace"
      + " order by d.uploadedAt desc, d.id desc")
  List<Line> findDuplicates(@Param("hash") String hash, @Param("workspace") String workspace,
      @Param("id") Long id, @Param("all") boolean all, @Param("login") String login);

  @Query("select d2.contentHash as hash, w2.code as workspace, count(d2) as total"
      + " from StagedDocument d2 left join d2.workspace w2"
      + " where d2.contentHash in :hashes and d2.deletedAt is null group by d2.contentHash, w2.code")
  List<DuplicateCountLine> countByHash(@Param("hashes") Collection<String> hashes);

  /** The documents of a set of ids that the caller may see (used for AI search hits). */
  @Query(COLUMNS + FROM + ACCESS + " and d.id in :ids")
  List<Line> findVisibleByIds(@Param("ids") Collection<Long> ids, @Param("all") boolean all,
      @Param("login") String login);

  @Query(COLUMNS + FROM + ACCESS + " and d.id = :id")
  List<Line> findVisible(@Param("id") Long id, @Param("all") boolean all,
      @Param("login") String login);

  @Query(COLUMNS + FROM + ACCESS + " and r.id = :recordId and d.id <> :id"
      + " order by d.uploadedAt desc, d.id desc")
  List<Line> findRelated(@Param("recordId") Long recordId, @Param("id") Long id,
      @Param("all") boolean all, @Param("login") String login, Pageable page);

  @Query("select pd.stagedDocument.id as documentId, p.id as packageId, p.packageCode as packageCode,"
      + " ps.code as statusCode, ps.label as statusLabel, p.assigneeId as assigneeId,"
      + " dr.label as roleLabel, pd.createdAt as addedAt, tr.recordCode as recordCode"
      + " from PackageDocument pd join pd.contractPackage p left join p.status ps"
      + " left join pd.documentRole dr left join p.targetRecord tr"
      + " where pd.stagedDocument.id in :ids order by p.id desc")
  List<PackageLine> findPackages(@Param("ids") Collection<Long> ids);

  @Query("select j.id as id, j.stagedDocument.id as documentId, js.code as statusCode,"
      + " j.ocrConfidencePct as ocrPct, j.needsReviewCount as needsReview,"
      + " j.completedAt as completedAt, t.name as templateName"
      + " from ExtractionJob j left join j.status js left join j.template t"
      + " where j.stagedDocument.id in :ids order by j.id")
  List<JobLine> findJobs(@Param("ids") Collection<Long> ids);

  @Query("select fr.job.id as jobId, fr.id as id, tf.fieldKey as fieldKey, tf.label as label,"
      + " tf.isCritical as critical, dt.code as dataType, fr.extractedValue as extractedValue,"
      + " fr.correctedValue as correctedValue, fr.verifiedFlag as verified,"
      + " fr.needsReviewFlag as needsReview, fr.fieldStatus as fieldStatus, fr.quote as quote,"
      + " fr.pageNo as pageNo, fr.confidenceScore as confidence"
      + " from ExtractionFieldResult fr join fr.templateField tf left join tf.dataType dt"
      + " where fr.job.id in :jobIds and (:onlyCritical = false or tf.isCritical = true)"
      + " order by fr.job.id, tf.displayOrder, fr.id")
  List<FieldLine> findFields(@Param("jobIds") Collection<Long> jobIds,
      @Param("onlyCritical") boolean onlyCritical);

  @Query("select t.sourceFieldResultId from ContractTerm t where t.sourceFieldResultId in :ids")
  List<Long> findAppliedResultIds(@Param("ids") Collection<Long> ids);

  interface Line {

    Long getId();

    Long getFileUploadId();

    String getContractType();

    String getWorkspace();

    Long getRecordId();

    String getRecordCode();

    String getCounterparty();

    String getUploadedBy();

    LocalDateTime getUploadedAt();

    String getContentHash();
  }

  interface DuplicateCountLine {

    String getHash();

    String getWorkspace();

    Long getTotal();
  }

  interface PackageLine {

    Long getDocumentId();

    Long getPackageId();

    String getPackageCode();

    String getStatusCode();

    String getStatusLabel();

    String getAssigneeId();

    String getRoleLabel();

    LocalDateTime getAddedAt();

    String getRecordCode();
  }

  interface JobLine {

    Long getId();

    Long getDocumentId();

    String getStatusCode();

    BigDecimal getOcrPct();

    Integer getNeedsReview();

    LocalDateTime getCompletedAt();

    String getTemplateName();
  }

  interface FieldLine {

    Long getJobId();

    Long getId();

    String getFieldKey();

    String getLabel();

    Boolean getCritical();

    String getDataType();

    String getExtractedValue();

    String getCorrectedValue();

    Boolean getVerified();

    Boolean getNeedsReview();

    String getFieldStatus();

    String getQuote();

    Integer getPageNo();

    BigDecimal getConfidence();
  }
}
