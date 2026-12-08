package io.github.abdallahalhiary.wardadmissions.support;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.http.ResponseEntity;

/**
 * Makes the generated OpenAPI description exact enough to generate the web client's types from it. springdoc on its
 * own describes every response as 200 with any media type and every property optional; this adds what the code already
 * guarantees:
 *
 * <ul>
 *   <li>responses are {@code application/json}; methods returning {@code ResponseEntity<Void>} answer 204;
 *   <li>every property of a response record is always present (the API writes nulls), and a property is nullable
 *       exactly when the record component is annotated {@link Nullable};
 *   <li>every operation can answer with an RFC 9457 problem;
 *   <li>the report endpoint's JSON shape and its file formats, and sign-out, which is a security filter.
 * </ul>
 *
 * springdoc is a test dependency only, so this lives in the tests: it shapes the committed contract, never the API.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiContract {

    private static final String BASE_PACKAGE = "io.github.abdallahalhiary.wardadmissions";
    private static final String JSON = org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
    private static final String PROBLEM_JSON = org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    @Bean
    OperationCustomizer voidResponsesAreNoContent() {
        return (operation, handler) -> {
            var type = handler.getReturnType().getGenericParameterType();
            if (type instanceof ParameterizedType p
                    && p.getRawType() == ResponseEntity.class
                    && p.getActualTypeArguments()[0] == Void.class) {
                operation.setResponses(
                        new ApiResponses().addApiResponse("204", new ApiResponse().description("No Content")));
            }
            return operation;
        };
    }

    @Bean
    OpenApiCustomizer exactContract() {
        return api -> {
            Map<String, Class<?>> records = recordsBySimpleName();
            addReportSchemas(api);
            api.getComponents().addSchemas("Problem", problemSchema());
            describeReport(api);
            addLogout(api);
            // springdoc lists the CsrfToken argument of the csrf endpoint as a query parameter; it is not one.
            api.getPaths().get("/api/v1/auth/csrf").getGet().setParameters(null);
            // Two controller methods are called search; give the audit one a name of its own.
            api.getPaths().get("/api/v1/audit").getGet().setOperationId("auditTrail");
            Set<String> responseSchemas = new TreeSet<>();
            api.getPaths()
                    .forEach((path, item) -> item.readOperations().forEach(operation -> {
                        operation.getResponses().forEach((status, response) -> {
                            if (response.getContent() != null
                                    && response.getContent().containsKey("*/*")) {
                                MediaType media = response.getContent().remove("*/*");
                                response.getContent().addMediaType(JSON, media);
                            }
                            if (response.getContent() != null) {
                                response.getContent()
                                        .values()
                                        .forEach(m -> collectRefs(api, m.getSchema(), responseSchemas));
                            }
                        });
                        operation
                                .getResponses()
                                .addApiResponse(
                                        "default",
                                        new ApiResponse()
                                                .description("An RFC 9457 problem; see docs/api.md for the codes")
                                                .content(
                                                        new Content()
                                                                .addMediaType(
                                                                        PROBLEM_JSON,
                                                                        new MediaType()
                                                                                .schema(
                                                                                        new Schema<>()
                                                                                                .$ref(
                                                                                                        "#/components/schemas/Problem")))));
                    }));
            for (String name : responseSchemas) {
                Schema<?> schema = api.getComponents().getSchemas().get(name);
                Class<?> type = records.get(name);
                if (schema == null || schema.getProperties() == null) continue;
                schema.setRequired(new ArrayList<>(schema.getProperties().keySet()));
                if (type == null) continue;
                for (RecordComponent component : type.getRecordComponents()) {
                    if (component.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
                        Schema<?> property = schema.getProperties().get(component.getName());
                        if (property != null && property.get$ref() != null) {
                            // A reference cannot carry a type of its own: "this object or null" is a oneOf.
                            schema.getProperties()
                                    .put(
                                            component.getName(),
                                            new Schema<>()
                                                    .oneOf(List.of(
                                                            new Schema<>().$ref(property.get$ref()),
                                                            new Schema<>().types(Set.of("null")))));
                        } else {
                            makeNullable(property);
                        }
                    }
                }
            }
        };
    }

    private static void makeNullable(@Nullable Schema<?> property) {
        if (property == null) return;
        Set<String> types =
                property.getTypes() == null ? new LinkedHashSet<>() : new LinkedHashSet<>(property.getTypes());
        if (types.isEmpty() && property.getType() != null) types.add(property.getType());
        types.add("null");
        property.setTypes(types);
    }

    private static void collectRefs(OpenAPI api, @Nullable Schema<?> schema, Set<String> found) {
        if (schema == null) return;
        if (schema.get$ref() != null) {
            String name = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
            if (found.add(name)) {
                collectRefs(api, api.getComponents().getSchemas().get(name), found);
            }
            return;
        }
        if (schema.getItems() != null) collectRefs(api, schema.getItems(), found);
        if (schema.getProperties() != null) {
            schema.getProperties().values().forEach(p -> collectRefs(api, p, found));
        }
        if (schema.getAdditionalProperties() instanceof Schema<?> extra) collectRefs(api, extra, found);
    }

    private static Map<String, Class<?>> recordsBySimpleName() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(
                    org.springframework.beans.factory.annotation.AnnotatedBeanDefinition definition) {
                return true;
            }
        };
        scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));
        Map<String, Class<?>> byName = new HashMap<>();
        Set<String> duplicates = new HashSet<>();
        for (var candidate : scanner.findCandidateComponents(BASE_PACKAGE)) {
            String className = candidate.getBeanClassName();
            if (className == null || className.contains(".support.")) continue;
            try {
                Class<?> type = Class.forName(className);
                if (byName.put(type.getSimpleName(), type) != null) duplicates.add(type.getSimpleName());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }
        duplicates.forEach(byName::remove); // ambiguous names: leave those schemas as springdoc made them
        return byName;
    }

    private static void addReportSchemas(OpenAPI api) {
        try {
            Class<?> report = Class.forName(BASE_PACKAGE + ".report.web.ReportController$ReportResponse");
            ModelConverters.getInstance(true).readAll(report).forEach(api.getComponents()::addSchemas);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void describeReport(OpenAPI api) {
        PathItem item = api.getPaths().get("/api/v1/reports/{name}");
        Operation get = item.getGet();
        get.getParameters().stream()
                .filter(p -> p.getName().equals("name"))
                .forEach(p -> p.setSchema(new StringSchema()
                        ._enum(List.of(
                                "occupancy",
                                "admissions",
                                "length-of-stay",
                                "procedures",
                                "outstanding-procedures",
                                "utilization"))));
        get.getParameters().stream()
                .filter(p -> p.getName().equals("format"))
                .forEach(p -> p.setSchema(new StringSchema()
                        ._enum(List.of("json", "csv", "text", "xml"))
                        ._default("json")));
        Content content = new Content()
                .addMediaType(JSON, new MediaType().schema(new Schema<>().$ref("#/components/schemas/ReportResponse")));
        for (String file : List.of("text/csv", "text/plain", "application/xml")) {
            content.addMediaType(file, new MediaType().schema(new StringSchema()));
        }
        get.getResponses().get("200").setContent(content);
    }

    private static void addLogout(OpenAPI api) {
        api.getPaths()
                .addPathItem(
                        "/api/v1/auth/logout",
                        new PathItem()
                                .post(new Operation()
                                        .operationId("logout")
                                        .addTagsItem("auth-controller")
                                        .description("Ends the session on the server. Handled by Spring Security.")
                                        .responses(new ApiResponses()
                                                .addApiResponse("204", new ApiResponse().description("No Content")))));
    }

    private static Schema<?> problemSchema() {
        ObjectSchema fieldError = new ObjectSchema();
        fieldError.addProperty("field", new StringSchema());
        fieldError.addProperty("message", new StringSchema());
        fieldError.setRequired(List.of("field", "message"));
        ObjectSchema problem = new ObjectSchema();
        problem.addProperty("type", new StringSchema());
        problem.addProperty("title", new StringSchema());
        problem.addProperty("status", new IntegerSchema());
        problem.addProperty("detail", new StringSchema());
        problem.addProperty("instance", new StringSchema());
        problem.addProperty("code", new StringSchema());
        problem.addProperty("requestId", new StringSchema());
        problem.addProperty("errors", new ArraySchema().items(fieldError));
        problem.setRequired(List.of("status", "code"));
        return problem;
    }
}
