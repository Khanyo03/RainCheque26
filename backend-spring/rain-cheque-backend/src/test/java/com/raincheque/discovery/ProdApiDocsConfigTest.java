package com.raincheque.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads application-prod.yml directly; no Spring context is started. */
class ProdApiDocsConfigTest {

    @Test
    void prodProfileDisablesApiDocsAndSwaggerUi() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("prod", new ClassPathResource("application-prod.yml"));

        assertThat(sources).isNotEmpty();
        assertThat(sources.get(0).getProperty("springdoc.api-docs.enabled")).isEqualTo(false);
        assertThat(sources.get(0).getProperty("springdoc.swagger-ui.enabled")).isEqualTo(false);
    }
}
