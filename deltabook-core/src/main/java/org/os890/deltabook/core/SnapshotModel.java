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
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Arrays;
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
import java.util.stream.Stream;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType;
import jakarta.persistence.metamodel.EmbeddableType;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.MapAttribute;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;

import org.os890.deltabook.api.DefaultReportConverter;
import org.os890.deltabook.api.NotReported;
import org.os890.deltabook.api.ReportConverter;
import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/**
 * What a snapshot holds of every {@link Reported} entity, derived once from the JPA metamodel (no list of entities or
 * columns is handed in). Only the JPA API is used: a snapshot is a projection query per table ({@link Snapshots}).
 *
 * <ul>
 *   <li>The tables: the metamodel's entities with a class-level {@link Reported}, ordered by {@link Reported#order()},
 *       then by name; a table's name is {@link Reported#name()} or the JPA entity name.
 *   <li>The key columns: the attributes with {@link ReportKey}, otherwise the {@code @Id} (an {@code @EmbeddedId} or
 *       {@code @IdClass} gives several key columns).
 *   <li>The column order: within the key columns and within the others, the attributes with {@code @Reported(order)}
 *       first, ascending, then the others in declaration order (super classes first); scoped to the entity class
 *       (and, for an embedded value, to its embeddable). A column's name is {@code @Reported(name)} or the attribute's.
 *   <li>The other columns: the singular persistent attributes, but {@code @Version} attributes, attributes with {@link
 *       NotReported}, the inverse side of a one-to-one and, when the entity has a {@link ReportKey}, its {@code @Id}.
 *       An embedded value is flattened ({@code embedded.attribute}); a to-one reference is the referenced entry's key
 *       (its key parts joined by {@code |}, read through a left join).
 *   <li>A value: its text by the attribute's {@link ReportConverter} ({@code @Reported(converter = …)} on the
 *       attribute, else the entity's converter if it accepts the attribute's type, else {@link
 *       DefaultReportConverter}). An attribute with a converter of its own is one column, also a reference (the
 *       converter gets the referenced entity, which the query loads) or an embedded value. {@code null} (also a missing
 *       reference or embedded value, or a converter's {@code null} result) is the attribute's {@link
 *       Reported#nullText()}, else the entity's, by default {@value DefaultReportConverter#NULL}.
 * </ul>
 *
 * <p>Every problem fails {@link #of} with all of them, so a misconfigured entity is found at the first snapshot (or
 * at startup, with the CDI integration).
 *
 * @param tables one table per reported entity, in report order
 */
public record SnapshotModel(List<Table<?>> tables) {

    public SnapshotModel {
        tables = List.copyOf(tables);
    }

    /**
     * A step of a path from an entity: an attribute; a to-one association is left-joined.
     *
     * @param attribute the attribute's name
     * @param join whether the attribute is an association to join
     */
    public record Step(String attribute, boolean join) {

        public Step {
            Objects.requireNonNull(attribute, "attribute");
        }
    }

    /**
     * A value the snapshot query of a table selects: a path from the table's entity. Its last step is a join when the
     * referenced entity itself is selected; no step is the table's entity itself.
     *
     * @param steps the path
     */
    public record Selection(List<Step> steps) {

        /** The table's entity itself. */
        public static final Selection ENTITY = new Selection(List.of());

        public Selection {
            steps = List.copyOf(steps);
        }

        static Selection of(Step step) {
            return new Selection(List.of(step));
        }

        Selection under(Step first) {
            List<Step> path = new ArrayList<>();
            path.add(first);
            path.addAll(steps);
            return new Selection(path);
        }
    }

