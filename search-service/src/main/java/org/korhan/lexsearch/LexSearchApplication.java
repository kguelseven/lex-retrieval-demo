package org.korhan.lexsearch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(LexSearchProperties.class)
public class LexSearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(LexSearchApplication.class, args);
    }
}
