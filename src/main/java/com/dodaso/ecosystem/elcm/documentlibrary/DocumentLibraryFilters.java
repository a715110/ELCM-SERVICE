package com.dodaso.ecosystem.elcm.documentlibrary;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** ADDED 2026-11-30 - the choices of the filter drop-downs. */
@Getter
@Setter
@NoArgsConstructor
public class DocumentLibraryFilters {

  private List<Option> types = new ArrayList<>();
  private List<Option> workspaces = new ArrayList<>();
  private List<Option> roles = new ArrayList<>();
  private List<Option> packageStatuses = new ArrayList<>();
  /** Fields that have values read from documents, for the field filter. */
  private List<FieldOption> fields = new ArrayList<>();

  @Getter
  @Setter
  @NoArgsConstructor
  public static class FieldOption {

    private String key;
    private String label;
    /** STRING, NUMBER, DATE or BOOLEAN. */
    private String dataType;
    private boolean critical;
  }

  @Getter
  @Setter
  @NoArgsConstructor
  public static class Option {

    private String code;
    private String label;

    public Option(final String code, final String label) {
      this.code = code;
      this.label = label;
    }
  }
}
