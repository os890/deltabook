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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.ListJoin;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;

import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;
import org.os890.deltabook.core.store.MemorySnapshotStore;
import org.os890.deltabook.core.store.SnapshotArchive;

/**
 * Takes snapshots inside the caller's transaction, with the JPA API only (any provider).
 *
 * <p>The caller's {@code EntityManager} is flushed first, so the snapshot sees every change of the transaction so far.
 * Each table is then read by one projection query of the values of its columns (to-one references through left joins):
 * the query returns values, not entities, so it adds nothing to the persistence context, and the snapshot holds only
 * text. Two things load entities into the caller's persistence context, because their API hands entities out: a
 * {@linkplain SnapshotFilter#includes Java filter} (the entities of the tables it tests) and a converter of a
 * reference (the referenced entities).
 *
 * <p>Changes made by bulk statements ({@code UPDATE … SET} in JPQL or SQL) are seen as well, as they are in the
 * database.
 */
public final class Snapshots {

    /** The JPQL alias of a collection's element. */
    private static final String ELEMENT = "deltabook_c";

    private Snapshots() {}

    /** A snapshot of every reported entity. */
    public static Snapshot take(EntityManager entityManager, SnapshotModel model) {
        return take(entityManager, model, SnapshotFilter.ALL);
    }

    /**
     * A snapshot of the reported entities, restricted by the filter.
     *
     * @throws IllegalStateException when two entries of an entity have the same key
     * @throws IllegalArgumentException when a query restriction applies to no table of the snapshot, the restrictions
     *     of a table mix Criteria and JPQL, or a query parameter has two different values
     */
    public static Snapshot take(EntityManager entityManager, SnapshotModel model, SnapshotFilter filter) {
        return (Snapshot) take(entityManager, model, filter, new MemorySnapshotStore(), StoreSettings.NONE);
    }

