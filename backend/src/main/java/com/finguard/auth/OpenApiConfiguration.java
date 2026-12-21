package com.finguard.auth;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfiguration {
    @Bean
    OpenAPI publicApi() {
        return new OpenAPI().info(new Info().title("FinGuard AI API").version("1"))
            .addServersItem(new Server().url("/"))
            .components(new Components().addSecuritySchemes("accessToken", new SecurityScheme()
                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }

    @Bean
    OpenApiCustomizer identitySecurityRequirements() {
        return document -> document.getPaths().forEach((path, item) -> {
            if (path.matches("/api/v1/(users|admin|accounts|categories|transactions|imports|documents|analytics|budgets|savings-goals|subscriptions|virtual|fraud|forecasts|assistant|notifications|notification-preferences)(/.*)?")) {
                item.readOperations().forEach(operation ->
                    operation.addSecurityItem(new SecurityRequirement().addList("accessToken")));
            }
        });
    }
}
