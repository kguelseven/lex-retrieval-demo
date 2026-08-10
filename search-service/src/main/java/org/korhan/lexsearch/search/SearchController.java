package org.korhan.lexsearch.search;

import java.util.List;

import org.korhan.lexsearch.eval.GoldsetService;
import org.korhan.lexsearch.search.SearchDtos.SearchResponse;
import org.korhan.lexsearch.search.SearchDtos.Stats;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService searchService;

    private final GoldsetService goldsetService;

    public SearchController(SearchService searchService, GoldsetService goldsetService) {
        this.searchService = searchService;
        this.goldsetService = goldsetService;
    }

    /**
     * mode=all returns all three rankings in one round trip, which is what the side by
     * side view needs. The single modes exist for the evaluation harness and for curl.
     */
    @GetMapping("/search")
    public SearchResponse search(@RequestParam String q,
            @RequestParam(defaultValue = "all") String mode,
            @RequestParam(required = false) Integer k) {
        return this.searchService.search(q, mode, k);
    }

    @GetMapping("/stats")
    public Stats stats() {
        return this.searchService.stats();
    }

    @GetMapping("/labels")
    public List<String> labels() {
        return this.searchService.labels();
    }

    /**
     * The whole goldset in one call. It is a few kilobytes, so the frontend fetches it
     * once at startup and uses it both for the example buttons and for marking expected
     * answers, instead of asking again on every search.
     */
    @GetMapping("/goldset")
    public List<GoldsetService.Entry> goldset() {
        return this.goldsetService.entries();
    }
}