    /**
     * A column of a table: the values it selects and its text from them.
     *
     * @param name the column's name
     * @param key whether the column is part of the key
     * @param selections the values the query selects for the column (relative to the column's entity)
     * @param text the column's text from the selected values, in selection order
     */
    public record ColumnModel(
            String name,
            boolean key,
            List<Selection> selections,
            Function<Object[], String> text,
            CollectionModel collection) {

        public ColumnModel {
            Objects.requireNonNull(name, "name");
            selections = List.copyOf(selections);
            Objects.requireNonNull(text, "text");
        }

        /** A column of selected values (no collection). */
        public ColumnModel(String name, boolean key, List<Selection> selections, Function<Object[], String> text) {
            this(name, key, selections, text, null);
        }

        /** The same column, reached through the step. */
        ColumnModel under(Step step) {
            List<Selection> moved = selections.stream().map(selection -> selection.under(step)).toList();
            return new ColumnModel(name, key, moved, text);
        }

        /** The same column, its text {@code nullText} when the guard (one more selection) is {@code null}. */
        ColumnModel guarded(Selection guard, String nullText) {
            List<Selection> all = new ArrayList<>(selections);
            all.add(guard);
            int count = selections.size();
            return new ColumnModel(
                    name,
                    key,
                    all,
                    values -> values[count] == null ? nullText : text.apply(Arrays.copyOf(values, count)));
        }

        ColumnModel named(String prefix) {
            return new ColumnModel(prefix + "." + name, key, selections, text);
        }

        ColumnModel asKey() {
            return new ColumnModel(name, true, selections, text);
        }
    }

