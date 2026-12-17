package com.yangdb.fuse.mcp;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** An {@link EmbeddingClient} that answers a fixed vector or fails; tests never call a real provider. */
class FakeEmbeddingClient implements EmbeddingClient {
    final List<String> texts = new ArrayList<>();
    float[] vector;
    IOException failure;

    FakeEmbeddingClient(float... vector) {
        this.vector = vector;
    }

    @Override
    public String model() {
        return "fake:test-model (" + (vector == null ? 0 : vector.length) + " dimensions)";
    }

    @Override
    public float[] embed(String text) throws IOException {
        texts.add(text);
        if (failure != null) {
            throw failure;
        }
        return vector;
    }
}
