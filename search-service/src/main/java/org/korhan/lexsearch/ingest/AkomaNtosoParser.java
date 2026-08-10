package org.korhan.lexsearch.ingest;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Turns a Fedlex Akoma Ntoso file into one chunk per paragraph.
 *
 * Chunking follows the legal structure instead of a token window, so every hit can be
 * cited as "Art. 19 Abs. 2" and linked to the exact place on fedlex.admin.ch.
 *
 * The parser matches on local element names and ignores namespaces, because the Akoma
 * Ntoso namespace version is not something this demo should depend on.
 */
@Component
public class AkomaNtosoParser {

    private static final Logger log = LoggerFactory.getLogger(AkomaNtosoParser.class);

    /** Matches "235.1" in file names such as SR-235.1-de.xml or 235.1.xml. */
    private static final Pattern SR_IN_FILENAME = Pattern.compile("(\\d{3}(?:\\.\\d+)+)");

    /** Matches "5" in para_5 and "5_bis" in para_5_bis. */
    private static final Pattern PARAGRAPH_NUMBER = Pattern.compile("(\\d+(?:_[a-z]+)*)");

    private static final String ANNEX_PREFIX = "annex_";

    /** The "20250707" in /eli/cc/2022/491/20250707/de. */
    private static final Pattern DATE_STEP = Pattern.compile("/\\d{8}/");

    /** Footnotes and editorial remarks are noise for retrieval. */
    private static final List<String> SKIPPED = List.of("authorialNote", "note", "remark");

