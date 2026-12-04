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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;

import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;
import org.os890.deltabook.core.store.MemorySnapshotStore;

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

    private static <E> void read(
            EntityManager entityManager, SnapshotModel.Table<E> table, SnapshotFilter filter, TableWriter writer) {
        Plan plan = new Plan(table, filter.testsEntities(table.type()));
        try (Stream<Tuple> tuples = query(entityManager, table, filter, plan).getResultStream()) {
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
                    int[] indexes = plan.indexes[column];
                    Object[] own = new Object[indexes.length];
                    for (int i = 0; i < indexes.length; i++) {
                        own[i] = selected[indexes[i]];
                    }
                    values.add(table.columns().get(column).text().apply(own));
                }
                writer.add(new Row(table.keyOf(values), values));
            }
        }
        writer.finish();
    }

    /** The distinct selections of a table's query and where each column finds its values. */
    private static final class Plan {

        final List<SnapshotModel.Selection> selections = new ArrayList<>();

        final int[][] indexes;

        final int typeIndex;

        final int entityIndex;

        Plan(SnapshotModel.Table<?> table, boolean withEntity) {
            Map<SnapshotModel.Selection, Integer> positions = new LinkedHashMap<>();
            List<SnapshotModel.ColumnModel> columns = table.columns();
            indexes = new int[columns.size()][];
            for (int column = 0; column < columns.size(); column++) {
                List<SnapshotModel.Selection> own = columns.get(column).selections();
                indexes[column] = new int[own.size()];
                for (int i = 0; i < own.size(); i++) {
                    indexes[column][i] = positions.computeIfAbsent(own.get(i), selection -> positions.size());
                }
            }
            selections.addAll(positions.keySet());
            entityIndex = withEntity ? selections.size() : -1;
            typeIndex = table.typed() ? selections.size() + (withEntity ? 1 : 0) : -1;
        }
    }

    /** The table's query with the restrictions of the filter that apply to it (all Criteria or all JPQL). */
    private static <E> TypedQuery<Tuple> query(
            EntityManager entityManager, SnapshotModel.Table<E> table, SnapshotFilter filter, Plan plan) {
        List<SnapshotFilter.Restriction<?>> restrictions = filter.restrictions().stream()
                .filter(restriction -> restriction.appliesTo(table.type()))
                .toList();
        long criteria = restrictions.stream().filter(restriction -> restriction.criteria() != null).count();
        if (criteria > 0 && criteria < restrictions.size()) {
            throw new IllegalArgumentException(table.name()
                    + ": its query restrictions mix Criteria restrictions and JPQL conditions; use one kind per table");
        }
        return criteria > 0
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
            selections.add(path(root, selection, joins));
        }
        if (plan.entityIndex >= 0) {
            selections.add(root);
        }
        if (plan.typeIndex >= 0) {
            selections.add(root.type());
        }
        query.select(builder.tuple(selections.toArray(new Selection<?>[0])));
        List<Predicate> predicates = new ArrayList<>();
        for (SnapshotFilter.Restriction<?> restriction : restrictions) {
            predicates.add(((QueryRestriction) restriction.criteria()).toPredicate(builder, root));
        }
        query.where(predicates.toArray(Predicate[]::new));
        return entityManager.createQuery(query);
    }

    /** The path of a selection; an association, and an embedded value on the way to one, is left-joined once. */
    private static Path<?> path(Root<?> root, SnapshotModel.Selection selection, Map<String, From<?, ?>> joins) {
        From<?, ?> from = root;
        Path<?> path = root;
        StringBuilder key = new StringBuilder();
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
        List<String> selections = new ArrayList<>();
        for (SnapshotModel.Selection selection : plan.selections) {
            selections.add(expression(selection, aliases, joins));
        }
        if (plan.entityIndex >= 0) {
            selections.add("e");
        }
        if (plan.typeIndex >= 0) {
            selections.add("type(e)");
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

    /** The JPQL expression of a selection; an association is left-joined once (aliases {@code deltabook_j1}, …). */
    private static String expression(
            SnapshotModel.Selection selection, Map<String, String> aliases, StringBuilder joins) {
        String expression = "e";
        StringBuilder key = new StringBuilder();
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