    /**
     * A snapshot of the reported entities, restricted by the filter, kept in the store (close it to release what the
     * store holds; after a failure the writer is aborted).
     *
     * @throws IllegalStateException when two entries of an entity have the same key (as far as the store detects it)
     * @throws IllegalArgumentException when a query restriction applies to no table of the snapshot, the restrictions
     *     of a table mix Criteria and JPQL, or a query parameter has two different values
     */
    public static SnapshotSource take(
            EntityManager entityManager,
            SnapshotModel model,
            SnapshotFilter filter,
            SnapshotStore store,
            StoreSettings settings) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(settings, "settings");
        if (entityManager.isJoinedToTransaction()) {
            // the transaction's changes so far; outside of a transaction: the committed state
            entityManager.flush();
        }
        List<SnapshotModel.Table<?>> included = model.tables().stream()
                .filter(table -> filter.includesType(table.type()))
                .toList();
        for (SnapshotFilter.Restriction<?> restriction : filter.restrictions()) {
            if (included.stream().noneMatch(table -> restriction.appliesTo(table.type()))) {
                throw new IllegalArgumentException("the query restriction of " + restriction.type().getName()
                        + " applies to no table of the snapshot: restrict a reported entity or its super class");
            }
        }
        SnapshotWriter writer = store.begin(settings);
        try {
            for (SnapshotModel.Table<?> table : included) {
                read(entityManager, table, filter, writer.table(table.name(), table.snapshotColumns()));
            }
            return writer.finish();
        } catch (RuntimeException | Error e) {
            writer.abort();
            throw e;
        }
    }

    /**
     * Saves the snapshot to one file, to compare with later or elsewhere ({@link SnapshotArchive}: a zip of JSON
     * files, written as a stream).
     */
    public static void save(SnapshotSource snapshot, java.nio.file.Path file) {
        SnapshotArchive.save(snapshot, file);
    }

    /**
     * The snapshot saved in the file, read as streams, e.g. {@code SnapshotDiff.of(Snapshots.load(file), current)}.
     *
     * @throws IllegalArgumentException when the file is no saved snapshot
     */
    public static SnapshotSource load(java.nio.file.Path file) {
        return SnapshotArchive.load(file);
    }

    private static <E> void read(
            EntityManager entityManager, SnapshotModel.Table<E> table, SnapshotFilter filter, TableWriter writer) {
        List<SnapshotFilter.Restriction<?>> restrictions = restrictions(table, filter);
        Map<SnapshotModel.ColumnModel, Map<Key, String>> collections = new HashMap<>();
        for (SnapshotModel.ColumnModel column : table.columns()) {
            if (column.collection() != null) {
                collections.put(column, collection(entityManager, table, column.collection(), restrictions));
            }
        }
        Plan plan = Plan.of(table, filter.testsEntities(table.type()));
        try (Stream<Tuple> tuples = query(entityManager, table, restrictions, plan).getResultStream()) {
            Iterator<Tuple> iterator = tuples.iterator();
            while (iterator.hasNext()) {
                Object[] selected = iterator.next().toArray();
                if (plan.typeIndex >= 0 && !table.owns((Class<?>) selected[plan.typeIndex])) {
                    continue;
                }
                if (plan.entityIndex >= 0 && !filter.includes(selected[plan.entityIndex])) {
                    continue;
                }
                List<String> values = new ArrayList<>(table.columns().size());
                for (int column = 0; column < plan.indexes.length; column++) {
                    SnapshotModel.ColumnModel model = table.columns().get(column);
                    values.add(model.collection() == null ? model.text().apply(plan.values(column, selected)) : null);
                }
                Key key = table.keyOf(values);
                for (int column = 0; column < values.size(); column++) {
                    if (values.get(column) == null) {
                        values.set(column, collections.get(table.columns().get(column)).getOrDefault(key, "[]"));
                    }
                }
                writer.add(new Row(key, values));
            }
        }
        writer.finish();
    }

    /**
     * The texts of a collection per owner key ({@code [a, b]}): its own query of the owners' key values and the
     * elements' values; the elements sorted by their texts, or by their order keys (each order key once), or in list
     * order for a list with an {@code @OrderColumn}.
     */
    private static <E> Map<Key, String> collection(
            EntityManager entityManager,
            SnapshotModel.Table<E> table,
            SnapshotModel.CollectionModel collection,
            List<SnapshotFilter.Restriction<?>> restrictions) {
        Plan plan = Plan.of(table, collection);
        Map<Key, List<Element>> elements = new HashMap<>();
        try (Stream<Tuple> tuples = query(entityManager, table, restrictions, plan).getResultStream()) {
            Iterator<Tuple> iterator = tuples.iterator();
            while (iterator.hasNext()) {
                Object[] selected = iterator.next().toArray();
                List<String> key = new ArrayList<>(table.keyColumns());
                for (int column = 0; column < table.keyColumns(); column++) {
                    key.add(table.columns().get(column).text().apply(plan.values(column, selected)));
                }
                Object[] values = plan.values(table.keyColumns(), selected);
                String text = collection.text().apply(values);
                int index = plan.indexIndex >= 0 ? ((Number) selected[plan.indexIndex]).intValue() : 0;
                Key order = collection.order() == null ? Key.of(text) : collection.order().apply(values);
                elements.computeIfAbsent(Key.of(key), ignored -> new ArrayList<>())
                        .add(new Element(index, order, text));
            }
        }
        Comparator<Element> order = collection.indexed()
                ? Comparator.comparingInt(Element::index)
                : Comparator.comparing(Element::order);
        Map<Key, String> texts = new HashMap<>();
        elements.forEach((key, entries) -> {
            Stream<Element> sorted = entries.stream().sorted(order);
            if (collection.order() != null) {
                Map<Key, Element> once = new LinkedHashMap<>();
                sorted.forEach(element -> once.putIfAbsent(element.order(), element));
                sorted = once.values().stream();
            }
            texts.put(key, sorted.map(Element::text).collect(Collectors.joining(", ", "[", "]")));
        });
        return texts;
    }

    /** An element of a collection: its list index (0 if not indexed), its order key and its text. */
    private record Element(int index, Key order, String text) {}

    /**
     * What a query selects and where each column finds its values: the selections from the root ({@code e}) and,
     * for a collection's query, from its element; then the entity, its type and the element's list index if needed.
     */
    private static final class Plan {

        final List<SnapshotModel.Selection> selections = new ArrayList<>();

        final List<SnapshotModel.Selection> elementSelections = new ArrayList<>();

        final SnapshotModel.CollectionModel collection;

        final int[][] indexes;

        final int entityIndex;

        final int typeIndex;

        final int indexIndex;

        private Plan(
                List<List<SnapshotModel.Selection>> fromRoot,
                List<SnapshotModel.Selection> fromElement,
                SnapshotModel.CollectionModel collection,
                boolean withEntity,
                boolean typed) {
            this.collection = collection;
            Map<SnapshotModel.Selection, Integer> positions = new LinkedHashMap<>();
            indexes = new int[fromRoot.size() + (collection == null ? 0 : 1)][];
            for (int column = 0; column < fromRoot.size(); column++) {
                List<SnapshotModel.Selection> own = fromRoot.get(column);
                indexes[column] = new int[own.size()];
                for (int i = 0; i < own.size(); i++) {
                    indexes[column][i] = positions.computeIfAbsent(own.get(i), selection -> positions.size());
                }
            }
            selections.addAll(positions.keySet());
            if (collection != null) {
                indexes[fromRoot.size()] = new int[fromElement.size()];
                for (int i = 0; i < fromElement.size(); i++) {
                    indexes[fromRoot.size()][i] = selections.size() + i;
                }
                elementSelections.addAll(fromElement);
            }
            int next = selections.size() + elementSelections.size();
            entityIndex = withEntity ? next++ : -1;
            typeIndex = typed ? next++ : -1;
            indexIndex = collection != null && collection.indexed() ? next : -1;
        }

        /** The plan of a table's query: every column but the collections. */
        static Plan of(SnapshotModel.Table<?> table, boolean withEntity) {
            List<List<SnapshotModel.Selection>> columns = table.columns().stream()
                    .map(SnapshotModel.ColumnModel::selections)
                    .toList();
            return new Plan(columns, List.of(), null, withEntity, table.typed());
        }

        /** The plan of a collection's query: the key columns, then the element. */
        static Plan of(SnapshotModel.Table<?> table, SnapshotModel.CollectionModel collection) {
            List<List<SnapshotModel.Selection>> key = table.columns().subList(0, table.keyColumns()).stream()
                    .map(SnapshotModel.ColumnModel::selections)
                    .toList();
            return new Plan(key, collection.elements(), collection, false, false);
        }

        /** The selected values of a column (of the element: the column after the key columns). */
        Object[] values(int column, Object[] selected) {
            int[] own = indexes[column];
            Object[] values = new Object[own.length];
            for (int i = 0; i < own.length; i++) {
                values[i] = selected[own[i]];
            }
            return values;
        }
    }

    /** The restrictions of the filter that apply to the table (all Criteria or all JPQL). */
    private static List<SnapshotFilter.Restriction<?>> restrictions(
            SnapshotModel.Table<?> table, SnapshotFilter filter) {
        List<SnapshotFilter.Restriction<?>> restrictions = filter.restrictions().stream()
                .filter(restriction -> restriction.appliesTo(table.type()))
                .toList();
        long criteria = restrictions.stream().filter(restriction -> restriction.criteria() != null).count();
        if (criteria > 0 && criteria < restrictions.size()) {
            throw new IllegalArgumentException(table.name()
                    + ": its query restrictions mix Criteria restrictions and JPQL conditions; use one kind per table");
        }
        return restrictions;
    }

    private static <E> TypedQuery<Tuple> query(
            EntityManager entityManager,
            SnapshotModel.Table<E> table,
            List<SnapshotFilter.Restriction<?>> restrictions,
            Plan plan) {
        return restrictions.stream().anyMatch(restriction -> restriction.criteria() != null)
                ? criteriaQuery(entityManager, table, restrictions, plan)
                : jpqlQuery(entityManager, table, restrictions, plan);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <E> TypedQuery<Tuple> criteriaQuery(
            EntityManager entityManager,
            SnapshotModel.Table<E> table,
            List<SnapshotFilter.Restriction<?>> restrictions,
            Plan plan) {
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = builder.createTupleQuery();
        Root<E> root = query.from(table.type());
        Map<String, From<?, ?>> joins = new LinkedHashMap<>();
        List<Selection<?>> selections = new ArrayList<>();
        for (SnapshotModel.Selection selection : plan.selections) {
            selections.add(path(root, "", selection, joins));
        }
        From<?, ?> element = null;
        if (plan.collection != null) {
            element = root;
            for (SnapshotModel.Join join : plan.collection.path()) {
                if (plan.collection.indexed()) {
                    element = element.joinList(join.attribute());
                } else {
                    element = element.join(join.attribute(), join.plural() ? JoinType.INNER : JoinType.LEFT);
                }
            }
            for (SnapshotModel.Selection selection : plan.elementSelections) {
                selections.add(path(element, "element", selection, joins));
            }
        }
        if (plan.entityIndex >= 0) {
            selections.add(root);
        }
        if (plan.typeIndex >= 0) {
            selections.add(root.type());
        }
        if (plan.indexIndex >= 0) {
            selections.add(((ListJoin<?, ?>) element).index());
        }
        query.select(builder.tuple(selections.toArray(new Selection<?>[0])));
        List<Predicate> predicates = new ArrayList<>();
        for (SnapshotFilter.Restriction<?> restriction : restrictions) {
            predicates.add(((QueryRestriction) restriction.criteria()).toPredicate(builder, root));
        }
        query.where(predicates.toArray(Predicate[]::new));
        return entityManager.createQuery(query);
    }

    /**
     * The path of a selection from the base (the root or a collection's element); an association, and an embedded value
     * on the way to one, is left-joined once.
     */
    private static Path<?> path(
            From<?, ?> base, String prefix, SnapshotModel.Selection selection, Map<String, From<?, ?>> joins) {
        From<?, ?> from = base;
        Path<?> path = base;
        StringBuilder key = new StringBuilder(prefix);
        List<SnapshotModel.Step> steps = selection.steps();
        for (int i = 0; i < steps.size(); i++) {
            SnapshotModel.Step step = steps.get(i);
            key.append('/').append(step.attribute());
            boolean joinLater = steps.subList(i + 1, steps.size()).stream().anyMatch(SnapshotModel.Step::join);
            if (step.join() || joinLater) {
                From<?, ?> parent = from;
                from = joins.computeIfAbsent(key.toString(), ignored -> parent.join(step.attribute(), JoinType.LEFT));
                path = from;
            } else {
                path = path.get(step.attribute());
            }
        }
        return path;
    }

    private static <E> TypedQuery<Tuple> jpqlQuery(
            EntityManager entityManager,
            SnapshotModel.Table<E> table,
            List<SnapshotFilter.Restriction<?>> restrictions,
            Plan plan) {
        Map<String, String> aliases = new LinkedHashMap<>();
        StringBuilder joins = new StringBuilder();
        if (plan.collection != null) {
            String parent = "e";
            List<SnapshotModel.Join> path = plan.collection.path();
            for (int i = 0; i < path.size(); i++) {
                SnapshotModel.Join join = path.get(i);
                String alias = i == path.size() - 1 ? ELEMENT : ELEMENT + (i + 1);
                joins.append(join.plural() ? " join " : " left join ")
                        .append(parent).append('.').append(join.attribute()).append(' ').append(alias);
                parent = alias;
            }
        }
        List<String> selections = new ArrayList<>();
        for (SnapshotModel.Selection selection : plan.selections) {
            selections.add(expression("e", "", selection, aliases, joins));
        }
        for (SnapshotModel.Selection selection : plan.elementSelections) {
            selections.add(expression(ELEMENT, "element", selection, aliases, joins));
        }
        if (plan.entityIndex >= 0) {
            selections.add("e");
        }
        if (plan.typeIndex >= 0) {
            selections.add("type(e)");
        }
        if (plan.indexIndex >= 0) {
            selections.add("index(" + ELEMENT + ")");
        }
        StringBuilder jpql = new StringBuilder("select ")
                .append(String.join(", ", selections))
                .append(" from ")
                .append(table.jpaName())
                .append(" e")
                .append(joins);
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (int i = 0; i < restrictions.size(); i++) {
            SnapshotFilter.Restriction<?> restriction = restrictions.get(i);
            jpql.append(i == 0 ? " where (" : " and (").append(restriction.jpql()).append(')');
            restriction.parameters().forEach((name, value) -> {
                if (parameters.containsKey(name) && !Objects.equals(parameters.get(name), value)) {
                    throw new IllegalArgumentException(
                            table.name() + ": the query parameter " + name + " has two different values");
                }
                parameters.put(name, value);
            });
        }
        TypedQuery<Tuple> query = entityManager.createQuery(jpql.toString(), Tuple.class);
        parameters.forEach(query::setParameter);
        return query;
    }

    /**
     * The JPQL expression of a selection from the base alias; an association is left-joined once (aliases {@code
     * deltabook_j1}, …).
     */
    private static String expression(
            String base,
            String prefix,
            SnapshotModel.Selection selection,
            Map<String, String> aliases,
            StringBuilder joins) {
        String expression = base;
        StringBuilder key = new StringBuilder(prefix);
        for (SnapshotModel.Step step : selection.steps()) {
            key.append('/').append(step.attribute());
            if (step.join()) {
                String parent = expression;
                expression = aliases.computeIfAbsent(key.toString(), ignored -> {
                    String alias = "deltabook_j" + (aliases.size() + 1);
                    joins.append(" left join ").append(parent).append('.').append(step.attribute())
                            .append(' ').append(alias);
                    return alias;
                });
            } else {
                expression = expression + "." + step.attribute();
            }
        }
        return expression;
    }
}
