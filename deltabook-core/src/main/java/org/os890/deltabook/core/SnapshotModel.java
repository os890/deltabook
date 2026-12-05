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

import java.lang.invoke.MethodType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
import jakarta.persistence.metamodel.Type.PersistenceType;

import org.os890.deltabook.api.DefaultReportConverter;
import org.os890.deltabook.api.ReportConverter;
import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/**
 * What a snapshot holds of every {@link Reported} entity, derived once from the JPA metamodel (no list of entities or
 * columns is handed in). Only the JPA API is used: a snapshot is a projection query per table ({@link Snapshots}).
 *
 * <ul>
 *   <li>The tables: the metamodel's entities with a class-level {@link Reported}, ordered by {@link Reported#order()},
 *       then by name; a table's name is {@link Reported#name()} or the JPA entity name, its group {@link
 *       Reported#group()} or the entity class.
 *   <li>The key columns: the attributes with {@link ReportKey}, otherwise the {@code @Id} (an {@code @EmbeddedId} or
 *       {@code @IdClass} gives several key columns).
 *   <li>The own columns: the attributes with a {@link Reported} without a group and without {@code follow = true}
 *       (one with it only follows the relationship). An embedded value is flattened ({@code
 *       embedded.attribute}, every attribute of the embeddable); a to-one reference is the referenced entry's key (its
 *       key parts joined by {@code |}, read through a left join); a collection is its elements' texts ({@code [a,
 *       b]}, read by a query of its own).
 *   <li>The column order: within the key columns and within the own columns, the attributes with {@code
 *       @Reported(order)} first, ascending, then the others in declaration order (super classes first); scoped to the
 *       entity class (and, for an embedded value, to its embeddable). A column's name is {@code @Reported(name)} or the
 *       attribute's.
 *   <li>The added columns, after the own ones: the attributes of other entities with {@code @Reported(group = …)} of
 *       the table's group, reached along relationships with {@code @Reported(follow = true)} for the group (on the
 *       table's entity: without a group, too), in their direction, no entity twice. An entity's columns are added once,
 *       along its preferred path (the shortest; of equal ones: the first relationship in declaration order); an
 *       attribute with {@link Reported#useAsMultiColumn()} once per path. Each path is a block: an entity's blocks
 *       together, the entities in the order of their tables (unreported entities last), then by preferred path; within
 *       a block by {@code order}, then in declaration order. Along to-one relationships a column is one value; along a
 *       to-many relationship each column is the texts of every reached entry, {@code [a, b]}, in the order of their
 *       keys. A column's name is prefixed with the entity's JPA name with {@link Reported#addPrefix()}; a column per
 *       path, with several paths, with the entities along its path.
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
     * @param collection how a collection column is read (by a query of its own), or {@code null}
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

        /** The same column, reached through the step (a to-one association or an embedded value). */
        ColumnModel under(Step step) {
            List<Selection> moved = selections.stream().map(selection -> selection.under(step)).toList();
            return new ColumnModel(name, key, moved, text, collection == null ? null : collection.under(step));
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
            return renamed(prefix + "." + name);
        }

        ColumnModel renamed(String newName) {
            return new ColumnModel(newName, key, selections, text, collection);
        }

        ColumnModel asKey() {
            return new ColumnModel(name, true, selections, text, collection);
        }
    }

    /**
     * A join of a collection's query, from the table's entity towards the elements.
     *
     * @param attribute the attribute's name
     * @param plural whether it is a collection (an inner join; a to-one association is left-joined)
     */
    public record Join(String attribute, boolean plural) {

        public Join {
            Objects.requireNonNull(attribute, "attribute");
        }
    }

    /**
     * How a collection column is read: by a query of its own that joins the path to the elements; the column's text is
     * the elements' texts, {@code [a, b]}: sorted by their texts, by their order keys (dropping elements of the same
     * order key), or in list order for a list with an {@code @OrderColumn}.
     *
     * @param path the joins from the table's entity to the elements (at least one collection)
     * @param indexed whether the elements keep the list's order (a path of one list attribute)
     * @param elements the values the query selects per element (relative to the element)
     * @param text the element's text from its selected values
     * @param order the element's order key from its selected values, or {@code null} to sort by the texts
     */
    public record CollectionModel(
            List<Join> path,
            boolean indexed,
            List<Selection> elements,
            Function<Object[], String> text,
            Function<Object[], Key> order) {

        public CollectionModel {
            path = List.copyOf(path);
            if (path.stream().noneMatch(Join::plural)) {
                throw new IllegalArgumentException("a collection's path needs a collection: " + path);
            }
            elements = List.copyOf(elements);
            Objects.requireNonNull(text, "text");
        }

        /** The same collection, reached through the to-one step. */
        CollectionModel under(Step step) {
            List<Join> joins = new ArrayList<>();
            joins.add(new Join(step.attribute(), false));
            joins.addAll(path);
            return new CollectionModel(joins, false, elements, text, order);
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
            while (type != null && type.getDeclaredAnnotationsByType(Reported.class).length == 0) {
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
     *     created, two attributes of a class with the same order, an unknown or duplicate group, an added attribute
     *     without a followed path, a misplaced {@code addPrefix} or {@code follow}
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

    /**
     * What one {@link Reported} of an attribute sets for its column(s).
     *
     * @param name the column's name
     * @param converter the attribute's converter class, {@link DefaultReportConverter} for none
     * @param nullText the attribute's null text, or {@code null} for the entity's
     */
    private record Spec(String name, Class<?> converter, String nullText) {

        /**
         * The settings of the annotation (may be {@code null}), the ones it leaves unset from the fallback (the
         * attribute's annotation without a group, may be {@code null}).
         */
        static Spec of(Attribute<?, ?> attribute, Reported annotation, Reported fallback) {
            String name = attribute.getName();
            Class<?> converter = DefaultReportConverter.class;
            String nullText = null;
            for (Reported reported : Arrays.asList(fallback, annotation)) {
                if (reported == null) {
                    continue;
                }
                if (!reported.name().isBlank()) {
                    name = reported.name();
                }
                if (reported.converter() != DefaultReportConverter.class) {
                    converter = reported.converter();
                }
                if (!reported.nullText().equals(DefaultReportConverter.NULL)) {
                    nullText = reported.nullText();
                }
            }
            return new Spec(name, converter, nullText);
        }
    }

    /**
     * An attribute added to another entity's sheet.
     *
     * @param attribute the attribute
     * @param annotation its {@link Reported} with the sheet's group
     */
    private record Contribution(Attribute<?, ?> attribute, Reported annotation) {}

    /**
     * An entity reached from a table along followed relationships, with the attributes it adds to the table's sheet.
     *
     * @param source the entity
     * @param path the relationships from the table's entity to it
     * @param ranks the position of each relationship among its entity's attributes (declaration order)
     * @param contributions the attributes it adds
     */
    private record Reach(
            EntityType<?> source, List<Attribute<?, ?>> path, List<Integer> ranks, List<Contribution> contributions) {

        /** Shorter paths first, then by the declaration order of their relationships. */
        static final Comparator<Reach> PREFERRED = Comparator.<Reach>comparingInt(reach -> reach.path().size())
                .thenComparing(Reach::ranks, (left, right) -> {
                    for (int i = 0; i < Math.min(left.size(), right.size()); i++) {
                        int compared = Integer.compare(left.get(i), right.get(i));
                        if (compared != 0) {
                            return compared;
                        }
                    }
                    return Integer.compare(left.size(), right.size());
                });

        boolean toOne() {
            return path.stream().noneMatch(Attribute::isCollection);
        }
    }

    /** Derives the model; one per call of {@link #of}. */
    private static final class Builder {

        private static final Converter DEFAULT = new Converter(DefaultReportConverter.INSTANCE, Object.class);

        private final Metamodel metamodel;

        private final Set<String> violations = new LinkedHashSet<>();

        private final Map<Class<?>, List<ColumnModel>> keys = new HashMap<>();

        private final Set<Class<?>> resolving = new LinkedHashSet<>();

        private final Map<Class<?>, Converter> converters = new HashMap<>();

        /** The reported entity of each group. */
        private final Map<Class<?>, Class<?>> groups = new HashMap<>();

        /** The position of each reported entity class. */
        private final Map<Class<?>, Integer> positions = new HashMap<>();

        /** The added attributes ({@code Entity.attribute → group}) not yet reached by a table of their group. */
        private final Map<String, String> unreached = new LinkedHashMap<>();

        Builder(Metamodel metamodel) {
            this.metamodel = metamodel;
        }

        SnapshotModel build() {
            List<EntityType<?>> reported = metamodel.getEntities().stream()
                    .filter(type -> type.getJavaType() != null && classAnnotation(type.getJavaType()) != null)
                    .sorted(Comparator.<EntityType<?>>comparingInt(type -> reported(type.getJavaType()).order())
                            .thenComparing(Builder::reportName))
                    .toList();
            List<Class<?>> reportedTypes =
                    reported.stream().<Class<?>>map(EntityType::getJavaType).toList();
            for (EntityType<?> type : reported) {
                checkClass(type);
                positions.put(type.getJavaType(), positions.size());
                Class<?> group = groupOf(type.getJavaType());
                Class<?> other = groups.putIfAbsent(group, type.getJavaType());
                if (other != null) {
                    violations.add(type.getName() + ": the group " + group.getName() + " is already "
                            + other.getSimpleName() + "'s");
                }
            }
            for (ManagedType<?> type : metamodel.getManagedTypes()) {
                checkAttributes(type);
            }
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
            unreached.forEach((attribute, group) -> violations.add(attribute + ": no path from the entity of the group "
                    + group + " along relationships that follow it"));
            if (!violations.isEmpty()) {
                throw new IllegalStateException(
                        "the reported entities are not supported:\n  " + String.join("\n  ", violations));
            }
            return new SnapshotModel(tables);
        }

        /** The class-level {@link Reported}: exactly one, without {@code addPrefix} and {@code follow}. */
        private void checkClass(EntityType<?> type) {
            Reported[] annotations = type.getJavaType().getDeclaredAnnotationsByType(Reported.class);
            if (annotations.length > 1) {
                violations.add(type.getName() + " has " + annotations.length + " class-level @Reported, at most one");
            }
            Reported reported = annotations[0];
            if (reported.addPrefix() || reported.useAsMultiColumn() || reported.follow()) {
                violations.add(type.getName()
                        + ": addPrefix, useAsMultiColumn and follow are for attributes, not for the entity");
            }
        }

        /**
         * The attribute-level {@link Reported}s a managed type declares: at most one without a group and one per group;
         * {@code addPrefix} only with a group, {@code follow} only on a relationship and with known groups; groups of
         * reported entities, not the attribute's own; inside an embeddable neither of them. Registers the added
         * attributes, which must be reached by a table.
         */
        private void checkAttributes(ManagedType<?> type) {
            boolean embeddable = type.getPersistenceType() == PersistenceType.EMBEDDABLE;
            String owner = type instanceof EntityType<?> entity ? entity.getName() : type.getJavaType().getSimpleName();
            for (Attribute<?, ?> attribute : type.getDeclaredAttributes()) {
                Reported[] annotations = annotations(attribute);
                if (annotations.length == 0) {
                    continue;
                }
                String where = owner + "." + attribute.getName();
                Set<Class<?>> seen = new HashSet<>();
                Set<Class<?>> followed = new HashSet<>();
                for (Reported reported : annotations) {
                    if (reported.follow() && !embeddable) {
                        checkFollow(type, where, attribute, reported, followed);
                        continue;
                    }
                    if (!seen.add(reported.group())) {
                        violations.add(reported.group() == Void.class
                                ? where + " has two @Reported without a group"
                                : where + " has two @Reported with the group " + reported.group().getName());
                    }
                    if (embeddable && (reported.group() != Void.class || reported.addPrefix()
                            || reported.useAsMultiColumn()
                            || reported.follow())) {
                        violations.add(where + ": inside an embeddable, @Reported sets only name, order, converter"
                                + " and nullText");
                        continue;
                    }
                    if (reported.addPrefix() && reported.group() == Void.class) {
                        violations.add(where + ": addPrefix needs a group");
                    }
                    if (reported.useAsMultiColumn() && reported.group() == Void.class) {
                        violations.add(where + ": useAsMultiColumn needs a group");
                    }
                    if (reported.group() != Void.class) {
                        Class<?> sheet = groups.get(reported.group());
                        if (sheet == null) {
                            violations.add(where + ": no reported entity has the group " + reported.group().getName());
                        } else if (sheet.isAssignableFrom(type.getJavaType())
                                && groupOf(type.getJavaType()) == reported.group()) {
                            violations.add(where + " is added to its own entity's sheet: use @Reported without a"
                                    + " group");
                        } else {
                            unreached.put(where, reported.group().getName());
                        }
                    }
                }
            }
        }

        /**
         * A {@code @Reported(follow = true)}: on a relationship, setting nothing but the group, one per group; a group
         * of a reported entity, and without a group only on an entity with a sheet of its own.
         */
        private void checkFollow(
                ManagedType<?> type,
                String where,
                Attribute<?, ?> attribute,
                Reported reported,
                Set<Class<?>> followed) {
            if (!followed.add(reported.group())) {
                violations.add(reported.group() == Void.class
                        ? where + " has two @Reported(follow = true) without a group"
                        : where + " has two @Reported(follow = true) with the group " + reported.group().getName());
            }
            if (targetEntity(attribute) == null) {
                violations.add(where + ": follow is only for a relationship to an entity");
            }
            if (!onlyFollows(reported)) {
                violations.add(where + ": a @Reported(follow = true) only follows; name, order, converter, nullText,"
                        + " addPrefix and useAsMultiColumn belong to another @Reported");
            }
            if (reported.group() != Void.class && !groups.containsKey(reported.group())) {
                violations.add(where + ": no reported entity has the group " + reported.group().getName());
            }
            if (reported.group() == Void.class && type instanceof EntityType<?> entity
                    && !groups.containsKey(groupOf(entity.getJavaType()))) {
                violations.add(where + ": follow = true without a group is for its own entity's sheet, which "
                        + entity.getName() + " has not; set the group of the sheet to follow it for");
            }
        }

        private <E> Table<E> table(EntityType<E> type, List<Class<?>> reportedTypes) {
            List<ColumnModel> key = keyOf(type);
            if (key.isEmpty()) {
                return null;
            }
            Set<String> keyAttributes = new HashSet<>();
            keyAttributes(type).forEach(attribute -> keyAttributes.add(attribute.getName()));
            Defaults defaults = defaults(type);
            List<ColumnModel> columns = new ArrayList<>(key);
            List<Attribute<? super E, ?>> attributes = new ArrayList<>();
            type.getAttributes().stream()
                    .filter(attribute -> own(attribute) != null && !keyAttributes.contains(attribute.getName()))
                    .forEach(attributes::add);
            for (Attribute<? super E, ?> attribute : sorted(type.getJavaType(), attributes)) {
                Spec spec = Spec.of(attribute, own(attribute), null);
                if (attribute instanceof PluralAttribute<?, ?, ?> collection) {
                    ColumnModel column = collectionColumn(type.getName(), collection, defaults, spec);
                    if (column != null) {
                        columns.add(column);
                    }
                } else {
                    columns.addAll(columnsOf(type.getName(), (SingularAttribute<?, ?>) attribute, defaults, spec));
                }
            }
            columns.addAll(added(type));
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
         * The columns other entities add to the table's sheet: every entity reached along relationships that follow
         * the table's group, once, along its preferred path ({@link Reach#PREFERRED}); its attributes with {@link
         * Reported#useAsMultiColumn()} along every path.
         */
        private List<ColumnModel> added(EntityType<?> type) {
            Class<?> group = groupOf(type.getJavaType());
            List<Reach> reaches = new ArrayList<>();
            Set<Class<?>> visited = new HashSet<>();
            visited.add(type.getJavaType());
            walk(type, group, new ArrayDeque<>(), new ArrayDeque<>(), visited, reaches);
            Map<Class<?>, List<Reach>> bySource = new LinkedHashMap<>();
            reaches.forEach(reach -> bySource
                    .computeIfAbsent(reach.source().getJavaType(), ignored -> new ArrayList<>())
                    .add(reach));
            bySource.values().forEach(paths -> paths.sort(Reach.PREFERRED));
            List<List<Reach>> sources = new ArrayList<>(bySource.values());
            sources.sort(Comparator.<List<Reach>>comparingInt(paths ->
                            positions.getOrDefault(paths.getFirst().source().getJavaType(), Integer.MAX_VALUE))
                    .thenComparing(List::getFirst, Reach.PREFERRED));
            List<ColumnModel> columns = new ArrayList<>();
            for (List<Reach> paths : sources) {
                Map<Reach, String> prefixes = paths.size() > 1 ? prefixes(paths) : Map.of();
                for (int i = 0; i < paths.size(); i++) {
                    columns.addAll(block(type, paths.get(i), i > 0, prefixes.get(paths.get(i))));
                }
            }
            return columns;
        }

        /** Follows every relationship of the entity that follows the group, depth first, no entity twice. */
        private void walk(
                EntityType<?> at, Class<?> group, Deque<Attribute<?, ?>> path, Deque<Integer> ranks,
                Set<Class<?>> visited, List<Reach> reaches) {
            List<Attribute<?, ?>> attributes = declarationOrder(at);
            for (int rank = 0; rank < attributes.size(); rank++) {
                Attribute<?, ?> attribute = attributes.get(rank);
                EntityType<?> target = targetEntity(attribute);
                if (target == null || !follows(at, attribute, group) || visited.contains(target.getJavaType())) {
                    continue;
                }
                path.addLast(attribute);
                ranks.addLast(rank);
                List<Contribution> contributions = new ArrayList<>();
                for (Attribute<?, ?> candidate : declarationOrder(target)) {
                    for (Reported reported : annotations(candidate)) {
                        if (reported.group() == group && !reported.follow()) {
                            contributions.add(new Contribution(candidate, reported));
                        }
                    }
                }
                if (!contributions.isEmpty()) {
                    reaches.add(new Reach(target, List.copyOf(path), List.copyOf(ranks), contributions));
                }
                visited.add(target.getJavaType());
                walk(target, group, path, ranks, visited, reaches);
                visited.remove(target.getJavaType());
                path.removeLast();
                ranks.removeLast();
            }
        }

        /**
         * The columns one path adds: each attribute's column(s), along the path, named.
         *
         * @param onlyMultiColumns whether only the attributes with {@link Reported#useAsMultiColumn()} are added (a
         *     path other than the preferred one)
         * @param pathPrefix the name prefix of those attributes' columns (with several paths), or {@code null}
         */
        private List<ColumnModel> block(
                EntityType<?> sheet, Reach reach, boolean onlyMultiColumns, String pathPrefix) {
            EntityType<?> source = reach.source();
            String where = source.getName() + " → " + sheet.getName();
            List<Contribution> contributions = reach.contributions().stream()
                    .filter(contribution -> !onlyMultiColumns || contribution.annotation().useAsMultiColumn())
                    .toList();
            Map<Integer, String> orders = new HashMap<>();
            for (Contribution contribution : contributions) {
                int order = contribution.annotation().order();
                String other = order == 0 ? null : orders.putIfAbsent(order, contribution.attribute().getName());
                if (other != null) {
                    violations.add(where + ": " + other + " and " + contribution.attribute().getName()
                            + " have the same order " + order);
                }
            }
            List<Contribution> arranged = new ArrayList<>(contributions.stream()
                    .filter(contribution -> contribution.annotation().order() != 0)
                    .sorted(Comparator.comparingInt(contribution -> contribution.annotation().order()))
                    .toList());
            contributions.stream().filter(contribution -> contribution.annotation().order() == 0)
                    .forEach(arranged::add);
            Defaults defaults = defaults(source);
            List<ColumnModel> key = keyOf(source);
            List<ColumnModel> columns = new ArrayList<>();
            for (Contribution contribution : arranged) {
                Attribute<?, ?> attribute = contribution.attribute();
                unreached.remove(
                        entityName(attribute.getDeclaringType()) + "." + attribute.getName());
                Spec spec = Spec.of(attribute, contribution.annotation(), own(attribute));
                List<ColumnModel> parts;
                if (attribute instanceof PluralAttribute<?, ?, ?> collection) {
                    if (!reach.toOne()) {
                        violations.add(where + ": the collection " + attribute.getName()
                                + " can be added to another sheet only along to-one relationships");
                        continue;
                    }
                    ColumnModel column = collectionColumn(source.getName(), collection, defaults, spec);
                    parts = column == null ? List.of() : List.of(column);
                } else {
                    parts = columnsOf(source.getName(), (SingularAttribute<?, ?>) attribute, defaults, spec);
                }
                String prefix = contribution.annotation().useAsMultiColumn() && pathPrefix != null
                        ? pathPrefix
                        : contribution.annotation().addPrefix() ? source.getName() : null;
                for (ColumnModel part : parts) {
                    ColumnModel column = reach.toOne() ? along(part, reach.path()) : toMany(part, reach.path(), key);
                    if (column != null) {
                        columns.add(column.renamed(prefix == null ? part.name() : prefix + "." + part.name()));
                    }
                }
            }
            return columns;
        }

        /** The column of the reached entity, read along the to-one path. */
        private static ColumnModel along(ColumnModel column, List<Attribute<?, ?>> path) {
            ColumnModel moved = column;
            for (int i = path.size() - 1; i >= 0; i--) {
                moved = moved.under(new Step(path.get(i).getName(), true));
            }
            return moved;
        }

        /**
         * The column of the reached entities, read along the path with a collection: the texts of every reached entry,
         * in the order of their keys, each entry once; {@code null} without the entity's key (a violation).
         */
        private static ColumnModel toMany(ColumnModel column, List<Attribute<?, ?>> path, List<ColumnModel> key) {
            if (key.isEmpty()) {
                return null;
            }
            List<Join> joins = path.stream()
                    .map(attribute -> new Join(attribute.getName(), attribute.isCollection()))
                    .toList();
            int count = column.selections().size();
            List<Selection> elements = new ArrayList<>(column.selections());
            elements.addAll(selectionsOf(key));
            Function<Object[], String> text = values -> column.text().apply(Arrays.copyOf(values, count));
            Function<Object[], Key> order = values -> {
                List<String> parts = new ArrayList<>(key.size());
                int offset = count;
                for (ColumnModel part : key) {
                    int size = part.selections().size();
                    parts.add(part.text().apply(Arrays.copyOfRange(values, offset, offset + size)));
                    offset += size;
                }
                return Key.of(parts);
            };
            return new ColumnModel(column.name(), false, List.of(), values -> {
                throw new IllegalStateException(column.name() + " is read by a query of its own");
            }, new CollectionModel(joins, false, elements, text, order));
        }

        /**
         * The name prefix of each path to one entity: the entities along it ({@code Genre.Shelf}), with the
         * relationships when two paths pass the same entities ({@code Person[author]}, {@code Person[editor]}).
         */
        private Map<Reach, String> prefixes(List<Reach> paths) {
            Map<Reach, String> prefixes = new HashMap<>();
            paths.forEach(reach -> prefixes.put(reach, chain(reach.path(), false)));
            if (new HashSet<>(prefixes.values()).size() < paths.size()) {
                paths.forEach(reach -> prefixes.put(reach, chain(reach.path(), true)));
            }
            return prefixes;
        }

        private String chain(List<Attribute<?, ?>> path, boolean withAttributes) {
            return path.stream()
                    .map(attribute -> targetEntity(attribute).getName()
                            + (withAttributes ? "[" + attribute.getName() + "]" : ""))
                    .collect(Collectors.joining("."));
        }

        /** Whether the annotation sets nothing but {@code follow} and the group. */
        private static boolean onlyFollows(Reported reported) {
            return reported.name().isBlank()
                    && reported.order() == 0
                    && reported.converter() == DefaultReportConverter.class
                    && reported.nullText().equals(DefaultReportConverter.NULL)
                    && !reported.addPrefix()
                    && !reported.useAsMultiColumn();
        }

        /**
         * Whether the relationship of the entity is followed for the group: one of its annotations has {@code follow =
         * true} and the group, or no group and the entity has the group.
         */
        private static boolean follows(EntityType<?> at, Attribute<?, ?> attribute, Class<?> group) {
            for (Reported reported : annotations(attribute)) {
                if (reported.follow()
                        && (reported.group() == Void.class ? groupOf(at.getJavaType()) : reported.group()) == group) {
                    return true;
                }
            }
            return false;
        }

        /** The entity a relationship attribute references (to-one, or the elements of a to-many), else {@code null}. */
        private EntityType<?> targetEntity(Attribute<?, ?> attribute) {
            if (attribute instanceof PluralAttribute<?, ?, ?> plural) {
                return plural.getElementType().getPersistenceType() == PersistenceType.ENTITY
                        && !(attribute instanceof MapAttribute<?, ?, ?>)
                        ? metamodel.entity(plural.getElementType().getJavaType())
                        : null;
            }
            PersistentAttributeType kind = attribute.getPersistentAttributeType();
            return kind == PersistentAttributeType.MANY_TO_ONE || kind == PersistentAttributeType.ONE_TO_ONE
                    ? metamodel.entity(attribute.getJavaType())
                    : null;
        }

        /** The entity's attributes (also inherited ones) in declaration order of their fields, super classes first. */
        private static List<Attribute<?, ?>> declarationOrder(ManagedType<?> type) {
            List<String> declared = fields(type.getJavaType()).stream().map(Field::getName).toList();
            List<Attribute<?, ?>> attributes = new ArrayList<>(type.getAttributes());
            attributes.sort(Comparator.<Attribute<?, ?>>comparingInt(attribute -> {
                        int index = declared.indexOf(attribute.getName());
                        return index < 0 ? Integer.MAX_VALUE : index;
                    })
                    .thenComparing(Attribute::getName));
            return attributes;
        }

        private static String entityName(ManagedType<?> type) {
            return type instanceof EntityType<?> entity ? entity.getName() : type.getJavaType().getSimpleName();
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
                    List<ColumnModel> part =
                            columnsOf(type.getName(), attribute, defaults, Spec.of(attribute, own(attribute), null));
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
                if (annotation(attribute, ReportKey.class) != null) {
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

        /**
         * The columns of one attribute, relative to its owner (an entity or an embeddable): none, one or (an embedded
         * value) several.
         *
         * @param defaults what the entity's {@link Reported} gives its attributes
         * @param spec what the attribute's annotation sets
         */
        private List<ColumnModel> columnsOf(
                String entity, SingularAttribute<?, ?> attribute, Defaults defaults, Spec spec) {
            String name = spec.name();
            String column = entity + "." + attribute.getName();
            PersistentAttributeType kind = attribute.getPersistentAttributeType();
            boolean reference =
                    kind == PersistentAttributeType.MANY_TO_ONE || kind == PersistentAttributeType.ONE_TO_ONE;
            if (!reference && kind != PersistentAttributeType.BASIC && kind != PersistentAttributeType.EMBEDDED) {
                violations.add(column + " is a " + kind + " attribute, which a snapshot cannot read");
                return List.of();
            }
            String nullText = spec.nullText() == null ? defaults.nullText() : spec.nullText();
            Step step = new Step(attribute.getName(), reference);
            Converter own = attributeConverter(column, spec, attribute.getJavaType());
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
                            .filter(part -> annotations(part).length > 0)
                            .forEach(part -> violations.add(column + "." + part.getName()
                                    + " is a collection in an embeddable, which a snapshot cannot read"));
                    List<ColumnModel> columns = new ArrayList<>();
                    for (SingularAttribute<?, ?> part : ordered(embeddable)) {
                        columnsOf(entity, part, defaults, Spec.of(part, own(part), null)).forEach(child -> columns.add(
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
         * The column of a collection attribute; {@code null} after a violation. An element is its text by the
         * attribute's converter (checked against the element type), else the entity's, else the default; without a
         * converter an embeddable element is its attributes' texts and an entity its key, each joined by {@code |}.
         */
        private ColumnModel collectionColumn(
                String entity, PluralAttribute<?, ?, ?> attribute, Defaults defaults, Spec spec) {
            String column = entity + "." + attribute.getName();
            if (attribute instanceof MapAttribute<?, ?, ?>) {
                violations.add(column + " is a map, which a snapshot cannot read");
                return null;
            }
            if (annotation(attribute, ReportKey.class) != null) {
                violations.add(column + " is a collection, which cannot be a key attribute");
                return null;
            }
            String nullText = spec.nullText() == null ? defaults.nullText() : spec.nullText();
            Class<?> elementType = attribute.getElementType().getJavaType();
            Converter own = attributeConverter(column, spec, elementType);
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
                            parts.addAll(columnsOf(entity, part, defaults, Spec.of(part, own(part), null)));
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
                    && annotation(attribute, OrderColumn.class) != null;
            return new ColumnModel(
                    spec.name(),
                    false,
                    List.of(),
                    values -> {
                        throw new IllegalStateException(column + " is read by a query of its own");
                    },
                    new CollectionModel(
                            List.of(new Join(attribute.getName(), true)), indexed, elements, text, null));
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

        /** The converter the spec sets for values of the type (of a collection: its elements), or {@code null}. */
        private Converter attributeConverter(String column, Spec spec, Class<?> valueType) {
            if (spec.converter() == DefaultReportConverter.class) {
                return null;
            }
            Converter converter = converter(column, spec.converter());
            if (converter != null && !converter.accepts(valueType)) {
                violations.add(column + ": the converter " + spec.converter().getName() + " accepts "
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

        /** The attribute's {@link Reported}s on its member or, for the other access type, on its field. */
        private static Reported[] annotations(Attribute<?, ?> attribute) {
            if (attribute.getJavaMember() instanceof AnnotatedElement element) {
                Reported[] found = element.getAnnotationsByType(Reported.class);
                if (found.length > 0) {
                    return found;
                }
            }
            Field field = field(attribute.getDeclaringType().getJavaType(), attribute.getName());
            return field == null ? new Reported[0] : field.getAnnotationsByType(Reported.class);
        }

        /** The attribute's {@link Reported} without a group and without follow (its own column), or {@code null}. */
        private static Reported own(Attribute<?, ?> attribute) {
            for (Reported reported : annotations(attribute)) {
                if (reported.group() == Void.class && !reported.follow()) {
                    return reported;
                }
            }
            return null;
        }

        /** The annotation on the attribute's member or, for the other access type, on its field. */
        private static <A extends java.lang.annotation.Annotation> A annotation(
                Attribute<?, ?> attribute, Class<A> annotation) {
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

        /** The order of the attribute's {@link Reported} without a group, 0 for none. */
        private static int order(Attribute<?, ?> attribute) {
            Reported reported = own(attribute);
            return reported == null ? 0 : reported.order();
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

        /** The class's own class-level {@link Reported} (the first, if it has several), or {@code null}. */
        private static Reported classAnnotation(Class<?> type) {
            Reported[] annotations = type.getDeclaredAnnotationsByType(Reported.class);
            return annotations.length == 0 ? null : annotations[0];
        }

        /**
         * The class-level {@link Reported} of the entity class or, for an unannotated subclass, of its reported super
         * class.
         */
        private static Reported reported(Class<?> type) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                Reported reported = classAnnotation(current);
                if (reported != null) {
                    return reported;
                }
            }
            return null;
        }

        /** The group of a reported entity class: its {@link Reported#group()}, else the class itself. */
        private static Class<?> groupOf(Class<?> type) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                Reported reported = classAnnotation(current);
                if (reported != null) {
                    return reported.group() == Void.class ? current : reported.group();
                }
            }
            return type;
        }

        private static String reportName(EntityType<?> type) {
            String name = reported(type.getJavaType()).name();
            return name.isBlank() ? type.getName() : name;
        }
    }
}