    public List<Chunk> parse(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var document = factory.newDocumentBuilder().parse(in);

            String sr = resolveSr(document.getDocumentElement(), file);
            String eliBase = resolveEliBase(document.getDocumentElement());

            List<Chunk> chunks = new ArrayList<>();
            for (Element article : elementsByLocalName(document.getDocumentElement(), "article")) {
                chunks.addAll(parseArticle(article, sr, eliBase));
            }
            int articleChunks = chunks.size();
            for (Element level : annexLevels(document.getDocumentElement())) {
                parseAnnexLevel(level, sr, eliBase).ifPresent(chunks::add);
            }
            log.info("{}: SR {}, {} articles, {} chunks, {} of them from annexes", file.getFileName(), sr,
                    elementsByLocalName(document.getDocumentElement(), "article").size(), chunks.size(),
                    chunks.size() - articleChunks);
            return chunks;
        }
        catch (Exception ex) {
            throw new IllegalStateException("Could not parse " + file, ex);
        }
    }

    private List<Chunk> parseArticle(Element article, String sr, String eliBase) {
        String articleEid = attribute(article, "eId").orElse(null);
        if (articleEid == null) {
            return List.of();
        }
        String articleNo = childText(article, "num");
        String articleHeading = childText(article, "heading");
        String heading = joinNonBlank(articleNo, articleHeading);
        String eliUrl = eliBase == null ? null : eliBase + "#" + articleEid;

        List<Element> paragraphs = elementsByLocalName(article, "paragraph");
        if (paragraphs.isEmpty()) {
            // Short articles carry their text directly, without numbered paragraphs.
            String text = textOf(article, "num", "heading");
            if (text.isBlank()) {
                return List.of();
            }
            return List.of(new Chunk(sr + "/" + articleEid, sr, cleanArticleNo(articleNo), null, heading, text, eliUrl));
        }

        // Measured and rejected: embedding the whole article alongside the paragraph, to
        // rescue paragraphs that open with a pronoun referring to the one before. It made
        // the semantic column measurably worse and still did not find them, because the
        // paragraphs of an article end up with near identical vectors. Do not retry in a
        // smaller dose.
        List<Chunk> chunks = new ArrayList<>();
        for (Element paragraph : paragraphs) {
            String text = textOf(paragraph, "num");
            if (text.isBlank()) {
                continue;
            }
            String absId = paragraphId(attribute(paragraph, "eId").orElse(null), chunks.size() + 1);
            chunks.add(new Chunk(sr + "/" + articleEid + "/" + absId, sr, cleanArticleNo(articleNo),
                    absId.replace("abs_", ""), heading, text, eliUrl));
        }
        return chunks;
    }

    /**
     * Fedlex writes paragraph eIds as art_19/para_2 or art_19__para_2 depending on the
     * export. Only the trailing part is interesting, and it is normalised to the German
     * "abs" so that the label reads like the citation.
     *
     * The letter suffix has to survive: art_24/para_5 and art_24/para_5_bis are two
     * different paragraphs, and dropping the "bis" would make them share a label and
     * silently overwrite each other during ingest. They become abs_5 and abs_5bis.
     */
    private String paragraphId(String eId, int fallbackNumber) {
        if (eId == null || eId.isBlank()) {
            return "abs_" + fallbackNumber;
        }
        String tail = eId.substring(Math.max(eId.lastIndexOf('/'), eId.lastIndexOf("__") + 1) + 1);
        Matcher matcher = PARAGRAPH_NUMBER.matcher(tail);
        return matcher.find() ? "abs_" + matcher.group(1).replace("_", "") : "abs_" + fallbackNumber;
    }

    /**
     * An annex is a document of its own, with a level instead of articles. Its text is one
     * unit and stays one chunk: the list of countries with adequate data protection only
     * means something as a whole.
     */
    private Optional<Chunk> parseAnnexLevel(Element level, String sr, String eliBase) {
        String eId = attribute(level, "eId").orElse(null);
        if (eId == null) {
            return Optional.empty();
        }
        String text = textOf(level, "heading");
        if (text.isBlank()) {
            return Optional.empty();
        }
        String annexId = eId.substring(0, indexOrEnd(eId, '/'));
        String annexNo = "Anhang " + annexId.substring(ANNEX_PREFIX.length());
        String heading = joinNonBlank(annexNo, childText(level, "heading"));
        String eliUrl = eliBase == null ? null : eliBase + "#" + annexId;
        return Optional.of(new Chunk(sr + "/" + eId, sr, annexNo, null, heading, text, eliUrl));
    }

    /** Levels directly below the body of an annex document, nested ones travel with them. */
    private static List<Element> annexLevels(Element root) {
        List<Element> levels = new ArrayList<>();
        for (Element doc : elementsByLocalName(root, "doc")) {
            for (Element body : elementsByLocalName(doc, "mainBody")) {
                for (Element level : childElements(body, "level")) {
                    if (attribute(level, "eId").orElse("").startsWith(ANNEX_PREFIX)) {
                        levels.add(level);
                    }
                }
            }
        }
        return levels;
    }

    /**
     * The ELI is not derivable from the SR number, so it is read from the Akoma Ntoso
     * metadata where Fedlex records it.
     *
     * The date step of the consolidated version is dropped on purpose: /eli/cc/2022/491/de
     * is the address of whatever is in force, while /eli/cc/2022/491/20250707/de freezes
     * the link to the state of the XML checked into this repository.
     */
    private String resolveEliBase(Element root) {
        for (String name : List.of("FRBRExpression", "FRBRWork")) {
            for (Element frbr : elementsByLocalName(root, name)) {
                for (Element uri : elementsByLocalName(frbr, "FRBRuri")) {
                    String value = attribute(uri, "value").orElse("");
                    if (value.contains("/eli/")) {
                        String path = value.substring(value.indexOf("/eli/"));
                        return "https://www.fedlex.admin.ch" + withoutDateStep(path);
                    }
                }
            }
        }
        log.warn("No ELI found in the meta block, deep links will stay empty");
        return null;
    }

    private static String withoutDateStep(String path) {
        return DATE_STEP.matcher(path).replaceFirst("/");
    }

    /**
     * SR number from the file name, because that is the one thing the corpus author
     * controls. The metadata is only consulted when the name carries no number.
     */
    private String resolveSr(Element root, Path file) {
        Matcher matcher = SR_IN_FILENAME.matcher(file.getFileName().toString());
        if (matcher.find()) {
            return matcher.group(1);
        }
        for (Element number : elementsByLocalName(root, "FRBRnumber")) {
            String value = attribute(number, "value").orElse("");
            if (!value.isBlank()) {
                return value;
            }
        }
        throw new IllegalStateException("No SR number in the file name " + file.getFileName()
                + " and no FRBRnumber in the document. Name the file like SR-235.1-de.xml.");
    }

    // --- small DOM helpers ---------------------------------------------------------

    private static List<Element> elementsByLocalName(Element root, String localName) {
        List<Element> found = new ArrayList<>();
        collect(root, localName, found);
        return found;
    }

    private static List<Element> childElements(Element parent, String localName) {
        List<Element> found = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE && localName.equals(child.getLocalName())) {
                found.add((Element) child);
            }
        }
        return found;
    }

    private static int indexOrEnd(String text, char marker) {
        int index = text.indexOf(marker);
        return index < 0 ? text.length() : index;
    }

    private static void collect(Node node, String localName, List<Element> found) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            if (localName.equals(child.getLocalName())) {
                found.add((Element) child);
            }
            collect(child, localName, found);
        }
    }

    private static Optional<String> attribute(Element element, String name) {
        String value = element.getAttribute(name);
        return value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    /**
     * Text of the first matching child, read as inline markup: Fedlex writes an article
     * number as "Art. <b>44</b><i>a</i>", so no separator may be inserted between the
     * children. Footnotes drop out here as well, because the amendment history of articles
     * such as art_44_a hangs inside their num.
     */
    private static String childText(Element element, String localName) {
        for (Element child : elementsByLocalName(element, localName)) {
            var text = new StringBuilder();
            appendText(child, List.of(), text, true, false);
            return normalise(text.toString());
        }
        return "";
    }

    /** Text of an element, minus footnotes and minus the given direct child elements. */
    private static String textOf(Element element, String... excludedLocalNames) {
        var text = new StringBuilder();
        appendText(element, List.of(excludedLocalNames), text, true, true);
        return normalise(text.toString());
    }

    private static void appendText(Node node, List<String> excluded, StringBuilder out, boolean root,
            boolean separate) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.TEXT_NODE) {
                out.append(child.getTextContent());
            }
            else if (child.getNodeType() == Node.ELEMENT_NODE) {
                String name = child.getLocalName();
                if (SKIPPED.contains(name) || (root && excluded.contains(name))) {
                    continue;
                }
                appendText(child, excluded, out, false, separate);
                if (separate) {
                    out.append(' ');
                }
            }
        }
    }

    private static String cleanArticleNo(String num) {
        return normalise(num).replaceFirst("^Art\\.?\\s*", "").trim();
    }

    private static String joinNonBlank(String... parts) {
        var joined = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                if (!joined.isEmpty()) {
                    joined.append(' ');
                }
                joined.append(part.trim());
            }
        }
        return joined.toString();
    }

    private static String normalise(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }
}
