package com.famcura;

import com.famcura.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Entry point for FamCura AI backend.
 *
 * {@code @EnableConfigurationProperties} binds all `famcura.*` keys from
 * application.properties / environment variables into the typed {@link AppProperties} bean.
 */
@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class FamCuraApplication {

    public static void main(String[] args) {
        SpringApplication.run(FamCuraApplication.class, args);
    }

}
