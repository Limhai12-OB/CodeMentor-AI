package com.codementor.codeintel;

import com.codementor.codeintel.CodeModel.FileAnalysis;
import com.codementor.codeintel.CodeModel.SourceFile;
import java.util.Set;

/** A parser for one or more languages (REPOSITORY_PROCESSING.md §4.1). Pure and thread-safe. */
public interface LanguageAnalyzer {

  Set<String> languages();

  /** Bump whenever the output changes: it keys the analysis cache. */
  String version();

  /** Must not throw for bad syntax: return what could be extracted plus diagnostics. */
  FileAnalysis analyze(SourceFile file);
}
