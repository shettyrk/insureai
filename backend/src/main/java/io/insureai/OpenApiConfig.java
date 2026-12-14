package io.insureai;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.*;
import io.swagger.v3.oas.models.security.*;
import org.springframework.context.annotation.*;
@Configuration
class OpenApiConfig {
    @Bean OpenAPI insuranceApi() {
        return new OpenAPI().info(new Info().title("InsureAI Insurance API").version("1.0.0").description("Tenant-scoped insurance operations. Log in with the workspace slug and use the returned access token."))
        .components(new Components().addSecuritySchemes("session",new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
        .addSecurityItem(new SecurityRequirement().addList("session"));
    }
}
