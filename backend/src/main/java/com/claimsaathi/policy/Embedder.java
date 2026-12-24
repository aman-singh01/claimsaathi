package com.claimsaathi.policy;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * Turns text into 384 numbers, so that texts with a similar meaning get similar numbers. Runs
 * inside the app with a 23 MB model. Spring AI's own version of this needs the PyTorch engine,
 * which is too large for a 512 MB host.
 */
@Component
class Embedder implements AutoCloseable {
    private static final int MAX_TOKENS = 256;

    private record Model(OrtEnvironment environment, OrtSession session, HuggingFaceTokenizer tokenizer) {
    }

    /** Loaded on first use, because it would slow down every start on a small server. */
    private Model model;

    private synchronized Model model() {
        if (model == null) {
            try {
                model = load();
            } catch (IOException | OrtException e) {
                throw new IllegalStateException("The embedding model could not be loaded", e);
            }
        }
        return model;
    }

    private static Model load() throws IOException, OrtException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        try (InputStream words = new ClassPathResource("embedding/tokenizer.json").getInputStream();
             OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            HuggingFaceTokenizer tokenizer = HuggingFaceTokenizer.newInstance(words,
                    Map.of("truncation", "true", "padding", "false", "maxLength", String.valueOf(MAX_TOKENS), "modelMaxLength", String.valueOf(MAX_TOKENS)));
            options.setIntraOpNumThreads(1);
            // Reuses less memory between calls, but gives it back
            options.setCPUArenaAllocator(false);
            return new Model(environment, environment.createSession(new ClassPathResource("embedding/model.onnx").getContentAsByteArray(), options), tokenizer);
        }
    }

    float[] embed(String text) {
        Model loaded = model();
        OrtEnvironment environment = loaded.environment();
        Encoding encoding = loaded.tokenizer().encode(text);
        long[][] mask = {encoding.getAttentionMask()};
        try (OnnxTensor ids = OnnxTensor.createTensor(environment, new long[][]{encoding.getIds()});
             OnnxTensor attention = OnnxTensor.createTensor(environment, mask);
             OnnxTensor types = OnnxTensor.createTensor(environment, new long[][]{encoding.getTypeIds()});
             OrtSession.Result result = loaded.session().run(Map.of("input_ids", ids, "attention_mask", attention, "token_type_ids", types))) {
            return average(((float[][][]) result.get("last_hidden_state").orElseThrow().getValue())[0]);
        } catch (OrtException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The model gives one vector for each word piece; the average, scaled to length 1, stands for the text. */
    private static float[] average(float[][] pieces) {
        float[] sum = new float[pieces[0].length];
        for (float[] piece : pieces) {
            for (int i = 0; i < sum.length; i++) {
                sum[i] += piece[i];
            }
        }
        double length = 0;
        for (float value : sum) {
            length += value * value;
        }
        float scale = (float) (1 / Math.sqrt(length));
        for (int i = 0; i < sum.length; i++) {
            sum[i] *= scale;
        }
        return sum;
    }

    @Override
    public synchronized void close() throws OrtException {
        if (model != null) {
            model.session().close();
            model.tokenizer().close();
            model = null;
        }
    }
}
