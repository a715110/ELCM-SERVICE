package com.dodaso.ecosystem.elcm.documentlibrary;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** ADDED 2026-11-30 - one page of the Documents library, same shape as the package list page. */
@Getter
@Setter
@NoArgsConstructor
public class DocumentLibraryPage {

  private List<DocumentLibraryItem> items = new ArrayList<>();
  private Integer total;
  private Integer nextOffset;
  private boolean canSeeAll;
}
