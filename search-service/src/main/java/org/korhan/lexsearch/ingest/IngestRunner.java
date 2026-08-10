package org.korhan.lexsearch.ingest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.korhan.lexsearch.LexSearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Ingest runs on startup when the table is empty. No separate command, no database dump
 * in the repository: cloning and starting is enough.
 */
@Component
public class IngestRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestRunner.class);

    /** Small batches keep the padded ONNX tensors small and the progress log useful. */
    private static final int BATCH_SIZE = 32;

    private final AkomaNtosoParser parser;

    private final VectorStore vectorStore;

    private final JdbcClient jdbc;

    private final LexSearchProperties properties;

    public IngestRunner(AkomaNtosoParser parser, VectorStore vectorStore, JdbcClient jdbc,
            LexSearchProperties properties) {
        this.parser = parser;
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Long existing = this.jdbc.sql("SELECT count(*) FROM vector_store").query(Long.class).single();
        if (existing != null && existing > 0) {
            log.info("Ingest skipped, {} chunks already present", existing);
            return;
        }

        Path corpus = Path.of(this.properties.corpusPath());
        if (!Files.isDirectory(corpus)) {
            log.warn("Corpus directory {} is missing, nothing will be indexed", corpus.toAbsolutePath());
            return;
        }

        List<Path> files;
        try (Stream<Path> stream = Files.list(corpus)) {
            files = stream.filter(path -> path.toString().endsWith(".xml")).sorted().toList();
        }
        if (files.isEmpty()) {
            log.warn("No XML files in {}, nothing will be indexed", corpus.toAbsolutePath());
            return;
        }

        List<Chunk> chunks = new ArrayList<>();
        for (Path file : files) {
            chunks.addAll(this.parser.parse(file));
        }
        failOnDuplicateLabels(chunks);
        log.info("Parsed {} files into {} chunks, starting to embed", files.size(), chunks.size());

        long start = System.currentTimeMillis();
        for (int from = 0; from < chunks.size(); from += BATCH_SIZE) {
            List<Chunk> batch = chunks.subList(from, Math.min(from + BATCH_SIZE, chunks.size()));
            this.vectorStore.add(batch.stream().map(IngestRunner::toDocument).toList());
            log.info("embedded {}/{}", Math.min(from + BATCH_SIZE, chunks.size()), chunks.size());
        }
        log.info("Ingest done: {} chunks in {} ms", chunks.size(), System.currentTimeMillis() - start);
    }

    /**
     * The document id is derived from the label, so two chunks sharing a label would not
     * collide loudly: the upsert would simply overwrite the first one and the corpus would
     * be short a paragraph without anybody noticing. Better to refuse the ingest.
     */
    private static void failOnDuplicateLabels(List<Chunk> chunks) {
        List<String> duplicates = chunks.stream()
            .collect(Collectors.groupingBy(Chunk::label, Collectors.counting()))
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue() > 1)
            .map(Map.Entry::getKey)
            .sorted()
            .toList();
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException("Duplicate labels in the corpus, the ingest would silently "
                    + "overwrite chunks: " + duplicates);
        }
    }

    private static Document toDocument(Chunk chunk) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("label", chunk.label());
        metadata.put("sr", chunk.sr());
        metadata.put("articleNo", chunk.articleNo());
        metadata.put("paragraphNo", chunk.paragraphNo());
        metadata.put("heading", chunk.heading());
        metadata.put("eliUrl", chunk.eliUrl());
        metadata.values().removeIf(java.util.Objects::isNull);

        // Deterministic id derived from the label, so a re-run updates instead of duplicating.
        String id = UUID.nameUUIDFromBytes(chunk.label().getBytes(StandardCharsets.UTF_8)).toString();
        return new Document(id, chunk.indexedContent(), metadata);
    }
}
