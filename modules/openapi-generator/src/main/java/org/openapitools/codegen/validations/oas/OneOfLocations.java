package org.openapitools.codegen.validations.oas;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.callbacks.Callback;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Visits declarations, including inline schemas. Following references here would
 * report the same union at its use sites and lose its declaration pointer.
 */
final class OneOfLocations {
    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    private final BiConsumer<String, Schema<?>> visitor;

    OneOfLocations(BiConsumer<String, Schema<?>> visitor) {
        this.visitor = visitor;
    }

    void visit(OpenAPI api) {
        Components c = api.getComponents();
        if (c != null) {
            each("#/components/schemas", c.getSchemas(), this::schema);
            each("#/components/parameters", c.getParameters(), this::parameter);
            each("#/components/headers", c.getHeaders(), this::header);
            each("#/components/responses", c.getResponses(), this::response);
            each("#/components/requestBodies", c.getRequestBodies(), (p, body) -> content(p, body.getContent()));
            each("#/components/callbacks", c.getCallbacks(), this::callback);
            each("#/components/pathItems", c.getPathItems(), this::pathItem);
        }
        each("#/paths", api.getPaths(), this::pathItem);
        each("#/webhooks", api.getWebhooks(), this::pathItem);
    }

    private static <T> void each(String path, Map<String, T> children, BiConsumer<String, T> consumer) {
        if (children != null) {
            children.forEach((name, child) -> {
                if (name != null && child != null) {
                    consumer.accept(path + "/" + name.replace("~", "~0").replace("/", "~1"), child);
                }
            });
        }
    }

    private static <T> void each(String path, List<T> children, BiConsumer<String, T> consumer) {
        if (children != null) {
            for (int i = 0; i < children.size(); i++) {
                if (children.get(i) != null) {
                    consumer.accept(path + "/" + i, children.get(i));
                }
            }
        }
    }

    private void callback(String path, Callback callback) {
        each(path, callback, this::pathItem);
    }

    private void pathItem(String path, PathItem item) {
        if (!visited.add(item)) {
            return;
        }
        each(path + "/parameters", item.getParameters(), this::parameter);
        item.readOperationsMap().forEach((method, op) -> {
            String prefix = path + "/" + method.name().toLowerCase(Locale.ROOT);
            each(prefix + "/parameters", op.getParameters(), this::parameter);
            each(prefix + "/responses", op.getResponses(), this::response);
            if (op.getRequestBody() != null) {
                content(prefix + "/requestBody", op.getRequestBody().getContent());
            }
            each(prefix + "/callbacks", op.getCallbacks(), this::callback);
        });
    }

    private void parameter(String path, Parameter parameter) {
        schema(path + "/schema", parameter.getSchema());
        content(path, parameter.getContent());
    }

    private void response(String path, ApiResponse response) {
        each(path + "/headers", response.getHeaders(), this::header);
        content(path, response.getContent());
    }

    private void header(String path, Header header) {
        schema(path + "/schema", header.getSchema());
        content(path, header.getContent());
    }

    private void content(String path, Content content) {
        each(path + "/content", content, (p, media) -> {
            schema(p + "/schema", media.getSchema());
            each(p + "/encoding", media.getEncoding(), (e, encoding) -> each(e + "/headers", encoding.getHeaders(), this::header));
        });
    }

    private void schema(String path, Schema<?> schema) {
        if (schema == null || schema.get$id() != null || schema.get$schema() != null || !visited.add(schema)) {
            return;
        }
        if (schema.getOneOf() != null && schema.getOneOf().size() > 1) {
            visitor.accept(path + "/oneOf", schema);
        }
        each(path + "/properties", schema.getProperties(), this::schema);
        each(path + "/oneOf", schema.getOneOf(), this::schema);
        each(path + "/anyOf", schema.getAnyOf(), this::schema);
        each(path + "/allOf", schema.getAllOf(), this::schema);
        if (schema.getAdditionalProperties() instanceof Schema) {
            schema(path + "/additionalProperties", (Schema<?>) schema.getAdditionalProperties());
        }
        schema(path + "/items", schema.getItems());
        schema(path + "/not", schema.getNot());
        each(path + "/prefixItems", schema.getPrefixItems(), this::schema);
        each(path + "/patternProperties", schema.getPatternProperties(), this::schema);
        each(path + "/dependentSchemas", schema.getDependentSchemas(), this::schema);
        schema(path + "/propertyNames", schema.getPropertyNames());
        schema(path + "/contains", schema.getContains());
        schema(path + "/if", schema.getIf());
        schema(path + "/then", schema.getThen());
        schema(path + "/else", schema.getElse());
        schema(path + "/unevaluatedItems", schema.getUnevaluatedItems());
        schema(path + "/unevaluatedProperties", schema.getUnevaluatedProperties());
    }
}
