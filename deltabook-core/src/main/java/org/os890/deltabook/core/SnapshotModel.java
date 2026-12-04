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
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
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
import jakarta.persistence.metamodel.IdentifiableType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.SingularAttribute;

import org.hibernate.Hibernate;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;

import org.os890.deltabook.api.NotReported;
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
 *   <li>A value: its canonical text ({@link CanonicalValues}), read from the field (field access) or the getter
 *       (property access).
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
     * @param reader reads the canonical value from an initialised entry (or an embedded value)
     */
    public record ColumnModel(String name, boolean key, Function<Object, String> reader) {

        public ColumnModel {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(reader, "reader");
        }

        ColumnModel under(String prefix, Function<Object, Object> owner) {
            return new ColumnModel(prefix + "." + name, key, entry -> {
                Object value = owner.apply(entry);
                return value == null ? "" : reader.apply(value);
            });
        }

        ColumnModel asKey() {
            return new ColumnModel(name, true, reader);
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

        /** The canonical values of an initialised entry (not a proxy), one per column. */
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
     *     tables or two columns of the same name, an attribute that is neither a field nor a getter
     */
    public static SnapshotModel of(Metamodel metamodel) {
        return new Builder(metamodel).build();
    }

    /** Derives the model; one per call of {@link #of}. */
    private static final class Builder {

        private final Metamodel metamodel;

        private final List<String> violations = new ArrayList<>();

        private final Map<Class<?>, List<ColumnModel>> keys = new HashMap<>();

        private final Set<Class<?>> resolving = new LinkedHashSet<>();

        Builder(Metamodel metamodel) {
            this.metamodel = metamodel;
        }

        SnapshotModel build() {
            List<EntityType<?>> reported = metamodel.getEntities().stream()
                    .filter(type -> type.getJavaType() != null
                            && type.getJavaType().isAnnotationPresent(Reported.class))
                    .sorted(Comparator.<EntityType<?>>comparingInt(type -> reported(type).order())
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
            List<ColumnModel> columns = new ArrayList<>(key);
            for (SingularAttribute<? super E, ?> attribute : ordered(type)) {
                if (keyAttributes.contains(attribute.getName()) || (businessKey && attribute.isId())) {
                    continue;
                }
                columns.addAll(columnsOf(type.getName(), attribute));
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
                List<ColumnModel> columns = new ArrayList<>();
                for (SingularAttribute<?, ?> attribute : attributes) {
                    List<ColumnModel> part = columnsOf(type.getName(), attribute);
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

        /** The columns of one attribute: none, one or (an embedded value) several. */
        private List<ColumnModel> columnsOf(String entity, SingularAttribute<?, ?> attribute) {
            if (attribute.isVersion() || annotated(attribute, NotReported.class)) {
                return List.of();
            }
            Function<Object, Object> read = reader(entity, attribute);
            if (read == null) {
                return List.of();
            }
            String name = attribute.getName();
            PersistentAttributeType kind = attribute.getPersistentAttributeType();
            return switch (kind) {
                case BASIC -> List.of(new ColumnModel(name, false, entry -> CanonicalValues.of(read.apply(entry))));
                case EMBEDDED -> {
                    EmbeddableType<?> embeddable = (EmbeddableType<?>) attribute.getType();
                    List<ColumnModel> columns = new ArrayList<>();
                    for (SingularAttribute<?, ?> part : ordered(embeddable)) {
                        columnsOf(entity, part).forEach(column -> columns.add(column.under(name, read)));
                    }
                    yield columns;
                }
                case MANY_TO_ONE, ONE_TO_ONE -> {
                    if (inverseOneToOne(attribute)) {
                        yield List.of();
                    }
                    EntityType<?> target = metamodel.entity(attribute.getJavaType());
                    Function<Object, String> key = keyText(target);
                    yield key == null
                            ? List.of()
                            : List.of(new ColumnModel(name, false, entry -> key.apply(read.apply(entry))));
                }
                default -> {
                    violations.add(entity + "." + name + " is a " + kind + " attribute, which a snapshot cannot read");
                    yield List.of();
                }
            };
        }

        /**
         * The key text of a referenced entry: an id key is read from an uninitialised proxy without loading it, every
         * other key from the loaded entry.
         */
        private Function<Object, String> keyText(EntityType<?> target) {
            List<ColumnModel> key = keyOf(target);
            if (key.isEmpty()) {
                return null;
            }
            boolean plainId = key.size() == 1
                    && !hasReportKey(target)
                    && target.hasSingleIdAttribute()
                    && target.getIdType().getPersistenceType() == jakarta.persistence.metamodel.Type.PersistenceType.BASIC;
            ColumnModel single = key.getFirst();
            return reference -> {
                if (reference == null) {
                    return "";
                }
                LazyInitializer lazy = HibernateProxy.extractLazyInitializer(reference);
                if (plainId && lazy != null) {
                    return CanonicalValues.of(lazy.getInternalIdentifier());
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

        private static Reported reported(IdentifiableType<?> type) {
            return type.getJavaType().getAnnotation(Reported.class);
        }

        private static String reportName(EntityType<?> type) {
            String name = reported(type).name();
            return name.isBlank() ? type.getName() : name;
        }
    }
}
