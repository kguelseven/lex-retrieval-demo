package org.korhan.lexsearch.embed;

import org.korhan.lexsearch.LexSearchProperties;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;

@Configuration
public class EmbeddingConfig {

    @Bean(destroyMethod = "close")
    public EmbeddingModel embeddingModel(LexSearchProperties properties) throws Exception {
        var loader = new DefaultResourceLoader();
        return new E5EmbeddingModel(loader.getResource(properties.embedding().modelUri()),
                loader.getResource(properties.embedding().tokenizerUri()));
    }
}
