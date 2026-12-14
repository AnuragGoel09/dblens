package dev.dblens;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class DbLensApplication {

    public static void main(String[] args) {
        SpringApplication.run(DbLensApplication.class, args);
    }
}
