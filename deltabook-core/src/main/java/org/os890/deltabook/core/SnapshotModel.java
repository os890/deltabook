/*
 * Copyright 2026 os890
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.os890.deltabook.core;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import jakarta.persistence.OneToOne;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType;
import jakarta.persistence.metamodel.EmbeddableType;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.SingularAttribute;

import org.hibernate.Hibernate;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;

import org.os890.deltabook.api.DefaultReportConverter;
import org.os890.deltabook.api.NotReported;
import org.os890.deltabook.api.ReportConverter;
import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/**
 * What a snapshot holds of every {@link Reported} entity, derived once from the JPA metamodel (no list of entities or
 * columns is handed in).
 *
 * <ul>
 *   <li>The tables: the metamodel's entities with a class-level {@link Reported}, ordered by {@link Reported#order()},
 *       then by name; a table's name is {@link Reported#name()} or the JPA entity name.
 *   <li>The key columns: the attributes with {@link ReportKey}, otherwise the {@code @Id} (an {@code @EmbeddedId} or
 *       {@code @IdClass} gives several key columns).
 *   <li>The other columns: the singular persistent attributes in declaration order (super classes first), but {@code
 *       @Version} attributes, attributes with {@link NotReported}, the inverse side of a one-to-one and, when the
 *       entity has a {@link ReportKey}, its {@code @Id}. An embedded value is flattened ({@code embedded.attribute}); a
 *       to-one reference is the referenced entry's key (its key parts joined by {@code |}).
 *   <li>A value: its text by the attribute's {@link ReportConverter} ({@code @Reported(converter = …)} on the
 *       attribute, else the entity's converter if it accepts the attribute's type, else {@link
 *       DefaultReportConverter}), read from the field (field access) or the getter (property access). An attribute with
 *       a converter of its own is one column, also a reference (the converter gets the loaded entity) or an embedded
 *       value. {@code null} (also a missing reference or embedded value, or a converter's {@code null} result) is the
 *       attribute's {@link Reported#nullText()}, else the entity's, by default {@value DefaultReportConverter#NULL}.
 * </ul>
 *
 * <p>Every problem fails {@link #of} with all of them, so a misconfigured entity is found at the first snapshot.
 *
 * @param tables one table per reported entity, in report order
 */
public record SnapshotModel(List<Table<?>> tables) {

    public SnapshotModel {
        tables = List.copyOf(tables);
    }

    /**
     * A column of a table.
     *
     * @param name the column's name
     * @param key whether the column is part of the key
     * @param reader reads the text from an initialised entry (or an embedded value)
     * @param converter converts the attribute's value to the text, for a column of a basic attribute; otherwise {@code
     *     null}
     */
    public record ColumnModel(
            String name, boolean key, Function<Object, String> reader, Function<Object, String> converter) {

        public ColumnModel {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(reader, "reader");
        }

        ColumnModel under(String prefix, Function<Object, Object> owner, String nullText) {
            return new ColumnModel(
                    prefix + "." + name,
                    key,
                    entry -> {
                        Object value = owner.apply(entry);
                        return value == null ? nullText : reader.apply(value);
                    },
                    null);
        }

        ColumnModel asKey() {
            return new ColumnModel(name, true, reader, converter);
        }
    }

    /**
     * The snapshot table of one entity.
     *
     * @param name the report name of the entity (the sheet name)
     * @param jpaName the JPA entity name (for queries)
     * @param type the entity class
     * @param columns the key columns first, then the others
     * @param keyColumns how many of the columns are the key's
     */
    public record Table<E>(String name, String jpaName, Class<E> type, List<ColumnModel> columns, int keyColumns) {

        public Table {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(jpaName, "jpaName");
            Objects.requireNonNull(type, "type");
            columns = List.copyOf(columns);
            if (keyColumns < 1 || keyColumns > columns.size()) {
                throw new IllegalArgumentException(name + ": " + keyColumns + " key columns of " + columns.size());
            }
        }

        /** The columns as a snapshot has them. */
        public List<Column> snapshotColumns() {
            return columns.stream().map(column -> new Column(column.name(), column.key())).toList();
        }

