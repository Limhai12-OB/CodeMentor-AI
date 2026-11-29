package com.codementor.codeintel;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** The analyzer output model (REPOSITORY_PROCESSING.md §4.1). Pure value objects. */
public final class CodeModel {

  private CodeModel() {}

  /** Input: a file's normalised path, language and decoded (masked) text. */
  public record SourceFile(String path, String language, String text) {}

  /**
   * One declared symbol. {@code localId}/{@code parentLocalId} link symbols within the file. {@code
   * declaredType} is a field's type or a method's return type as written; {@code paramTypes} are
   * the declared parameter types.
   */
  public record SymbolDecl(
      int localId,
      @Nullable Integer parentLocalId,
      String kind,
      String name,
      String qualifiedName,
      @Nullable String signature,
      int startLine,
      int endLine,
      List<String> modifiers,
      List<AnnotationDecl> annotations,
      List<String> roles,
      @Nullable String doc,
      boolean exported,
      boolean synthetic,
      @Nullable String declaredType,
      List<String> paramTypes,
      @Nullable Integer loc,
      @Nullable Integer complexity) {}

  public record AnnotationDecl(String name, Map<String, Object> values, int line) {}

  /** {@code kind}: SINGLE, ON_DEMAND, STATIC, STATIC_ON_DEMAND (Java). */
  public record ImportDecl(String specifier, String kind, int line) {}

  /**
   * An unresolved relationship candidate. {@code target} is the type or method name as written;
   * {@code scope} the call receiver text; {@code hints} carry facts the analyzer knows locally
   * (e.g. {@code receiverType}, {@code typeArgs}).
   */
  public record ReferenceDecl(
      int fromLocalId,
      String kind,
      String target,
      @Nullable String scope,
      @Nullable Integer arity,
      int line,
      Map<String, String> hints) {}

  /**
   * A framework route found syntactically. {@code path} is {@code <dynamic>} if not literal. {@code
   * handlerName} is the handler as written when it isn't a symbol of this file (an imported
   * function, {@code controller.list}, a mounted router); the resolver resolves it.
   */
  public record RouteDecl(
      String framework,
      @Nullable String httpMethod,
      String path,
      @Nullable Integer handlerLocalId,
      int line,
      @Nullable String handlerName) {

    public RouteDecl(
        String framework,
        @Nullable String httpMethod,
        String path,
        @Nullable Integer handlerLocalId,
        int line) {
      this(framework, httpMethod, path, handlerLocalId, line, null);
    }
  }

  public record Diagnostic(String severity, String code, String message, @Nullable Integer line) {}

  /** Everything extracted from one file. Must be deterministic for identical input. */
  public record FileAnalysis(
      List<SymbolDecl> symbols,
      List<ImportDecl> imports,
      List<ReferenceDecl> references,
      List<RouteDecl> routes,
      List<Diagnostic> diagnostics,
      Map<String, String> fileFacts,
      String parseStatus) {

    public static FileAnalysis failed(String status, Diagnostic diagnostic) {
      return new FileAnalysis(
          List.of(), List.of(), List.of(), List.of(), List.of(diagnostic), Map.of(), status);
    }
  }
}