    /**
     * The collection of a column ({@code @Reported} on a collection attribute): read by a query of its own that joins
     * the collection; the column's text is the elements' texts, {@code [a, b]}, sorted, or in list order for a list
     * with an {@code @OrderColumn}.
     *
     * @param attribute the collection attribute
     * @param indexed whether the elements keep the list's order
     * @param elements the values the query selects per element (relative to the element)
     * @param text the element's text from its selected values
     */
    public record CollectionModel(
            String attribute, boolean indexed, List<Selection> elements, Function<Object[], String> text) {

        public CollectionModel {
            Objects.requireNonNull(attribute, "attribute");
            elements = List.copyOf(elements);
            Objects.requireNonNull(text, "text");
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
     * @param typed whether a reported subclass has a table of its own (the query then selects each entry's type)
     */
    public record Table<E>(
            String name, String jpaName, Class<E> type, List<ColumnModel> columns, int keyColumns, boolean typed) {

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

        /** The key of the entry whose values are given: the values of the key columns. */
        public Key keyOf(List<String> values) {
            return Key.of(values.subList(0, keyColumns));
        }

        /**
         * Whether an entry of the class belongs to this table: its nearest {@link Reported} class is this table's (a
         * reported subclass has a table of its own, a polymorphic query of this table also returns its entries).
         */
        public boolean owns(Class<?> entryType) {
            Class<?> type = entryType;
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
     *     tables or two columns of the same name, a converter that does not accept its attribute's type or cannot be
     *     created, two attributes of a class with the same order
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

        private final Set<String> violations = new LinkedHashSet<>();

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
            List<Class<?>> reportedTypes =
                    reported.stream().<Class<?>>map(EntityType::getJavaType).toList();
            List<Table<?>> tables = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (EntityType<?> type : reported) {
                Table<?> table = table(type, reportedTypes);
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

        private <E> Table<E> table(EntityType<E> type, List<Class<?>> reportedTypes) {
            List<ColumnModel> key = keyOf(type);
            if (key.isEmpty()) {
                return null;
            }
            Set<String> keyAttributes = new HashSet<>();
            keyAttributes(type).forEach(attribute -> keyAttributes.add(attribute.getName()));
            boolean businessKey = hasReportKey(type);
            Defaults defaults = defaults(type);
            List<ColumnModel> columns = new ArrayList<>(key);
            List<Attribute<? super E, ?>> attributes = new ArrayList<>(type.getSingularAttributes());
            type.getPluralAttributes().stream()
                    .filter(attribute -> annotated(attribute, Reported.class))
                    .forEach(attributes::add);
            for (Attribute<? super E, ?> attribute : sorted(type.getJavaType(), attributes)) {
                if (attribute instanceof PluralAttribute<?, ?, ?> collection) {
                    ColumnModel column = collectionColumn(type.getName(), collection, defaults);
                    if (column != null) {
                        columns.add(column);
                    }
                    continue;
                }
                SingularAttribute<? super E, ?> singular = (SingularAttribute<? super E, ?>) attribute;
                if (keyAttributes.contains(singular.getName()) || (businessKey && singular.isId())) {
                    continue;
                }
                columns.addAll(columnsOf(type.getName(), singular, defaults));
            }
            List<String> names = columns.stream().map(ColumnModel::name).toList();
            names.stream()
                    .filter(name -> names.indexOf(name) != names.lastIndexOf(name))
                    .distinct()
                    .forEach(name -> violations.add(type.getName() + ": two columns named " + name));
            Class<E> javaType = type.getJavaType();
            boolean typed = reportedTypes.stream()
                    .anyMatch(other -> other != javaType && javaType.isAssignableFrom(other));
            return new Table<>(reportName(type), type.getName(), javaType, columns, key.size(), typed);
        }

        /**
         * The key columns of an entity (reported or only referenced), relative to it, memoized; empty after a
         * violation.
         */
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

        /** The {@link ReportKey} attributes, otherwise the {@code @Id} attributes, in column order. */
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
         * The columns of one attribute, relative to its owner (an entity or an embeddable): none, one or (an embedded
         * value) several.
         *
         * @param defaults what the entity's {@link Reported} gives its attributes
         */
        private List<ColumnModel> columnsOf(String entity, SingularAttribute<?, ?> attribute, Defaults defaults) {
            if (attribute.isVersion() || annotated(attribute, NotReported.class)) {
                return List.of();
            }
            String name = columnName(attribute);
            String column = entity + "." + attribute.getName();
            PersistentAttributeType kind = attribute.getPersistentAttributeType();
            boolean reference =
                    kind == PersistentAttributeType.MANY_TO_ONE || kind == PersistentAttributeType.ONE_TO_ONE;
            if (reference && inverseOneToOne(attribute)) {
                return List.of();
            }
            if (!reference && kind != PersistentAttributeType.BASIC && kind != PersistentAttributeType.EMBEDDED) {
                violations.add(column + " is a " + kind + " attribute, which a snapshot cannot read");
                return List.of();
            }
            String nullText = nullText(attribute, defaults);
            Step step = new Step(attribute.getName(), reference);
            Converter own = attributeConverter(column, attribute);
            if (own != null) {
                // one column: the attribute's value (for a reference: the referenced entity)
                return List.of(single(name, step, own.function(column, nullText)));
            }
            return switch (kind) {
                case BASIC -> {
                    Converter converter =
                            defaults.converter() != null && defaults.converter().accepts(attribute.getJavaType())
                                    ? defaults.converter()
                                    : DEFAULT;
                    yield List.of(single(name, step, converter.function(column, nullText)));
                }
                case EMBEDDED -> {
                    EmbeddableType<?> embeddable = (EmbeddableType<?>) attribute.getType();
                    embeddable.getPluralAttributes().stream()
                            .filter(part -> annotated(part, Reported.class))
                            .forEach(part -> violations.add(column + "." + part.getName()
                                    + " is a collection in an embeddable, which a snapshot cannot read"));
                    List<ColumnModel> columns = new ArrayList<>();
                    for (SingularAttribute<?, ?> part : ordered(embeddable)) {
                        columnsOf(entity, part, defaults).forEach(child -> columns.add(
                                child.under(step).named(name).guarded(Selection.of(step), nullText)));
                    }
                    yield columns;
                }
                default -> {
                    EntityType<?> target = metamodel.entity(attribute.getJavaType());
                    List<ColumnModel> key = keyOf(target);
                    yield key.isEmpty() ? List.of() : List.of(referenceColumn(name, step, key, nullText));
                }
            };
        }

        /**
         * The column of a collection attribute with {@code @Reported}; {@code null} after a violation. An element is
         * its text by the attribute's converter (checked against the element type), else the entity's, else the
         * default; without a converter an embeddable element is its attributes' texts and an entity its key, each
         * joined by {@code |}.
         */
        private ColumnModel collectionColumn(String entity, PluralAttribute<?, ?, ?> attribute, Defaults defaults) {
            String column = entity + "." + attribute.getName();
            if (attribute instanceof MapAttribute<?, ?, ?>) {
                violations.add(column + " is a map, which a snapshot cannot read");
                return null;
            }
            if (annotated(attribute, ReportKey.class)) {
                violations.add(column + " is a collection, which cannot be a key attribute");
                return null;
            }
            String nullText = nullText(attribute, defaults);
            Class<?> elementType = attribute.getElementType().getJavaType();
            Converter own = attributeConverter(column, attribute, elementType);
            List<Selection> elements;
            Function<Object[], String> text;
            if (own != null) {
                Function<Object, String> convert = own.function(column, nullText);
                elements = List.of(Selection.ENTITY);
                text = values -> convert.apply(values[0]);
            } else {
                switch (attribute.getElementType().getPersistenceType()) {
                    case BASIC -> {
                        Converter converter = defaults.converter() != null && defaults.converter().accepts(elementType)
                                ? defaults.converter()
                                : DEFAULT;
                        Function<Object, String> convert = converter.function(column, nullText);
                        elements = List.of(Selection.ENTITY);
                        text = values -> convert.apply(values[0]);
                    }
                    case EMBEDDABLE -> {
                        List<ColumnModel> parts = new ArrayList<>();
                        for (SingularAttribute<?, ?> part : ordered((EmbeddableType<?>) attribute.getElementType())) {
                            parts.addAll(columnsOf(entity, part, defaults));
                        }
                        elements = selectionsOf(parts);
                        text = joined(parts, null);
                    }
                    default -> {
                        List<ColumnModel> key = keyOf(metamodel.entity(elementType));
                        if (key.isEmpty()) {
                            return null;
                        }
                        elements = selectionsOf(key);
                        text = joined(key, null);
                    }
                }
            }
            boolean indexed = attribute.getCollectionType() == PluralAttribute.CollectionType.LIST
                    && annotated(attribute, OrderColumn.class);
            return new ColumnModel(
                    columnName(attribute),
                    false,
                    List.of(),
                    values -> {
                        throw new IllegalStateException(column + " is read by a query of its own");
                    },
                    new CollectionModel(attribute.getName(), indexed, elements, text));
        }

        private static List<Selection> selectionsOf(List<ColumnModel> parts) {
            return parts.stream().flatMap(part -> part.selections().stream()).toList();
        }

        /**
         * The texts of the parts from their values, joined by {@code |}; {@code nullText} when every value is
         * {@code null} (unless it is {@code null} itself).
         */
        private static Function<Object[], String> joined(List<ColumnModel> parts, String nullText) {
            return values -> {
                if (nullText != null && Stream.of(values).allMatch(Objects::isNull)) {
                    return nullText;
                }
                List<String> texts = new ArrayList<>(parts.size());
                int offset = 0;
                for (ColumnModel part : parts) {
                    int count = part.selections().size();
                    texts.add(part.text().apply(Arrays.copyOfRange(values, offset, offset + count)));
                    offset += count;
                }
                return String.join("|", texts);
            };
        }

        /** A column of one selected value. */
        private static ColumnModel single(String name, Step step, Function<Object, String> convert) {
            return new ColumnModel(name, false, List.of(Selection.of(step)), values -> convert.apply(values[0]));
        }

        /**
         * A reference without a converter: the referenced entry's key parts (through the join), joined by {@code |}.
         */
        private static ColumnModel referenceColumn(String name, Step step, List<ColumnModel> key, String nullText) {
            List<ColumnModel> parts = key.stream().map(part -> part.under(step)).toList();
            return new ColumnModel(name, false, selectionsOf(parts), joined(parts, nullText));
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

        /** The attribute's own converter, or {@code null} for none; checks that it accepts the attribute's type. */
        private Converter attributeConverter(String column, Attribute<?, ?> attribute) {
            return attributeConverter(column, attribute, attribute.getJavaType());
        }

        /** The attribute's own converter for values of the type (of a collection: its elements), or {@code null}. */
        private Converter attributeConverter(String column, Attribute<?, ?> attribute, Class<?> valueType) {
            Reported reported = annotation(attribute, Reported.class);
            if (reported == null || reported.converter() == DefaultReportConverter.class) {
                return null;
            }
            Converter converter = converter(column, reported.converter());
            if (converter != null && !converter.accepts(valueType)) {
                violations.add(column + ": the converter " + reported.converter().getName() + " accepts "
                        + converter.accepts().getName() + ", not " + valueType.getName());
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

        /**
         * The class of the type argument of {@link ReportConverter} the converter class binds ({@code Object} if none).
         */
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

        /** The managed type's singular attributes in column order ({@link #sorted}). */
        private <X> List<SingularAttribute<? super X, ?>> ordered(ManagedType<X> type) {
            return sorted(type.getJavaType(), new ArrayList<>(type.getSingularAttributes()));
        }

        /**
         * The attributes in column order, scoped to the class: the ones with an {@link Reported#order()} first,
         * ascending, then the others in declaration order of their fields (super classes first). Two attributes of the
         * class with the same order are a violation.
         */
        private <A extends Attribute<?, ?>> List<A> sorted(Class<?> type, List<A> attributes) {
            List<String> declared = fields(type).stream().map(Field::getName).toList();
            attributes.sort(Comparator.<A>comparingInt(attribute -> {
                        int index = declared.indexOf(attribute.getName());
                        return index < 0 ? Integer.MAX_VALUE : index;
                    })
                    .thenComparing(Attribute::getName));
            Map<Integer, String> orders = new HashMap<>();
            for (A attribute : attributes) {
                int order = order(attribute);
                String other = order == 0 ? null : orders.putIfAbsent(order, attribute.getName());
                if (other != null) {
                    violations.add(type.getSimpleName() + ": " + other + " and " + attribute.getName()
                            + " have the same order " + order);
                }
            }
            List<A> arranged = new ArrayList<>(attributes.stream()
                    .filter(attribute -> order(attribute) != 0)
                    .sorted(Comparator.comparingInt(Builder::order))
                    .toList());
            attributes.stream().filter(attribute -> order(attribute) == 0).forEach(arranged::add);
            return arranged;
        }

        /** The attribute's {@link Reported#order()}, 0 for none. */
        private static int order(Attribute<?, ?> attribute) {
            Reported reported = annotation(attribute, Reported.class);
            return reported == null ? 0 : reported.order();
        }

        /** The attribute's {@link Reported#name()}, else its name. */
        private static String columnName(Attribute<?, ?> attribute) {
            Reported reported = annotation(attribute, Reported.class);
            return reported == null || reported.name().isBlank() ? attribute.getName() : reported.name();
        }

        /** The declared fields of the class and its super classes, super classes first. */
        private static List<Field> fields(Class<?> type) {
            List<Class<?>> hierarchy = new ArrayList<>();
            for (Class<?> current = type;
                    current != null && current != Object.class;
                    current = current.getSuperclass()) {
                hierarchy.addFirst(current);
            }
            List<Field> fields = new ArrayList<>();
            hierarchy.forEach(current -> fields.addAll(List.of(current.getDeclaredFields())));
            return fields;
        }

        private static Field field(Class<?> type, String name) {
            for (Class<?> current = type;
                    current != null && current != Object.class;
                    current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.getName().equals(name)) {
                        return field;
                    }
                }
            }
            return null;
        }

        /**
         * The class-level {@link Reported} of the entity class or, for an unannotated subclass, of its reported super
         * class.
         */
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
