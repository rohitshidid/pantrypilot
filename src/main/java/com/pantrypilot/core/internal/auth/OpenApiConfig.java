package com.pantrypilot.core.internal.auth;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Describes the REST API at /v3/api-docs and /swagger-ui.html. */
@Configuration
class OpenApiConfig {
    @Bean
    OpenAPI pantryPilotApi() {
        return new OpenAPI()
                .info(new Info().title("PantryPilot API").version("0.1.0")
                        .description("Households, pantry, AI proposals and insights. Sign in with POST /api/auth/login "
                                + "and send the token as a Bearer header. The userId parameter may be left out; "
                                + "it is taken from the token."))
                .servers(List.of(new Server().url("http://localhost:8080")))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