        /** The texts of an initialised entry (not a proxy), one per column. */
        public List<String> valuesOf(Object entry) {
            List<String> values = new ArrayList<>(columns.size());
            for (ColumnModel column : columns) {
                values.add(column.reader().apply(entry));
            }
            return values;
        }

        /** The key of the entry whose values are given: the values of the key columns. */
        public Key keyOf(List<String> values) {
            return Key.of(values.subList(0, keyColumns));
        }

        /**
         * Whether the entry belongs to this table: its class's nearest {@link Reported} class is this table's (a
         * reported subclass has a table of its own, a polymorphic query of this table also returns its entries).
         */
        public boolean owns(Object entry) {
            Class<?> type = Hibernate.getClass(entry);
            while (type != null && !type.isAnnotationPresent(Reported.class)) {
                type = type.getSuperclass();
            }
            return type == this.type;
        }
    }

    /** The table of the given entity class, if it is reported. */
    public java.util.Optional<Table<?>> table(Class<?> type) {
        return tables.stream().filter(table -> table.type() == type).findFirst();
    }

    /**
     * The model of the metamodel's reported entities.
     *
     * @throws IllegalStateException with every problem: no key, an unsupported key attribute, a cycle of keys, two
     *     tables or two columns of the same name, an attribute that is neither a field nor a getter, a converter that
     *     does not accept its attribute's type or cannot be created, a {@code name} or {@code order} on an attribute
     */
    public static SnapshotModel of(Metamodel metamodel) {
        return new Builder(metamodel).build();
    }

    /** The type of the values the converter class accepts: its type argument of {@link ReportConverter}. */
    static Class<?> acceptedType(Class<?> converter) {
        return Builder.acceptedType(converter);
    }

    /** A converter and the type of the values it accepts. */
    private record Converter(ReportConverter<Object> instance, Class<?> accepts) {

        boolean accepts(Class<?> type) {
            return accepts.isAssignableFrom(MethodType.methodType(type).wrap().returnType());
        }

        /** Converts a value; {@code null} (by the default converter, or as a converter's result) is the null text. */
        Function<Object, String> function(String column, String nullText) {
            boolean byDefault = instance == DefaultReportConverter.INSTANCE;
            return value -> {
                if (value == null && byDefault) {
                    return nullText;
                }
                String text;
                try {
                    text = instance.toReport(value);
                } catch (RuntimeException e) {
                    throw new IllegalStateException(column + ": the converter "
                            + instance.getClass().getName() + " failed for " + value, e);
                }
                return text == null ? nullText : text;
            };
        }
    }

    /**
     * What an entity's {@link Reported} gives its attributes.
     *
     * @param converter the converter of the basic attributes it accepts, or {@code null}
     * @param nullText the text of {@code null}
     */
    private record Defaults(Converter converter, String nullText) {}

    /** Derives the model; one per call of {@link #of}. */
    private static final class Builder {

        private static final Converter DEFAULT = new Converter(DefaultReportConverter.INSTANCE, Object.class);

        private final Metamodel metamodel;

        private final List<String> violations = new ArrayList<>();

        private final Map<Class<?>, List<ColumnModel>> keys = new HashMap<>();

        private final Set<Class<?>> resolving = new LinkedHashSet<>();

        private final Map<Class<?>, Converter> converters = new HashMap<>();

        Builder(Metamodel metamodel) {
            this.metamodel = metamodel;
        }

        SnapshotModel build() {
            List<EntityType<?>> reported = metamodel.getEntities().stream()
                    .filter(type -> type.getJavaType() != null
                            && type.getJavaType().isAnnotationPresent(Reported.class))
                    .sorted(Comparator.<EntityType<?>>comparingInt(type -> reported(type.getJavaType()).order())
                            .thenComparing(Builder::reportName))
                    .toList();
            List<Table<?>> tables = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (EntityType<?> type : reported) {
                Table<?> table = table(type);
                if (table != null) {
                    if (!names.add(table.name().toLowerCase(Locale.ROOT))) {
                        violations.add("two reported entities are named " + table.name());
                    }
                    tables.add(table);
                }
            }
            if (!violations.isEmpty()) {
                throw new IllegalStateException(
                        "the reported entities are not supported:\n  " + String.join("\n  ", violations));
            }
            return new SnapshotModel(tables);
        }

