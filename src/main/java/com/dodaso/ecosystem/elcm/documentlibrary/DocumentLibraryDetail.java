package com.dodaso.ecosystem.elcm.documentlibrary;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** ADDED 2026-11-30 - one document with all its key data and the other documents on its record. */
@Getter
@Setter
@NoArgsConstructor
public class DocumentLibraryDetail {

  private DocumentLibraryItem document;
  private List<DocumentLibraryItem> related = new ArrayList<>();
  /** Same content, same workspace: possible duplicates. */
  private List<DocumentLibraryItem> duplicates = new ArrayList<>();
}
