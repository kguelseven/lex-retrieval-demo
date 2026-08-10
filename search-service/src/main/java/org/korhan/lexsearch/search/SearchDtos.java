package org.korhan.lexsearch.search;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

public final class SearchDtos {

    private SearchDtos() {
    }

    /**
     * snippet is the highlighted fragment, text the whole chunk. The frontend shows the
     * fragment in the list and the full paragraph on hover, so nobody has to leave the
     * comparison to find out what a hit actually says.
     * <p>
     * fromKeywordRank and fromDenseRank are only filled in hybrid mode. They are what
     * makes the fusion visible: a hit that keyword search ranked 14th and semantic search
     * ranked 2nd explains itself.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Hit(String label, String sr, String articleNo, String paragraphNo, String heading, String snippet,
            String text, String eliUrl, double score, int rank, Integer fromKeywordRank, Integer fromDenseRank) {

        public Hit withRank(int newRank, Integer keywordRank, Integer denseRank, double newScore) {
            return new Hit(this.label, this.sr, this.articleNo, this.paragraphNo, this.heading, this.snippet, this.text,
                    this.eliUrl, newScore, newRank, keywordRank, denseRank);
        }
    }

    public record ModeResult(String mode, long tookMs, List<Hit> hits) {
    }

    public record SearchResponse(String query, int topK, Map<String, ModeResult> modes) {
    }

    public record Stats(long chunks, List<String> laws) {
    }
}