        private <E> Table<E> table(EntityType<E> type) {
            List<ColumnModel> key = keyOf(type);
            if (key.isEmpty()) {
                return null;
            }
            Set<String> keyAttributes = new HashSet<>();
            keyAttributes(type).forEach(attribute -> keyAttributes.add(attribute.getName()));
            boolean businessKey = hasReportKey(type);
            Defaults defaults = defaults(type);
            List<ColumnModel> columns = new ArrayList<>(key);
            for (SingularAttribute<? super E, ?> attribute : ordered(type)) {
                if (keyAttributes.contains(attribute.getName()) || (businessKey && attribute.isId())) {
                    continue;
                }
                columns.addAll(columnsOf(type.getName(), attribute, defaults));
            }
            List<String> names = columns.stream().map(ColumnModel::name).toList();
            names.stream()
                    .filter(name -> names.indexOf(name) != names.lastIndexOf(name))
                    .distinct()
                    .forEach(name -> violations.add(type.getName() + ": two columns named " + name));
            return new Table<>(reportName(type), type.getName(), type.getJavaType(), columns, key.size());
        }

        /** The key columns of an entity (reported or only referenced), memoized; empty after a violation. */
        private List<ColumnModel> keyOf(EntityType<?> type) {
            Class<?> javaType = type.getJavaType();
            List<ColumnModel> known = keys.get(javaType);
            if (known != null) {
                return known;
            }
            if (!resolving.add(javaType)) {
                violations.add("the keys form a cycle: "
                        + resolving.stream().map(Class::getSimpleName).toList() + " → " + javaType.getSimpleName());
                return List.of();
            }
            try {
                List<SingularAttribute<?, ?>> attributes = keyAttributes(type);
                if (attributes.isEmpty()) {
                    violations.add(type.getName() + " has neither a @ReportKey nor an @Id");
                    keys.put(javaType, List.of());
                    return List.of();
                }
                Defaults defaults = defaults(type);
                List<ColumnModel> columns = new ArrayList<>();
                for (SingularAttribute<?, ?> attribute : attributes) {
                    List<ColumnModel> part = columnsOf(type.getName(), attribute, defaults);
                    if (part.isEmpty()) {
                        violations.add(type.getName() + "." + attribute.getName() + " cannot be a key attribute");
                    }
                    part.forEach(column -> columns.add(column.asKey()));
                }
                List<ColumnModel> result = List.copyOf(columns);
                keys.put(javaType, result);
                return result;
            } finally {
                resolving.remove(javaType);
            }
        }

        /** The {@link ReportKey} attributes, otherwise the {@code @Id} attributes, in declaration order. */
        private List<SingularAttribute<?, ?>> keyAttributes(EntityType<?> type) {
            List<SingularAttribute<?, ?>> marked = new ArrayList<>();
            List<SingularAttribute<?, ?>> ids = new ArrayList<>();
            for (SingularAttribute<?, ?> attribute : ordered(type)) {
                if (annotated(attribute, ReportKey.class)) {
                    marked.add(attribute);
                } else if (attribute.isId()) {
                    ids.add(attribute);
                }
            }
            if (!marked.isEmpty()) {
                return marked;
            }
            if (ids.isEmpty() && !type.hasSingleIdAttribute()) {
                ids.addAll(sorted(type.getJavaType(), new ArrayList<>(type.getIdClassAttributes())));
            }
            return ids;
        }

        private boolean hasReportKey(EntityType<?> type) {
            return type.getSingularAttributes().stream().anyMatch(attribute -> annotated(attribute, ReportKey.class));
        }

