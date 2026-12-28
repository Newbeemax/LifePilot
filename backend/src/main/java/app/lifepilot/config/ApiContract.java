package app.lifepilot.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@SecurityScheme(name = "desktop", type = SecuritySchemeType.HTTP, scheme = "bearer")
@OpenAPIDefinition(
        info = @Info(title = "LifePilot local API", version = "v1"),
        security = @SecurityRequirement(name = "desktop"))
class ApiContract {
    @Bean
    OpenApiCustomizer problemContract() {
        return api -> {
            var violation = new ObjectSchema()
                    .addProperty("field", new StringSchema())
                    .addProperty("code", new StringSchema())
                    .required(List.of("field", "code"));
            var problem = new ObjectSchema()
                    .addProperty("type", new StringSchema().format("uri"))
                    .addProperty("title", new StringSchema())
                    .addProperty("status", new IntegerSchema())
                    .addProperty("detail", new StringSchema())
                    .addProperty("instance", new StringSchema().format("uri"))
                    .addProperty("code", new StringSchema())
                    .addProperty("traceId", new StringSchema().format("uuid"))
                    .addProperty("violations", new ArraySchema().items(violation))
                    .required(List.of("type", "title", "status", "detail", "instance", "code", "traceId"));
            api.getComponents().addSchemas("ProblemDetail", problem);
        };
    }
}
