package com.codementor.shared.web;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Makes the OpenAPI document state what the JSON actually contains (API_CONTRACTS.md §2): Jackson
 * writes every record component (nulls included), so each component of a CodeMentor record is
 * {@code required}; components annotated with JSpecify {@link Nullable} may be {@code null}. In
 * request bodies ({@code *Input} records) nullable components are optional instead. The generated
 * TypeScript types then distinguish "always present" from "may be null".
 */
@Component
class RecordNullabilityConverter implements ModelConverter {

  @Override
  public Schema<?> resolve(
      AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
    Schema<?> schema = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
    Class<?> raw = rawClass(type.getType());
    if (schema == null
        || raw == null
        || !raw.isRecord()
        || !raw.getName().startsWith("com.codementor.")) {
      return schema;
    }
    Schema<?> model = schema;
    if (schema.get$ref() != null) {
      String name = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
      model = context.getDefinedModels().get(name);
    }
    if (model == null || model.getProperties() == null) {
      return schema;
    }
    apply(raw, model);
    return schema;
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void apply(Class<?> record, Schema<?> model) {
    Map<String, Schema> properties = model.getProperties();
    // Request bodies (*Input): nullable components may simply be omitted by the client.
    boolean input = record.getSimpleName().endsWith("Input");
    List<String> required = new ArrayList<>();
    for (RecordComponent component : record.getRecordComponents()) {
      String name = component.getName();
      Schema property = properties.get(name);
      if (property == null) {
        continue;
      }
      boolean nullable = component.getAnnotatedType().isAnnotationPresent(Nullable.class);
      if (nullable && input) {
        continue;
      }
      if (nullable) {
        if (property.get$ref() != null) {
          Schema nullType = new Schema<>();
          nullType.addType("null");
          properties.put(name, new Schema<>().anyOf(List.of(property, nullType)));
        } else {
          property.addType("null");
        }
      }
      required.add(name);
    }
    model.setRequired(required);
  }

  private static Class<?> rawClass(Type type) {
    if (type instanceof Class<?> c) {
      return c;
    }
    // swagger-core passes its own (Jackson 2) JavaType; read the raw class without depending on it
    try {
      Object rawClass = type.getClass().getMethod("getRawClass").invoke(type);
      if (rawClass instanceof Class<?> c) {
        return c;
      }
    } catch (ReflectiveOperationException e) {
      // not a JavaType
    }
    if (type instanceof java.lang.reflect.ParameterizedType p
        && p.getRawType() instanceof Class<?> c) {
      return c;
    }
    return null;
  }
}
