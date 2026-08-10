package org.korhan.lexsearch.eval;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.korhan.lexsearch.LexSearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import jakarta.annotation.PostConstruct;

/**
 * Serves the evaluation goldsets to the frontend so it can mark which paragraphs a
 * question was supposed to return. The same files drive eval/run_eval.py, so the demo
 * and the measurement can never disagree about what counts as correct.
 * <p>
 * Read once at startup. A missing directory or an unreadable file costs the marking and
 * nothing else, because search itself does not depend on any of this.
 */
@Service
public class GoldsetService {

    private static final Logger log = LoggerFactory.getLogger(GoldsetService.class);

    /** One goldset question with the paragraphs it should return. */
    public record Entry(String id, String set, String query, List<Relevant> relevant) {
    }

    /** grade 2 answers the question directly, grade 1 is useful context. */
    public record Relevant(String label, int grade) {
    }

    private final LexSearchProperties properties;

    private List<Entry> entries = List.of();

    public GoldsetService(LexSearchProperties properties) {
        this.properties = properties;
    }

    public List<Entry> entries() {
        return this.entries;
    }

    @PostConstruct
    void load() {
        Path directory = Path.of(this.properties.goldsetPath());
        if (!Files.isDirectory(directory)) {
            log.warn("Goldset directory {} is missing, expected answers will not be marked",
                    directory.toAbsolutePath());
            return;
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream.filter(path -> path.getFileName().toString().matches("goldset.*\\.yaml"))
                .sorted()
                .toList();
        }
        catch (Exception ex) {
            log.warn("Cannot list {}, expected answers will not be marked", directory.toAbsolutePath(), ex);
            return;
        }

        List<Entry> collected = new ArrayList<>();
        for (Path file : files) {
            collected.addAll(parse(file));
        }
        collected.sort(Comparator.comparing(Entry::id));
        this.entries = List.copyOf(collected);
        log.info("Goldset loaded: {} questions from {} files", this.entries.size(), files.size());
    }

    /**
     * The set name comes from the file name, "goldset.yaml" being the layperson one. It
     * only labels the entry for the frontend and is never matched against.
     */
    private List<Entry> parse(Path file) {
        String name = file.getFileName().toString().replaceFirst("\\.yaml$", "");
        String set = name.equals("goldset") ? "laien" : name.replaceFirst("^goldset-", "");

        List<Entry> parsed = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file)) {
            List<Map<String, Object>> raw = new Yaml().load(in);
            if (raw == null) {
                return parsed;
            }
            for (Map<String, Object> entry : raw) {
                String id = String.valueOf(entry.get("id"));
                String query = String.valueOf(entry.get("query"));
                List<Relevant> relevant = new ArrayList<>();
                Object items = entry.get("relevant");
                if (items instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> map && map.get("label") != null) {
                            Object grade = map.get("grade");
                            relevant.add(new Relevant(String.valueOf(map.get("label")),
                                    grade instanceof Number number ? number.intValue() : 1));
                        }
                    }
                }
                parsed.add(new Entry(id, set, query, List.copyOf(relevant)));
            }
        }
        catch (Exception ex) {
            log.warn("Cannot read goldset {}, skipping it", file.getFileName(), ex);
            return List.of();
        }
        return parsed;
    }
}
