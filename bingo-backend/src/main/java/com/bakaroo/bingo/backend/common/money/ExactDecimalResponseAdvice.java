package com.bakaroo.bingo.backend.common.money;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Adds exact strings to JSON responses while leaving their v1 numeric fields unchanged. */
@ControllerAdvice
public class ExactDecimalResponseAdvice implements ResponseBodyAdvice<Object> {

    private final ObjectMapper objectMapper;

    public ExactDecimalResponseAdvice(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean supports(
            MethodParameter returnType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return converterType.getName().contains("Jackson")
                && mayContainDecimal(returnType.getGenericParameterType(), new SetIdentityTypes());
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (body == null) {
            return null;
        }
        if (request != null && request.getURI().getPath().startsWith("/actuator/")) {
            return body;
        }

        JsonNode tree = objectMapper.valueToTree(body);
        addExactFields(body, tree, Collections.newSetFromMap(new IdentityHashMap<>()));
        return toPlainValue(tree);
    }

    private static Object toPlainValue(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isObject()) {
            Map<String, Object> object = new LinkedHashMap<>();
            value.fields().forEachRemaining(field -> object.put(field.getKey(), toPlainValue(field.getValue())));
            return object;
        }
        if (value.isArray()) {
            List<Object> array = new ArrayList<>(value.size());
            value.forEach(item -> array.add(toPlainValue(item)));
            return array;
        }
        if (value.isNumber()) {
            return value.numberValue();
        }
        if (value.isBoolean()) {
            return value.booleanValue();
        }
        if (value.isTextual()) {
            return value.textValue();
        }
        if (value.isBinary()) {
            try {
                return value.binaryValue();
            } catch (java.io.IOException exception) {
                throw new IllegalStateException("Could not read binary exact-decimal response value", exception);
            }
        }
        if (value.isPojo()) {
            return ((com.fasterxml.jackson.databind.node.POJONode) value).getPojo();
        }
        return value.asText();
    }

    private void addExactFields(Object value, JsonNode json, Set<Object> ancestors) {
        if (value == null || json == null || isScalar(value.getClass()) || !ancestors.add(value)) {
            return;
        }
        try {
            if (value instanceof Map<?, ?> map && json instanceof ObjectNode objectNode) {
                addMapExactFields(map, objectNode, ancestors);
            } else if (value instanceof Iterable<?> values && json.isArray()) {
                int index = 0;
                for (Object item : values) {
                    if (index < json.size()) {
                        addExactFields(item, json.get(index), ancestors);
                    }
                    index++;
                }
            } else if (value.getClass().isArray() && json.isArray()) {
                int length = java.lang.reflect.Array.getLength(value);
                for (int index = 0; index < length && index < json.size(); index++) {
                    addExactFields(java.lang.reflect.Array.get(value, index), json.get(index), ancestors);
                }
            } else if (value.getClass().isRecord() && json instanceof ObjectNode objectNode) {
                addRecordExactFields(value, objectNode, ancestors);
            }
        } finally {
            ancestors.remove(value);
        }
    }

    private void addRecordExactFields(Object value, ObjectNode json, Set<Object> ancestors) {
        Map<String, Object> exactFields = new LinkedHashMap<>();
        for (RecordComponent component : value.getClass().getRecordComponents()) {
            Object fieldValue = invoke(component, value);
            if (fieldValue instanceof BigDecimal amount) {
                exactFields.put(component.getName() + "Exact", amount.toPlainString());
            } else if (fieldValue instanceof Map<?, ?> amounts
                    && hasBigDecimalMapValues(component.getGenericType())) {
                exactFields.put(component.getName() + "Exact", decimalMap(amounts));
            } else {
                addExactFields(fieldValue, json.get(component.getName()), ancestors);
            }
        }
        addExactObject(json, exactFields);
    }

    private void addMapExactFields(Map<?, ?> values, ObjectNode json, Set<Object> ancestors) {
        Map<String, Object> exactFields = new LinkedHashMap<>();
        values.forEach((key, fieldValue) -> {
            String name = String.valueOf(key);
            if (fieldValue instanceof BigDecimal amount) {
                exactFields.put(name + "Exact", amount.toPlainString());
            } else if (fieldValue instanceof Map<?, ?> amounts && containsOnlyDecimalValues(amounts)) {
                exactFields.put(name + "Exact", decimalMap(amounts));
            } else {
                addExactFields(fieldValue, json.get(name), ancestors);
            }
        });
        addExactObject(json, exactFields);
    }

    private static boolean containsOnlyDecimalValues(Map<?, ?> values) {
        return values.values().stream()
                .allMatch(value -> value == null || value instanceof BigDecimal);
    }

    private static boolean hasBigDecimalMapValues(Type genericType) {
        if (!(genericType instanceof ParameterizedType parameterizedType)) {
            return false;
        }
        Type[] arguments = parameterizedType.getActualTypeArguments();
        return arguments.length == 2 && arguments[1] == BigDecimal.class;
    }

    private static Map<String, String> decimalMap(Map<?, ?> values) {
        Map<String, String> exactValues = new LinkedHashMap<>();
        values.forEach((key, amount) -> exactValues.put(
                String.valueOf(key), amount == null ? null : ((BigDecimal) amount).toPlainString()));
        return exactValues;
    }

    private void addExactObject(ObjectNode json, Map<String, Object> fields) {
        fields.forEach((key, value) -> {
            if (json.has(key)) {
                throw new IllegalStateException("Exact decimal response property already exists: " + key);
            }
            json.set(key, objectMapper.valueToTree(value));
        });
    }

    private static Object invoke(RecordComponent component, Object value) {
        try {
            return component.getAccessor().invoke(value);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException(
                    "Could not read exact decimal response field " + component.getName(), exception);
        }
    }

    private static boolean isScalar(Class<?> type) {
        return type.isPrimitive() || type.isEnum() || type.getName().startsWith("java.lang.")
                || type == BigDecimal.class || type.getName().startsWith("java.time.");
    }

    private static boolean mayContainDecimal(Type type, SetIdentityTypes visited) {
        if (type instanceof TypeVariable<?>) {
            return false;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            Type rawType = parameterizedType.getRawType();
            Type[] arguments = parameterizedType.getActualTypeArguments();
            if (rawType instanceof Class<?> rawClass && Map.class.isAssignableFrom(rawClass)
                    && arguments.length == 2 && arguments[1] == Object.class) {
                return true;
            }
            if (rawType instanceof Class<?> rawClass && Iterable.class.isAssignableFrom(rawClass)
                    && arguments.length == 1 && arguments[0] == Object.class) {
                return true;
            }
            for (Type argument : arguments) {
                if (mayContainDecimal(argument, visited)) {
                    return true;
                }
            }
            return rawType instanceof Class<?> rawClass && mayContainDecimal(rawClass, visited);
        }
        if (!(type instanceof Class<?> candidate)) {
            return type == Object.class;
        }
        if (candidate == BigDecimal.class) {
            return true;
        }
        if (candidate == Object.class) {
            return true;
        }
        if (candidate.isArray()) {
            return mayContainDecimal(candidate.getComponentType(), visited);
        }
        if (!candidate.isRecord() || !visited.add(candidate)) {
            return false;
        }
        for (RecordComponent component : candidate.getRecordComponents()) {
            if (mayContainDecimal(component.getGenericType(), visited)) {
                return true;
            }
        }
        return false;
    }

    private static final class SetIdentityTypes {
        private final Set<Class<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        private boolean add(Class<?> type) {
            return visited.add(type);
        }
    }
}
