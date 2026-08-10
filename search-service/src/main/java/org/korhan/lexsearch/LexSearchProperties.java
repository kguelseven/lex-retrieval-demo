package org.korhan.lexsearch;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("lexsearch")
public record LexSearchProperties(String corpusPath, String goldsetPath, Embedding embedding, Search search) {

    public record Embedding(String modelUri, String tokenizerUri) {
    }

    public record Search(int defaultTopK, int rrfK, double keywordWeight) {
    }
}