        /**
         * The columns of one attribute: none, one or (an embedded value) several.
         *
         * @param defaults what the entity's {@link Reported} gives its attributes
         */
        private List<ColumnModel> columnsOf(String entity, SingularAttribute<?, ?> attribute, Defaults defaults) {
            if (attribute.isVersion() || annotated(attribute, NotReported.class)) {
                return List.of();
            }
            Function<Object, Object> read = reader(entity, attribute);
            if (read == null) {
                return List.of();
            }
            String name = attribute.getName();
            String column = entity + "." + name;
            PersistentAttributeType kind = attribute.getPersistentAttributeType();
            boolean reference = kind == PersistentAttributeType.MANY_TO_ONE || kind == PersistentAttributeType.ONE_TO_ONE;
            if (reference && inverseOneToOne(attribute)) {
                return List.of();
            }
            String nullText = nullText(attribute, defaults);
            Converter own = attributeConverter(column, attribute);
            if (own != null) {
                if (!reference && kind != PersistentAttributeType.BASIC && kind != PersistentAttributeType.EMBEDDED) {
                    violations.add(column + " is a " + kind + " attribute, which a snapshot cannot read");
                    return List.of();
                }
                Function<Object, String> convert = own.function(column, nullText);
                Function<Object, Object> value = reference ? entry -> Hibernate.unproxy(read.apply(entry)) : read;
                return List.of(new ColumnModel(
                        name, false, entry -> convert.apply(value.apply(entry)), reference ? null : convert));
            }
            return switch (kind) {
                case BASIC -> {
                    Converter converter =
                            defaults.converter() != null && defaults.converter().accepts(attribute.getJavaType())
                                    ? defaults.converter()
                                    : DEFAULT;
                    Function<Object, String> convert = converter.function(column, nullText);
                    yield List.of(new ColumnModel(name, false, entry -> convert.apply(read.apply(entry)), convert));
                }
                case EMBEDDED -> {
                    EmbeddableType<?> embeddable = (EmbeddableType<?>) attribute.getType();
                    List<ColumnModel> columns = new ArrayList<>();
                    for (SingularAttribute<?, ?> part : ordered(embeddable)) {
                        columnsOf(entity, part, defaults)
                                .forEach(child -> columns.add(child.under(name, read, nullText)));
                    }
                    yield columns;
                }
                case MANY_TO_ONE, ONE_TO_ONE -> {
                    EntityType<?> target = metamodel.entity(attribute.getJavaType());
                    Function<Object, String> key = keyText(target);
                    yield key == null ? List.of() : List.of(new ColumnModel(name, false, entry -> {
                        Object referenced = read.apply(entry);
                        return referenced == null ? nullText : key.apply(referenced);
                    }, null));
                }
                default -> {
                    violations.add(column + " is a " + kind + " attribute, which a snapshot cannot read");
                    yield List.of();
                }
            };
        }

        /**
         * The key text of a referenced entry: a single basic key column is read from an uninitialised proxy's id without
         * loading it (when it is the {@code @Id}), every other key from the loaded entry.
         */
        private Function<Object, String> keyText(EntityType<?> target) {
            List<ColumnModel> key = keyOf(target);
            if (key.isEmpty()) {
                return null;
            }
            ColumnModel single = key.getFirst();
            boolean plainId = key.size() == 1
                    && single.converter() != null
                    && !hasReportKey(target)
                    && target.hasSingleIdAttribute()
                    && target.getIdType().getPersistenceType() == jakarta.persistence.metamodel.Type.PersistenceType.BASIC;
            return reference -> {
                if (reference == null) {
                    return DefaultReportConverter.NULL;
                }
                LazyInitializer lazy = HibernateProxy.extractLazyInitializer(reference);
                if (plainId && lazy != null) {
                    return single.converter().apply(lazy.getInternalIdentifier());
                }
                Object entry = Hibernate.unproxy(reference);
                if (key.size() == 1) {
                    return single.reader().apply(entry);
                }
                List<String> parts = new ArrayList<>(key.size());
                key.forEach(column -> parts.add(column.reader().apply(entry)));
                return String.join("|", parts);
            };
        }

