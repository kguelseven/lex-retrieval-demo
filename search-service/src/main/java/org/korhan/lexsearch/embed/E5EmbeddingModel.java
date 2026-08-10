package org.korhan.lexsearch.embed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.core.io.Resource;

/**
 * multilingual-e5-base as ONNX, running inside the JVM.
 *
 * Two things about e5 decide whether this works at all. First, it was trained with
 * asymmetric prefixes: a question is embedded as "query: ...", an indexed text as
 * "passage: ...". Second, the sentence vector is the attention masked mean over the token
 * vectors, not the CLS token.
 *
 * The prefix split follows the call path rather than a flag: whatever arrives as a plain
 * String is a user query, whatever arrives as a Document is corpus text. PgVectorStore
 * uses exactly that convention, so nothing has to be threaded through.
 */
public class E5EmbeddingModel implements EmbeddingModel, AutoCloseable {

    private static final String QUERY_PREFIX = "query: ";

    private static final String PASSAGE_PREFIX = "passage: ";

    private static final String OUTPUT_NAME = "last_hidden_state";

    private final HuggingFaceTokenizer tokenizer;

    private final OrtEnvironment environment;

    private final OrtSession session;

    private final Set<String> inputNames;

    private final int dimensions;

    public E5EmbeddingModel(Resource modelResource, Resource tokenizerResource) throws Exception {
        this.tokenizer = HuggingFaceTokenizer.newInstance(tokenizerResource.getInputStream(),
                Map.of("padding", "true", "truncation", "true", "maxLength", "512"));
        this.environment = OrtEnvironment.getEnvironment();
        try (var options = new OrtSession.SessionOptions()) {
            this.session = createSession(modelResource, options);
        }
        this.inputNames = this.session.getInputNames();
        if (!this.session.getOutputNames().contains(OUTPUT_NAME)) {
            throw new IllegalStateException(
                    "Model does not expose " + OUTPUT_NAME + ", found " + this.session.getOutputNames());
        }
        this.dimensions = encode(List.of("dimension probe")).get(0).length;
    }

    /**
     * The weights are handed to ONNX Runtime as a path, so they never enter the JVM heap.
     * Passing the bytes instead is the shorter call and does not survive this model: the
     * 1.1 GB of e5-base need one contiguous array plus the copy that reading it builds on
     * the way, which blows the default container heap long before inference starts.
     * <p>
     * The byte route stays for resources without a file, such as a model on the classpath.
     */
    private OrtSession createSession(Resource modelResource, OrtSession.SessionOptions options) throws Exception {
        if (modelResource.isFile()) {
            return this.environment.createSession(modelResource.getFile().getAbsolutePath(), options);
        }
        return this.environment.createSession(modelResource.getContentAsByteArray(), options);
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        // Reached from the default batch methods below, whose texts carry a prefix already.
        var index = new AtomicInteger(0);
        List<Embedding> embeddings = encode(request.getInstructions()).stream()
            .map(vector -> new Embedding(vector, index.getAndIncrement()))
            .toList();
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return encode(texts.stream().map(text -> QUERY_PREFIX + text).toList());
    }

    @Override
    public float[] embed(Document document) {
        return encode(List.of(getEmbeddingContent(document))).get(0);
    }

    @Override
    public String getEmbeddingContent(Document document) {
        return PASSAGE_PREFIX + document.getText();
    }

    @Override
    public int dimensions() {
        return this.dimensions;
    }

    @Override
    public void close() throws OrtException {
        this.session.close();
        this.tokenizer.close();
    }

    private List<float[]> encode(List<String> texts) {
        Encoding[] encodings = this.tokenizer.batchEncode(texts);
        long[][] ids = new long[encodings.length][];
        long[][] mask = new long[encodings.length][];
        long[][] tokenTypes = new long[encodings.length][];
        for (int i = 0; i < encodings.length; i++) {
            ids[i] = encodings[i].getIds();
            mask[i] = encodings[i].getAttentionMask();
            tokenTypes[i] = encodings[i].getTypeIds();
        }

        try (OnnxTensor idsTensor = OnnxTensor.createTensor(this.environment, ids);
                OnnxTensor maskTensor = OnnxTensor.createTensor(this.environment, mask);
                OnnxTensor typeTensor = OnnxTensor.createTensor(this.environment, tokenTypes)) {

            // XLM-RoBERTa, the e5 backbone, has no token_type_ids input. Feeding an input
            // the graph does not declare is an error, so filter against the actual names.
            Map<String, OnnxTensor> inputs = new HashMap<>();
            inputs.put("input_ids", idsTensor);
            inputs.put("attention_mask", maskTensor);
            inputs.put("token_type_ids", typeTensor);
            inputs.keySet().retainAll(this.inputNames);

            try (OrtSession.Result result = this.session.run(inputs)) {
                float[][][] hidden = (float[][][]) result.get(OUTPUT_NAME).orElseThrow().getValue();
                return meanPool(hidden, mask);
            }
        }
        catch (OrtException ex) {
            throw new IllegalStateException("ONNX inference failed", ex);
        }
    }

    /**
     * Mean over the token vectors, padding excluded via the attention mask.
     */
    private static List<float[]> meanPool(float[][][] hidden, long[][] mask) {
        List<float[]> pooled = new ArrayList<>(hidden.length);
        for (int b = 0; b < hidden.length; b++) {
            int dim = hidden[b][0].length;
            float[] sum = new float[dim];
            long tokens = 0;
            for (int t = 0; t < hidden[b].length; t++) {
                if (mask[b][t] == 0) {
                    continue;
                }
                tokens++;
                for (int d = 0; d < dim; d++) {
                    sum[d] += hidden[b][t][d];
                }
            }
            float divisor = Math.max(tokens, 1);
            for (int d = 0; d < dim; d++) {
                sum[d] /= divisor;
            }
            pooled.add(sum);
        }
        return pooled;
    }
}
