package com.codementor.codeintel.internal;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.treesitter.TSInputEncoding;
import org.treesitter.TSLanguage;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSReader;
import org.treesitter.TSTree;
import org.treesitter.TSTreeCursor;
import org.treesitter.TreeSitterJavascript;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

/**
 * The only class that touches the Tree-sitter JNI binding (spike condition 2,
 * docs/spikes/TREE_SITTER_SPIKE.md). It parses with a deadline enforced by the native progress
 * callback (condition 3: thread interruption can't stop native code), copies the result into an
 * immutable {@link SyntaxNode} tree and closes the native tree before returning, so native memory
 * never outlives a call. Parsers aren't thread-safe: one per thread and dialect.
 */
final class TreeSitterParser {

  enum Dialect {
    JAVASCRIPT,
    TYPESCRIPT,
    TSX
  }

  /** An immutable syntax node. Lines are 1-based; bytes index the UTF-8 source. */
  record SyntaxNode(
      String type,
      @Nullable String field,
      boolean isNamed,
      boolean error,
      int startByte,
      int endByte,
      int startLine,
      int endLine,
      List<SyntaxNode> children) {

    @Nullable SyntaxNode child(String fieldName) {
      for (SyntaxNode c : children) if (fieldName.equals(c.field)) return c;
      return null;
    }

    List<SyntaxNode> children(String fieldName) {
      List<SyntaxNode> out = new ArrayList<>();
      for (SyntaxNode c : children) if (fieldName.equals(c.field)) out.add(c);
      return out;
    }

    List<SyntaxNode> named() {
      List<SyntaxNode> out = new ArrayList<>();
      for (SyntaxNode c : children) if (c.isNamed) out.add(c);
      return out;
    }

    @Nullable SyntaxNode firstOfType(String t) {
      for (SyntaxNode c : children) if (c.type.equals(t)) return c;
      return null;
    }
  }

  /** A parse result: the copied tree and the source bytes its offsets refer to. */
  record Parsed(SyntaxNode root, byte[] bytes, boolean hasError) {
    String text(SyntaxNode n) {
      return new String(bytes, n.startByte(), n.endByte() - n.startByte(), StandardCharsets.UTF_8);
    }
  }

  private static final Map<Dialect, TSLanguage> LANGUAGES = new EnumMap<>(Dialect.class);

  static {
    LANGUAGES.put(Dialect.JAVASCRIPT, new TreeSitterJavascript());
    LANGUAGES.put(Dialect.TYPESCRIPT, new TreeSitterTypescript());
    LANGUAGES.put(Dialect.TSX, new TreeSitterTsx());
  }

  private static final ThreadLocal<Map<Dialect, TSParser>> PARSERS =
      ThreadLocal.withInitial(() -> new EnumMap<>(Dialect.class));

  private TreeSitterParser() {}

  /** Parses {@code text}; returns null if {@code deadlineNanos} (System.nanoTime) passed first. */
  static @Nullable Parsed parse(Dialect dialect, String text, long deadlineNanos) {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    TSParser parser =
        PARSERS
            .get()
            .computeIfAbsent(
                dialect,
                d -> {
                  TSParser p = new TSParser();
                  if (!p.setLanguage(LANGUAGES.get(d)))
                    throw new IllegalStateException("Incompatible Tree-sitter grammar for " + d);
                  return p;
                });
    // The byte[] passed to the binding is the reader's scratch buffer (a null reader crashes the
    // JVM).
    byte[] buffer = new byte[64 * 1024];
    TSReader reader =
        (buf, offset, point) -> {
          if (offset >= bytes.length) return 0;
          int n = Math.min(buf.length, bytes.length - offset);
          System.arraycopy(bytes, offset, buf, 0, n);
          return n;
        };
    TSTree tree =
        parser.parseWithOptions(
            buffer,
            null,
            reader,
            TSInputEncoding.TSInputEncodingUTF8,
            state -> System.nanoTime() > deadlineNanos);
    if (tree == null) {
      parser.reset();
      return null;
    }
    try (tree) {
      TSNode root = tree.getRootNode();
      return new Parsed(copy(root), bytes, root.hasError());
    }
  }

  /** Iterative copy (no recursion: deeply nested code can't overflow the stack). */
  private static SyntaxNode copy(TSNode root) {
    record Frame(TSNode node, @Nullable String field, List<SyntaxNode> children) {}
    try (TSTreeCursor cursor = new TSTreeCursor(root)) {
      Deque<Frame> stack = new ArrayDeque<>();
      stack.push(new Frame(root, null, new ArrayList<>()));
      SyntaxNode result = null;
      boolean descend = true;
      while (true) {
        if (descend && cursor.gotoFirstChild()) {
          stack.push(new Frame(cursor.currentNode(), cursor.currentFieldName(), new ArrayList<>()));
          continue;
        }
        // Current node is complete: build it, attach to its parent, then move to a sibling or up.
        Frame done = stack.pop();
        SyntaxNode built = build(done.node(), done.field(), done.children());
        if (stack.isEmpty()) {
          result = built;
          break;
        }
        stack.peek().children().add(built);
        if (cursor.gotoNextSibling()) {
          stack.push(new Frame(cursor.currentNode(), cursor.currentFieldName(), new ArrayList<>()));
          descend = true;
        } else {
          cursor.gotoParent();
          descend = false;
        }
      }
      return result;
    }
  }

  private static SyntaxNode build(TSNode n, @Nullable String field, List<SyntaxNode> children) {
    return new SyntaxNode(
        n.getType(),
        field,
        n.isNamed(),
        n.isError() || n.isMissing(),
        n.getStartByte(),
        n.getEndByte(),
        n.getStartPoint().getRow() + 1,
        n.getEndPoint().getRow() + 1,
        List.copyOf(children));
  }
}
