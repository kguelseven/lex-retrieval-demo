package org.korhan.lexsearch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.korhan.lexsearch.eval.GoldsetService;
import org.korhan.lexsearch.search.SearchDtos.SearchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The only test in this project, a smoke detector for the whole chain: parse XML, embed,
 * write to Postgres, query both retrieval paths, fuse, serve as JSON. Everything beyond
 * that is checked by hand and through eval/run_eval.py.
 *
 * Needs the model weights from `./scripts/fetch-model.sh`. Without them the test is
 * skipped rather than measuring something meaningless against a dummy model.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "lexsearch.corpus-path=src/test/resources/fedlex")
@EnabledIf("modelPresent")
class SearchIntegrationTest {

    private static final Path MODEL_DIR = Path.of("..", "models");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"))
        .withCopyFileToContainer(MountableFile.forHostPath("../db/init.sql"),
                "/docker-entrypoint-initdb.d/init.sql");

    static boolean modelPresent() {
        return Files.exists(MODEL_DIR.resolve("model.onnx")) && Files.exists(MODEL_DIR.resolve("tokenizer.json"));
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort
    private int port;

    private RestClient rest;

    @BeforeEach
    void restClient() {
        this.rest = RestClient.create("http://localhost:" + this.port);
    }

    private <T> T get(Class<T> type, String uri, Object... variables) {
        return this.rest.get().uri(uri, variables).retrieve().body(type);
    }

    @Test
    void durchstich() {
        // Ingest ran at startup. abs_4 and abs_4bis have to be two labels, not one:
        // were they one, the ingest would have overwritten one paragraph with the other.
        List<String> labels = List.of(get(String[].class, "/api/labels"));
        assertThat(labels).containsExactlyInAnyOrder("235.1/art_24/abs_1", "235.1/art_24/abs_4",
                "235.1/art_24/abs_4bis", "235.1/art_31/abs_2", "235.1/art_32/abs_2", "235.1/art_32_a/abs_1",
                "235.1/annex_1/lvl_u1");

        // A layperson question, without a single term from the statute.
        SearchResponse response = get(SearchResponse.class, "/api/search?q={q}&mode=all&k=5", "Darf mein Chef meine E-Mails lesen?");

        assertThat(response.modes()).containsKeys("bm25", "dense", "hybrid");
        assertThat(response.modes().get("dense").hits()).isNotEmpty();
        assertThat(response.modes().get("hybrid").hits()).isNotEmpty();

        // The semantic column finds the employer article although the question contains
        // neither of its key words.
        assertThat(response.modes().get("dense").hits().get(0).label()).isEqualTo("235.1/art_31/abs_2");

        // Metadata needed to render a result is complete.
        var top = response.modes().get("dense").hits().get(0);
        assertThat(top.articleNo()).isEqualTo("31");
        assertThat(top.paragraphNo()).isEqualTo("2");
        assertThat(top.eliUrl()).isEqualTo("https://www.fedlex.admin.ch/eli/cc/2022/491/de#art_31");
        assertThat(top.heading()).contains("Rechtfertigungsgruende");
        // The whole paragraph for the hover card, not just the highlighted fragment.
        assertThat(top.text()).contains("nur bearbeiten, soweit sie deren Eignung");

        // Footnotes do not belong in the index, not even those inside an article number.
        assertThat(get(SearchResponse.class, "/api/search?q={q}&mode=bm25", "Fussnote")
            .modes()
            .get("bm25")
            .hits()).isEmpty();
        assertThat(get(SearchResponse.class, "/api/search?q={q}&mode=bm25", "eingefuegt")
            .modes()
            .get("bm25")
            .hits()).isEmpty();

        // The number of a later inserted article stays readable.
        var eingefuegt = get(SearchResponse.class, "/api/search?q={q}&mode=bm25&k=5", "Herkunft der Daten")
            .modes()
            .get("bm25")
            .hits()
            .get(0);
        assertThat(eingefuegt.label()).isEqualTo("235.1/art_32_a/abs_1");
        assertThat(eingefuegt.articleNo()).isEqualTo("32a");

        // Hybrid records where a hit came from, otherwise the fusion is a black box.
        assertThat(response.modes().get("hybrid").hits())
            .anyMatch(hit -> hit.fromDenseRank() != null || hit.fromKeywordRank() != null);

        // The goldsets reach the frontend, which needs them to mark expected answers.
        // Loaded from data/, so this sees the real questions, not the test corpus.
        GoldsetService.Entry[] goldset = get(GoldsetService.Entry[].class, "/api/goldset");
        assertThat(goldset).isNotEmpty();
        assertThat(goldset[0].query()).isNotBlank();
        assertThat(goldset[0].relevant()).isNotEmpty();
    }

    @Test
    void keywordUndSemantikSindNichtDasselbe() {
        // An exact legal term, the case the lexical column is meant to win.
        SearchResponse response = get(SearchResponse.class, "/api/search?q={q}&mode=all&k=5", "Verletzung der Datensicherheit");

        List<String> keyword = response.modes().get("bm25").hits().stream().map(hit -> hit.label()).toList();
        List<String> dense = response.modes().get("dense").hits().stream().map(hit -> hit.label()).toList();

        assertThat(keyword).isNotEmpty();
        // Pinned to the article, not the paragraph: which paragraph of an article ranks
        // first is up to the ranking formula, and belongs in eval/run_eval.py rather than
        // in a smoke test.
        assertThat(keyword.get(0)).startsWith("235.1/art_24/");
        // Identical rankings would mean one of the two searches is not working, which
        // would make the whole side by side view pointless.
        assertThat(dense).isNotEqualTo(keyword);
    }

    @Test
    void statistikBeschreibtDenKorpus() {
        Map<?, ?> stats = get(Map.class, "/api/stats");
        assertThat(stats.get("chunks")).isEqualTo(7);
        assertThat(stats.get("laws")).isEqualTo(List.of("235.1"));
    }
}
