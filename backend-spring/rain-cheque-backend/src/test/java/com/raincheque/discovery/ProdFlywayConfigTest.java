package com.raincheque.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads application-prod.yml / application-local.yml directly; no Spring context is started. */
class ProdFlywayConfigTest {

    private static PropertySource<?> load(String profile) throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load(profile, new ClassPathResource("application-" + profile + ".yml"));
        assertThat(sources).isNotEmpty();
        return sources.get(0);
    }

    @Test
    void prodEnablesFlywayWithSchemaMigrationsOnly() throws IOException {
        PropertySource<?> prod = load("prod");

        assertThat(prod.getProperty("spring.flyway.enabled")).isEqualTo(true);
        assertThat(prod.getProperty("spring.flyway.locations")).isEqualTo("classpath:db/migration/postgresql");
        assertThat(String.valueOf(prod.getProperty("spring.flyway.locations"))).doesNotContain("seed");
        assertThat(prod.getProperty("spring.flyway.clean-disabled")).isEqualTo(true);
        assertThat(prod.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    void seedMigrationLivesOutsideProdLocationAndLocalIncludesIt() throws IOException {
        var resolver = new PathMatchingResourcePatternResolver();
        List<String> schema = Arrays.stream(resolver.getResources("classpath*:db/migration/postgresql/V*__*.sql"))
                .map(r -> r.getFilename()).toList();
        List<String> seed = Arrays.stream(resolver.getResources("classpath*:db/seed/postgresql/V*__*.sql"))
                .map(r -> r.getFilename()).toList();

        assertThat(schema).noneMatch(name -> name.contains("seed"));
        assertThat(seed).contains("V2__seed_reference_data.sql");
        assertThat(String.valueOf(load("local").getProperty("spring.flyway.locations")))
                .contains("classpath:db/migration/postgresql", "classpath:db/seed/postgresql");
    }
}
