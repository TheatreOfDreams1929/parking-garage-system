package com.example.parking.config;

import com.example.parking.web.ErrorHandler;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Adds the shared error responses (400, 404, 409, and 403 for admin) to the generated OpenAPI spec.
 * Every error uses the same JSON shape (ErrorHandler.ErrorResponse), so it is described once and reused.
 */
@Configuration
public class OpenApiConfig {

    /** Runs after springdoc builds the spec: registers the error schema, then adds it to every endpoint. */
    @Bean
    public OpenApiCustomizer errorResponses() {
        return openApi -> {
            // Register the ErrorResponse schema once so responses can point to it with a $ref
            ModelConverters.getInstance(true).readAll(ErrorHandler.ErrorResponse.class)
                    .forEach((name, schema) -> openApi.getComponents().addSchemas(name, schema));

            // Attach the common error responses to every operation
            openApi.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
                addError(operation, "400", "The request is wrong (bad input, bad JSON, wrong type)");
                addError(operation, "404", "Something named in the request does not exist");
                addError(operation, "409", "The request is fine but the current state does not allow it");
                if (path.startsWith("/api/admin")) {
                    addError(operation, "403", "This action is switched off on this server");
                }
            }));
        };
    }

    /** Adds one error response (status + description) that returns the shared ErrorResponse JSON. */
    private static void addError(Operation operation, String status, String description) {
        Schema<?> error = new Schema<>().$ref("#/components/schemas/ErrorResponse");
        operation.getResponses().addApiResponse(status, new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json", new MediaType().schema(error))));
    }
}