        /** What the entity's {@link Reported} (of a referenced entity: if it has one) gives its attributes. */
        private Defaults defaults(EntityType<?> type) {
            Reported reported = reported(type.getJavaType());
            if (reported == null) {
                return new Defaults(null, DefaultReportConverter.NULL);
            }
            Converter converter = reported.converter() == DefaultReportConverter.class
                    ? null
                    : converter(type.getName(), reported.converter());
            return new Defaults(converter, reported.nullText());
        }

        /** The attribute's null text if it sets one other than the default, otherwise the entity's. */
        private static String nullText(Attribute<?, ?> attribute, Defaults defaults) {
            Reported reported = annotation(attribute, Reported.class);
            return reported == null || reported.nullText().equals(DefaultReportConverter.NULL)
                    ? defaults.nullText()
                    : reported.nullText();
        }

        /**
         * The attribute's own converter, or {@code null} for none; checks the annotation's other attributes and that
         * the converter accepts the attribute's type.
         */
        private Converter attributeConverter(String column, Attribute<?, ?> attribute) {
            Reported reported = annotation(attribute, Reported.class);
            if (reported == null) {
                return null;
            }
            if (!reported.name().isEmpty() || reported.order() != 0) {
                violations.add(column + ": only the converter of @Reported applies to an attribute");
            }
            if (reported.converter() == DefaultReportConverter.class) {
                return null;
            }
            Converter converter = converter(column, reported.converter());
            if (converter != null && !converter.accepts(attribute.getJavaType())) {
                violations.add(column + ": the converter " + reported.converter().getName() + " accepts "
                        + converter.accepts().getName() + ", not " + attribute.getJavaType().getName());
                return null;
            }
            return converter;
        }

        /** One instance per converter class; {@code null} after a violation. */
        @SuppressWarnings("unchecked")
        private Converter converter(String usedBy, Class<?> type) {
            Converter known = converters.get(type);
            if (known != null) {
                return known;
            }
            try {
                Constructor<?> constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                Converter converter =
                        new Converter((ReportConverter<Object>) constructor.newInstance(), acceptedType(type));
                converters.put(type, converter);
                return converter;
            } catch (NoSuchMethodException e) {
                violations.add(usedBy + ": the converter " + type.getName() + " has no constructor without arguments");
            } catch (ReflectiveOperationException | RuntimeException e) {
                Throwable cause = e instanceof InvocationTargetException invocation ? invocation.getCause() : e;
                violations.add(usedBy + ": the converter " + type.getName() + " cannot be created: " + cause);
            }
            return null;
        }

        /** The class of the type argument of {@link ReportConverter} the converter class binds ({@code Object} if none). */
        static Class<?> acceptedType(Class<?> converter) {
            Type accepted = typeArgument(converter, new HashMap<>());
            return accepted == null ? Object.class : erasure(accepted);
        }

