package com.bakaroo.bingo.backend.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/",
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/login/replace-session",
            "/api/v1/admin/login");

    @Bean
    public OpenAPI openAPI() {
        String schemeName = "bearerAuth";
        return new OpenAPI()
                .info(new Info().title("Bingo Backend API").version("v1")
                        .description("REST API plus live draw WebSocket at ws://<host>/ws or wss://<host>/ws. "
                                + "Authenticate STOMP CONNECT frames with the HTTP JWT as a Bearer token. "
                                + "Subscribe to /topic/session/{sessionId}/draws for live draw events. "
                                + "Monetary v1 response fields retain their legacy JSON number properties and add "
                                + "exact decimal-string properties suffixed with Exact. Monetary request fields "
                                + "accept either the legacy JSON number or an exact decimal string; server-side "
                                + "precision and scale validation still applies."))
                .addSecurityItem(new SecurityRequirement().addList(schemeName))
                .components(new Components().addSecuritySchemes(schemeName,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }

    @Bean
    public OpenApiCustomizer apiErrorResponses() {
        return openApi -> openApi.getPaths().forEach((path, pathItem) -> pathItem.readOperations()
                .forEach(operation -> {
                    addErrorResponse(operation, "400", "Invalid request");
                    addErrorResponse(operation, "401", "Authentication required or credentials invalid");
                    addErrorResponse(operation, "404", "Resource not found");
                    addErrorResponse(operation, "409", "Request conflicts with current state");
                    addErrorResponse(operation, "500", "Unexpected server error");
                    if (!PUBLIC_PATHS.contains(path)) {
                        addErrorResponse(operation, "403", "Access denied");
                    }
                }));
    }

    @Bean
    public OpenApiCustomizer exactDecimalContract() {
        return openApi -> {
            Set<String> responseSchemas = new HashSet<>();
            Set<String> requestSchemas = new HashSet<>();
            openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
                if (operation.getResponses() != null) {
                    operation.getResponses().values().forEach(response -> {
                        if (response.getContent() != null) {
                            response.getContent().values().forEach(media -> collectSchemaReferences(
                                    media.getSchema(), responseSchemas));
                        }
                    });
                }
                if (operation.getRequestBody() != null && operation.getRequestBody().getContent() != null) {
                    Content content = operation.getRequestBody().getContent();
                    MediaType json = content.get("application/json");
                    if (json != null) {
                        collectSchemaReferences(json.getSchema(), requestSchemas);
                    }
                }
            }));

            responseSchemas.forEach(name -> addExactResponseProperties(
                    openApi.getComponents().getSchemas().get(name), openApi, new HashSet<>()));
            requestSchemas.forEach(name -> documentExactStringInputs(
                    openApi.getComponents().getSchemas().get(name), openApi, new HashSet<>()));
        };
    }

    private void addExactResponseProperties(Schema<?> schema, OpenAPI openApi, Set<String> visited) {
        if (schema == null) {
            return;
        }
        String reference = schema.get$ref();
        if (reference != null) {
            String name = schemaName(reference);
            if (!visited.add(name)) {
                return;
            }
            addExactResponseProperties(openApi.getComponents().getSchemas().get(name), openApi, visited);
            return;
        }

        Map<String, Schema> properties = schema.getProperties();
        if (properties != null) {
            List<Map.Entry<String, Schema>> entries = new ArrayList<>(properties.entrySet());
            for (Map.Entry<String, Schema> entry : entries) {
                String name = entry.getKey();
                Schema<?> property = entry.getValue();
                if (isMonetaryName(name) && "number".equals(property.getType())) {
                    properties.putIfAbsent(name + "Exact", new StringSchema()
                            .description("Exact base-10 decimal representation of " + name + "."));
                } else if (isMonetaryName(name) && property.getAdditionalProperties() instanceof Schema<?> valueSchema
                        && "number".equals(valueSchema.getType())) {
                    properties.putIfAbsent(name + "Exact", new ObjectSchema()
                            .additionalProperties(new StringSchema())
                            .description("Exact base-10 decimal values keyed like " + name + "."));
                }
                addExactResponseProperties(property, openApi, visited);
            }
        }
        addExactResponseProperties(schema.getItems(), openApi, visited);
        if (schema.getAdditionalProperties() instanceof Schema<?> additional) {
            addExactResponseProperties(additional, openApi, visited);
        }
        if (schema.getOneOf() != null) {
            schema.getOneOf().forEach(option -> addExactResponseProperties(option, openApi, visited));
        }
        if (schema.getAnyOf() != null) {
            schema.getAnyOf().forEach(option -> addExactResponseProperties(option, openApi, visited));
        }
    }

    private void documentExactStringInputs(Schema<?> schema, OpenAPI openApi, Set<String> visited) {
        if (schema == null) {
            return;
        }
        String reference = schema.get$ref();
        if (reference != null) {
            String name = schemaName(reference);
            if (!visited.add(name)) {
                return;
            }
            documentExactStringInputs(openApi.getComponents().getSchemas().get(name), openApi, visited);
            return;
        }

        Map<String, Schema> properties = schema.getProperties();
        if (properties != null) {
            for (Map.Entry<String, Schema> entry : properties.entrySet()) {
                Schema<?> property = entry.getValue();
                if (isMonetaryName(entry.getKey()) && "number".equals(property.getType())
                        && property.getOneOf() == null) {
                    Schema<?> legacyNumber = property;
                    StringSchema exactString = new StringSchema();
                    exactString.setPattern("^-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?$");
                    exactString.setDescription(
                            "Exact decimal string; supported precision and scale are validated by the API.");
                    properties.put(entry.getKey(), new ComposedSchema().oneOf(List.of(legacyNumber, exactString)));
                } else {
                    documentExactStringInputs(property, openApi, visited);
                }
            }
        }
        documentExactStringInputs(schema.getItems(), openApi, visited);
        if (schema.getAdditionalProperties() instanceof Schema<?> additional) {
            documentExactStringInputs(additional, openApi, visited);
        }
        if (schema.getOneOf() != null) {
            schema.getOneOf().forEach(option -> documentExactStringInputs(option, openApi, visited));
        }
    }

    private static void collectSchemaReferences(Schema<?> schema, Set<String> references) {
        if (schema == null) {
            return;
        }
        if (schema.get$ref() != null) {
            references.add(schemaName(schema.get$ref()));
            return;
        }
        if (schema.getProperties() != null) {
            schema.getProperties().values().forEach(property -> collectSchemaReferences(property, references));
        }
        collectSchemaReferences(schema.getItems(), references);
        if (schema.getAdditionalProperties() instanceof Schema<?> additional) {
            collectSchemaReferences(additional, references);
        }
        if (schema.getOneOf() != null) {
            schema.getOneOf().forEach(option -> collectSchemaReferences(option, references));
        }
        if (schema.getAnyOf() != null) {
            schema.getAnyOf().forEach(option -> collectSchemaReferences(option, references));
        }
    }

    private static String schemaName(String reference) {
        int separator = reference.lastIndexOf('/');
        return separator < 0 ? reference : reference.substring(separator + 1);
    }

    private static boolean isMonetaryName(String name) {
        String normalized = name.toLowerCase(java.util.Locale.ROOT);
        return !normalized.contains("count") && !normalized.contains("id") && !normalized.contains("seconds")
                && (normalized.contains("amount") || normalized.contains("balance")
                        || normalized.contains("price") || normalized.contains("prize")
                        || normalized.contains("rate") || normalized.contains("credit")
                        || normalized.contains("debit") || normalized.contains("fee")
                        || normalized.contains("revenue") || normalized.contains("liability")
                        || normalized.contains("refund") || normalized.contains("deposit")
                        || normalized.contains("withdrawal") || normalized.contains("transfer")
                        || normalized.contains("reward") || normalized.contains("percentage"));
    }

    private void addErrorResponse(Operation operation, String status, String description) {
        operation.getResponses().put(status, new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json",
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiErrorResponse")))));
    }
}
