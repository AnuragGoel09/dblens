package dev.dblens.config;

import dev.dblens.explain.DemoQuota;
import dev.dblens.explain.ExplanationService;
import dev.dblens.explain.llm.EndpointPolicy;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    ExplanationService explanationService() {
        return new ExplanationService();
    }

    @Bean
    EndpointPolicy endpointPolicy(AiProperties properties) {
        return new EndpointPolicy(properties.allowCustomEndpoints());
    }

    @Bean
    DemoQuota demoQuota(AiProperties properties) {
        return new DemoQuota(properties.demo().perClientDaily(), properties.demo().globalDaily(), Clock.systemUTC());
    }

    @Bean
    HttpClient llmHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }
}
