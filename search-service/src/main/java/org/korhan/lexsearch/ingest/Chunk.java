package org.korhan.lexsearch.ingest;

/**
 * One retrievable unit: normally a single paragraph of a single article.
 *
 * The label is the language neutral identity, for example 235.1/art_19/abs_2. It is what
 * the evaluation goldset refers to and what a future French or Italian corpus would share
 * with this one.
 */
public record Chunk(String label, String sr, String articleNo, String paragraphNo, String heading, String text,
        String eliUrl) {

    /**
     * What actually gets embedded and indexed. The heading travels with the
     * paragraph, because a paragraph like "Sie ist innert 30 Tagen zu erstatten" says
     * nothing on its own.
     */
    public String indexedContent() {
        return this.heading == null || this.heading.isBlank() ? this.text : this.heading + "\n" + this.text;
    }
}
