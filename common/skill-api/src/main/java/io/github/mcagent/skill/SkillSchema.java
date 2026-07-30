package io.github.mcagent.skill;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class SkillSchema {
    public enum Type { STRING, NUMBER, INTEGER, BOOLEAN, OBJECT, ARRAY }

    public record Property(Type type, boolean required, Double minimum, Double maximum) {
        public Property {
            Objects.requireNonNull(type, "type");
        }

        public static Property required(Type type) {
            return new Property(type, true, null, null);
        }

        public static Property optional(Type type) {
            return new Property(type, false, null, null);
        }

        public Property range(double minimum, double maximum) {
            return new Property(type, required, minimum, maximum);
        }
    }

    private final Map<String, Property> properties;
    private final boolean additionalProperties;

    public SkillSchema(Map<String, Property> properties, boolean additionalProperties) {
        this.properties = Map.copyOf(new LinkedHashMap<>(properties));
        this.additionalProperties = additionalProperties;
    }

    public Map<String, Property> properties() {
        return properties;
    }

    public Optional<String> validate(JsonObject arguments) {
        for (var entry : properties.entrySet()) {
            JsonElement value = arguments.get(entry.getKey());
            Property property = entry.getValue();
            if ((value == null || value.isJsonNull()) && property.required()) {
                return Optional.of("Missing required argument: " + entry.getKey());
            }
            if (value != null && !value.isJsonNull()) {
                Optional<String> error = validateValue(entry.getKey(), value, property);
                if (error.isPresent()) return error;
            }
        }
        if (!additionalProperties) {
            Set<String> allowed = properties.keySet();
            for (String key : arguments.keySet()) {
                if (!allowed.contains(key)) return Optional.of("Unknown argument: " + key);
            }
        }
        return Optional.empty();
    }

    public JsonObject toJsonSchema() {
        JsonObject root = new JsonObject();
        root.addProperty("type", "object");
        JsonObject props = new JsonObject();
        var required = new com.google.gson.JsonArray();
        properties.forEach((name, property) -> {
            JsonObject node = new JsonObject();
            node.addProperty("type", property.type().name().toLowerCase());
            if (property.minimum() != null) node.addProperty("minimum", property.minimum());
            if (property.maximum() != null) node.addProperty("maximum", property.maximum());
            props.add(name, node);
            if (property.required()) required.add(name);
        });
        root.add("properties", props);
        root.add("required", required);
        root.addProperty("additionalProperties", additionalProperties);
        return root;
    }

    private static Optional<String> validateValue(String name, JsonElement value, Property property) {
        boolean valid = switch (property.type()) {
            case STRING -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
            case NUMBER -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
            case INTEGER -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    && value.getAsDouble() == Math.rint(value.getAsDouble());
            case BOOLEAN -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
            case OBJECT -> value.isJsonObject();
            case ARRAY -> value.isJsonArray();
        };
        if (!valid) return Optional.of("Argument " + name + " must be " + property.type().name().toLowerCase());
        if (property.type() == Type.NUMBER || property.type() == Type.INTEGER) {
            double number = value.getAsDouble();
            if (property.minimum() != null && number < property.minimum()) {
                return Optional.of("Argument " + name + " must be >= " + property.minimum());
            }
            if (property.maximum() != null && number > property.maximum()) {
                return Optional.of("Argument " + name + " must be <= " + property.maximum());
            }
        }
        return Optional.empty();
    }
}
