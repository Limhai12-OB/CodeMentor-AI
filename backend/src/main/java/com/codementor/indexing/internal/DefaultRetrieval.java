package com.codementor.indexing.internal;

import com.codementor.indexing.Retrieval;
import com.codementor.indexing.internal.SearchWeb.SearchRequest;
import com.codementor.indexing.internal.SearchWeb.SearchResponse;
import com.codementor.indexing.internal.SearchWeb.SearchResult;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class DefaultRetrieval implements Retrieval {

  private final SearchService search;

  DefaultRetrieval(SearchService search) {
    this.search = search;
  }

  @Override
  public Result retrieve(UUID projectId, String query, int limit) {
    String q = query.length() > 500 ? query.substring(0, 500) : query;
    SearchResponse r =
        search.search(
            projectId, new SearchRequest(q, "HYBRID", null, 0, Math.max(1, Math.min(limit, 40))));
    List<Chunk> chunks =
        r.items().stream()
            .map(i ->
                new Chunk(
                    i.chunkId(),
                    i.fileId(),
                    i.path(),
                    i.startLine(),
                    i.endLine(),
                    i.symbol() == null ? null : i.symbol().id(),
                    i.symbol() == null ? null : i.symbol().name(),
                    i.score(),
                    i.matchType()))
            .toList();
    return new Result(chunks, strength(r.items(), r.effectiveMode()), r.effectiveMode());
  }

  /**
   * RAG §5.5 (initial rule, calibrated in P6-17): exact symbol or both-ways hits in the top 3 are
   * STRONG; keyword and semantic agreement across the top 3 (or keyword hits when only keyword
   * search is possible) is MODERATE; hits of only one kind are WEAK; no hits is NONE.
   */
  static String strength(List<SearchResult> items, String effectiveMode) {
    if (items.isEmpty()) return "NONE";
    List<String> top = items.stream().limit(3).map(SearchResult::matchType).toList();
    if (top.contains("SYMBOL") || top.contains("BOTH")) return "STRONG";
    if (top.contains("KEYWORD") && top.contains("SEMANTIC")) return "MODERATE";
    if (effectiveMode.equals("KEYWORD_ONLY") && top.contains("KEYWORD")) return "MODERATE";
    return "WEAK";
  }
}
