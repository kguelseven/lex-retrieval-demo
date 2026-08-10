package org.korhan.lexsearch.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.korhan.lexsearch.LexSearchProperties;
import org.korhan.lexsearch.search.SearchDtos.Hit;
import org.korhan.lexsearch.search.SearchDtos.ModeResult;
import org.korhan.lexsearch.search.SearchDtos.SearchResponse;
import org.korhan.lexsearch.search.SearchDtos.Stats;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SearchService {

    /**
     * Both rankings are fused over a pool wider than the requested page, otherwise a hit
     * that sits just outside the top k of one ranking can never contribute.
     */
    private static final int CANDIDATE_FACTOR = 3;

    /** BM25 term frequency saturation. The value the literature settles on. */
    private static final double BM25_K1 = 1.2;

    /** BM25 length normalisation, 0 disables it, 1 applies it fully. */
    private static final double BM25_B = 0.75;

    private static final String HEADLINE_OPTIONS = "StartSel=<mark>, StopSel=</mark>, MaxFragments=2, "
            + "FragmentDelimiter= ... , MaxWords=40, MinWords=15";

    /**
     * websearch_to_tsquery combines every term with AND, so a single word missing from the
     * corpus empties the whole column. Relaxing the conjunction on the text form is the
     * short way to Lucene-like behaviour; phrases and negations pass through untouched.
     */
    private static final String OR_TSQUERY = "replace(websearch_to_tsquery('german', :q)::text, '&', '|')::tsquery";

    private final JdbcClient jdbc;

    private final VectorStore vectorStore;

    private final LexSearchProperties properties;

    public SearchService(JdbcClient jdbc, VectorStore vectorStore, LexSearchProperties properties) {
        this.jdbc = jdbc;
        this.vectorStore = vectorStore;
        this.properties = properties;
    }

    /**
     * Both rankings are fetched at most once, even for mode=all, where hybrid reuses what
     * the other two retrieved. The reported times therefore overlap on purpose: each answers
     * "what would this column cost on its own" and they do not add up to the wall clock.
     */
    public SearchResponse search(String query, String mode, Integer topK) {
        int k = topK != null && topK > 0 ? topK : this.properties.search().defaultTopK();
        boolean wantsHybrid = isRequested(mode, "hybrid");
        int pool = wantsHybrid ? k * CANDIDATE_FACTOR : k;

        Timed<List<Hit>> keyword = isRequested(mode, "bm25") || wantsHybrid ? measure(() -> keyword(query, pool))
                : null;
        Timed<List<Hit>> dense = isRequested(mode, "dense") || wantsHybrid ? measure(() -> dense(query, pool)) : null;

        Map<String, ModeResult> modes = new LinkedHashMap<>();
        if (isRequested(mode, "bm25")) {
            modes.put("bm25", new ModeResult("bm25", keyword.millis(), firstK(keyword.value(), k)));
        }
        if (isRequested(mode, "dense")) {
            modes.put("dense", new ModeResult("dense", dense.millis(), firstK(dense.value(), k)));
        }
        if (wantsHybrid) {
            Timed<List<Hit>> fused = measure(() -> fuse(keyword.value(), dense.value(), k));
            modes.put("hybrid",
                    new ModeResult("hybrid", keyword.millis() + dense.millis() + fused.millis(), fused.value()));
        }
        return new SearchResponse(query, k, modes);
    }

    public Stats stats() {
        long chunks = this.jdbc.sql("SELECT count(*) FROM vector_store").query(Long.class).single();
        List<String> laws = this.jdbc.sql("SELECT DISTINCT metadata ->> 'sr' AS sr FROM vector_store ORDER BY sr")
                .query(String.class)
                .list();
        return new Stats(chunks, laws);
    }

    /**
     * All labels in the corpus. The evaluation harness uses this to reject goldset entries
     * that point at nothing, so a typo never shows up as a bad retrieval score.
     */
    public List<String> labels() {
        return this.jdbc.sql("SELECT metadata ->> 'label' AS label FROM vector_store ORDER BY label")
                .query(String.class)
                .list();
    }

    // --- keyword -------------------------------------------------------------------

    /**
     * Postgres full text search ranked with BM25, computed by hand over the tsvector because
     * everything the formula needs is already stored there.
     * <p>
     * ts_rank_cd is the obvious alternative and loses on the missing length normalisation:
     * it only rewards term density. The German stemmer does not join infinitive and
     * participle of strong verbs, so a query for "anpassen" misses the statute's
     * "angepasst", and the few terms that do hit often sit in a long paragraph that pure
     * density ranks too low.
     * <p>
     * Only the ordering is computed here. Candidate selection stays on the GIN index with
     * the websearch query, so phrases, negations and the snippet keep Postgres semantics.
     * Average document length is recomputed per request, which does not scale but beats a
     * cached second source of truth that nobody invalidates on reingest.
     */
    List<Hit> keyword(String query, int k) {
        String sql = """
                WITH q AS (SELECT %s AS t),
                     candidate AS (
                         SELECT id, metadata, content, tsv
                         FROM vector_store, q
                         WHERE tsv @@ q.t
                     ),
                     token AS (
                         SELECT c.id, t.lexeme, cardinality(t.positions)::float AS tf
                         FROM candidate c, unnest(c.tsv) t
                     ),
                     doc_length AS (
                         SELECT id, sum(tf) AS len FROM token GROUP BY id
                     ),
                     corpus AS (
                         SELECT (SELECT count(*) FROM vector_store)::float AS docs,
                                (SELECT avg(len) FROM (
                                     SELECT sum(cardinality(t.positions))::float AS len
                                     FROM vector_store v, unnest(v.tsv) t
                                     GROUP BY v.id
                                 ) lengths) AS avg_length
                     ),
                     query_lexeme AS (
                         SELECT DISTINCT lexeme FROM unnest(to_tsvector('german', :q))
                     ),
                     doc_frequency AS (
                         SELECT t.lexeme, count(DISTINCT v.id)::float AS df
                         FROM vector_store v, unnest(v.tsv) t
                         JOIN query_lexeme USING (lexeme)
                         GROUP BY t.lexeme
                     ),
                     scored AS (
                         SELECT token.id,
                                sum(ln(1 + (corpus.docs - doc_frequency.df + 0.5)
                                           / (doc_frequency.df + 0.5))
                                    * (token.tf * (%s + 1))
                                    / (token.tf + %s * (1 - %s + %s * doc_length.len
                                                                    / corpus.avg_length))) AS score
                         FROM token
                         JOIN doc_frequency USING (lexeme)
                         JOIN doc_length ON doc_length.id = token.id
                         CROSS JOIN corpus
                         GROUP BY token.id
                     )
                SELECT candidate.metadata ->> 'label'        AS label,
                       candidate.metadata ->> 'sr'           AS sr,
                       candidate.metadata ->> 'articleNo'    AS article_no,
                       candidate.metadata ->> 'paragraphNo'  AS paragraph_no,
                       candidate.metadata ->> 'heading'      AS heading,
                       candidate.metadata ->> 'eliUrl'       AS eli_url,
                       candidate.content                     AS text,
                       scored.score                          AS score,
                       ts_headline('german', candidate.content, q.t, :opts) AS snippet
                FROM candidate
                JOIN scored ON scored.id = candidate.id
                CROSS JOIN q
                ORDER BY score DESC, label
                LIMIT :k
                """.formatted(OR_TSQUERY, BM25_K1, BM25_K1, BM25_B, BM25_B);
        List<Hit> hits = this.jdbc.sql(sql)
                .param("q", query)
                .param("opts", HEADLINE_OPTIONS)
                .param("k", k)
                .query((rs, rowNum) -> new Hit(rs.getString("label"), rs.getString("sr"), rs.getString("article_no"),
                        rs.getString("paragraph_no"), rs.getString("heading"), rs.getString("snippet"),
                        rs.getString("text"), rs.getString("eli_url"), rs.getDouble("score"), rowNum + 1, null, null))
                .list();
        return hits;
    }

    // --- dense ---------------------------------------------------------------------

    List<Hit> dense(String query, int k) {
        var retriever = VectorStoreDocumentRetriever.builder()
                .vectorStore(this.vectorStore)
                .topK(k)
                .similarityThreshold(0.0)
                .build();

        List<Document> documents = retriever.retrieve(new Query(query));

        // Highlight with the same query even though nothing was matched lexically. A
        // semantic hit without a single marked word is the clearest evidence that this
        // column does something other than word matching.
        Map<String, String> snippets = headlines(documents.stream().map(d -> label(d)).toList(), query);

        List<Hit> hits = new ArrayList<>(documents.size());
        for (int i = 0; i < documents.size(); i++) {
            Document document = documents.get(i);
            String label = label(document);
            hits.add(new Hit(label, meta(document, "sr"), meta(document, "articleNo"), meta(document, "paragraphNo"),
                    meta(document, "heading"), snippets.getOrDefault(label, document.getText()), document.getText(),
                    meta(document, "eliUrl"), document.getScore() != null ? document.getScore() : 0.0, i + 1, null,
                    null));
        }
        return hits;
    }

    // --- hybrid --------------------------------------------------------------------

    /**
     * Reciprocal Rank Fusion over ranks only, never raw scores, so the two very different
     * score scales never have to be calibrated against each other.
     * <p>
     * Textbook RRF weighs both rankings equally at k=60, which is wrong here. At that k the
     * scores across a pool sit so close together that a document ranked last in both
     * rankings beats one ranked first in only one: agreement outranks quality, however bad
     * one of the rankings is. Both parameters were therefore swept against both goldsets,
     * requiring that hybrid never scores below the better single column in either. Many
     * combinations clear that bar, and the configured one sits in the middle of that field.
     * Larger keyword weights help the terminology set but cost the layperson set more.
     */
    List<Hit> fuse(List<Hit> keyword, List<Hit> dense, int k) {
        int rrfK = this.properties.search().rrfK();
        double keywordWeight = this.properties.search().keywordWeight();

        Map<String, Double> fused = new HashMap<>();
        Map<String, Integer> keywordRanks = new HashMap<>();
        Map<String, Integer> denseRanks = new HashMap<>();
        Map<String, Hit> byLabel = new LinkedHashMap<>();

        for (Hit hit : keyword) {
            keywordRanks.put(hit.label(), hit.rank());
            fused.merge(hit.label(), keywordWeight / (rrfK + hit.rank()), Double::sum);
            byLabel.putIfAbsent(hit.label(), hit);
        }
        for (Hit hit : dense) {
            denseRanks.put(hit.label(), hit.rank());
            fused.merge(hit.label(), 1.0 / (rrfK + hit.rank()), Double::sum);
            // A keyword hit already carries a highlighted snippet, prefer it.
            byLabel.putIfAbsent(hit.label(), hit);
        }

        List<String> ordered = fused.entrySet()
                .stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(k)
                .map(Map.Entry::getKey)
                .toList();

        List<Hit> hits = new ArrayList<>(ordered.size());
        for (int i = 0; i < ordered.size(); i++) {
            String label = ordered.get(i);
            hits.add(byLabel.get(label)
                    .withRank(i + 1, keywordRanks.get(label), denseRanks.get(label), fused.get(label)));
        }
        return hits;
    }

    // --- helpers -------------------------------------------------------------------

    private Map<String, String> headlines(List<String> labels, String query) {
        if (labels.isEmpty()) {
            return Map.of();
        }
        String sql = """
                WITH q AS (SELECT %s AS t)
                SELECT metadata ->> 'label' AS label,
                       ts_headline('german', content, q.t, :opts) AS snippet
                FROM vector_store, q
                WHERE metadata ->> 'label' = ANY (:labels)
                """.formatted(OR_TSQUERY);
        Map<String, String> result = new HashMap<>();
        this.jdbc.sql(sql)
                .param("q", query)
                .param("opts", HEADLINE_OPTIONS)
                .param("labels", labels.toArray(String[]::new))
                .query((rs, rowNum) -> result.put(rs.getString("label"), rs.getString("snippet")))
                .list();
        return result;
    }

    private static String label(Document document) {
        return meta(document, "label");
    }

    private static String meta(Document document, String key) {
        return Objects.toString(document.getMetadata().get(key), null);
    }

    private static boolean isRequested(String mode, String candidate) {
        return mode == null || mode.isBlank() || "all".equalsIgnoreCase(mode) || candidate.equalsIgnoreCase(mode);
    }

    /**
     * Ranks are assigned while building, so the first k of a wider pool keeps ranks 1..k.
     */
    private static List<Hit> firstK(List<Hit> hits, int k) {
        return hits.size() <= k ? hits : List.copyOf(hits.subList(0, k));
    }

    private record Timed<T>(T value, long millis) {
    }

    private static <T> Timed<T> measure(Supplier<T> supplier) {
        long start = System.nanoTime();
        T value = supplier.get();
        return new Timed<>(value, Math.round((System.nanoTime() - start) / 1_000_000.0));
    }
}