        private static Type typeArgument(Type type, Map<TypeVariable<?>, Type> bindings) {
            Class<?> raw = erasure(type);
            if (raw == null) {
                return null;
            }
            Map<TypeVariable<?>, Type> scope = new HashMap<>(bindings);
            if (type instanceof ParameterizedType parameterized) {
                TypeVariable<?>[] variables = raw.getTypeParameters();
                Type[] arguments = parameterized.getActualTypeArguments();
                for (int i = 0; i < variables.length; i++) {
                    scope.put(variables[i], resolve(arguments[i], bindings));
                }
            }
            if (raw == ReportConverter.class) {
                return scope.get(ReportConverter.class.getTypeParameters()[0]);
            }
            List<Type> supertypes = new ArrayList<>(List.of(raw.getGenericInterfaces()));
            if (raw.getGenericSuperclass() != null) {
                supertypes.add(raw.getGenericSuperclass());
            }
            for (Type supertype : supertypes) {
                Type found = typeArgument(supertype, scope);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        private static Type resolve(Type type, Map<TypeVariable<?>, Type> bindings) {
            return type instanceof TypeVariable<?> variable ? bindings.getOrDefault(variable, variable) : type;
        }

        private static Class<?> erasure(Type type) {
            if (type instanceof Class<?> raw) {
                return raw;
            }
            if (type instanceof ParameterizedType parameterized) {
                return (Class<?>) parameterized.getRawType();
            }
            if (type instanceof TypeVariable<?> variable) {
                Type[] bounds = variable.getBounds();
                return bounds.length == 0 ? Object.class : erasure(bounds[0]);
            }
            return Object.class;
        }

        /** Reads the attribute's value by its field or getter; {@code null} after a violation. */
        private Function<Object, Object> reader(String entity, Attribute<?, ?> attribute) {
            Member member = attribute.getJavaMember();
            if (!(member instanceof Field) && !(member instanceof Method)) {
                member = field(attribute.getDeclaringType().getJavaType(), attribute.getName());
            }
            if (member instanceof Field field) {
                field.setAccessible(true);
                return entry -> {
                    try {
                        return field.get(entry);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(entity + "." + field.getName() + " cannot be read", e);
                    }
                };
            }
            if (member instanceof Method method) {
                method.setAccessible(true);
                return entry -> {
                    try {
                        return method.invoke(entry);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(entity + "." + method.getName() + " cannot be read", e);
                    } catch (InvocationTargetException e) {
                        throw new IllegalStateException(entity + "." + method.getName() + " failed", e.getCause());
                    }
                };
            }
            violations.add(entity + "." + attribute.getName() + " is mapped neither by a field nor by a getter");
            return null;
        }

        private static boolean inverseOneToOne(Attribute<?, ?> attribute) {
            OneToOne oneToOne = annotation(attribute, OneToOne.class);
            return oneToOne != null && !oneToOne.mappedBy().isEmpty();
        }

        private static boolean annotated(Attribute<?, ?> attribute, Class<? extends Annotation> annotation) {
            return annotation(attribute, annotation) != null;
        }

        /** The annotation on the attribute's member or, for the other access type, on its field. */
        private static <A extends Annotation> A annotation(Attribute<?, ?> attribute, Class<A> annotation) {
            if (attribute.getJavaMember() instanceof AnnotatedElement element) {
                A found = element.getAnnotation(annotation);
                if (found != null) {
                    return found;
                }
            }
            Field field = field(attribute.getDeclaringType().getJavaType(), attribute.getName());
            return field == null ? null : field.getAnnotation(annotation);
        }

        /** The managed type's singular attributes in declaration order of their fields (super classes first). */
        private static <X> List<SingularAttribute<? super X, ?>> ordered(ManagedType<X> type) {
            return sorted(type.getJavaType(), new ArrayList<>(type.getSingularAttributes()));
        }

        private static <A extends Attribute<?, ?>> List<A> sorted(Class<?> type, List<A> attributes) {
            List<String> order = fields(type).stream().map(Field::getName).toList();
            attributes.sort(Comparator.<A>comparingInt(attribute -> {
                        int index = order.indexOf(attribute.getName());
                        return index < 0 ? Integer.MAX_VALUE : index;
                    })
                    .thenComparing(Attribute::getName));
            return attributes;
        }

        /** The declared fields of the class and its super classes, super classes first. */
        private static List<Field> fields(Class<?> type) {
            List<Class<?>> hierarchy = new ArrayList<>();
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                hierarchy.addFirst(current);
            }
            List<Field> fields = new ArrayList<>();
            hierarchy.forEach(current -> fields.addAll(List.of(current.getDeclaredFields())));
            return fields;
        }

        private static Field field(Class<?> type, String name) {
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.getName().equals(name)) {
                        return field;
                    }
                }
            }
            return null;
        }

        /** The class-level {@link Reported} of the entity class or, for an unannotated subclass, of its reported super class. */
        private static Reported reported(Class<?> type) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                Reported reported = current.getAnnotation(Reported.class);
                if (reported != null) {
                    return reported;
                }
            }
            return null;
        }

        private static String reportName(EntityType<?> type) {
            String name = reported(type.getJavaType()).name();
            return name.isBlank() ? type.getName() : name;
        }
    }
}
