package com.famcura.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Enables JPA Auditing so {@code @CreatedDate} and {@code @LastModifiedDate}
 * on {@link com.famcura.entity.BaseEntity} are populated automatically.
 *
 * Kept in its own {@code @Configuration} class rather than on the main
 * {@code @SpringBootApplication} class so web-only slice tests ({@code @WebMvcTest})
 * do not fail trying to load a JPA metamodel.
 */
@Configuration
@EnableJpaAuditing
public class JpaConfig {
}
