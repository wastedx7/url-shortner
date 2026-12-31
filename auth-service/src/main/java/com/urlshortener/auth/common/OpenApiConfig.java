package com.urlshortener.auth.common;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI authServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("URL Shortener - Auth Service API")
                        .version("1.0.0")
                        .description("User registration, login, and JWT token refresh"))
                .servers(List.of(new Server().url("/").description("Via API Gateway")));
    }

    @Bean
    public Clock systemUtcClock() {
        return Clock.systemUTC();
    }
}
