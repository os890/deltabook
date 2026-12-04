<!--
  Copyright 2026 os890

  Licensed under the Apache License, Version 2.0 (the "License");
  you may not use this file except in compliance with the License.
  You may obtain a copy of the License at

      http://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
  See the License for the specific language governing permissions and
  limitations under the License.
-->

# deltabook

Snapshots of JPA entities before and after a business flow, their diff, and Excel reports written after the
transaction completed: **added**, **updated** and **removed** entries, and the **errors** the business code reported.

Standard CDI (tested on Weld 6 and OpenWebBeans 4.1) and Hibernate ORM 7, Jakarta EE 11, Java 21.

What a snapshot contains is derived from the JPA metamodel and the annotations below: no list of entities or
columns is handed in.

## Usage

```xml
<dependency>
    <groupId>org.os890.deltabook</groupId>
    <artifactId>deltabook-cdi</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
<!-- a domain module that only needs the annotations: deltabook-api -->
```

**1. Mark the entities**

```java
@Entity
@Reported(order = 1)                 // part of every snapshot; sheet order; name = JPA entity name
public class Product {
    @Id @GeneratedValue Long id;     // no column: the entity has a @ReportKey
    @ReportKey String sku;           // the key in the reports (default: the @Id)
    String name;
    @Reported(converter = Euro.class)  // the value's text in the reports (see "Converters")
    BigDecimal price;
    @ManyToOne Category category;    // a reference shows the referenced entry's key
    @Embedded Validity validity;     // flattened: validity.from, validity.to
    @Version long version;           // never a column
    @NotReported Instant lastImported; // excluded: would make every entry "updated"
}
```

**2. Capture the changes of a business flow**

```java
@Inject ChangeReporting reporting;

@Transactional
public void importCatalog(List<ProductLine> lines) {
    try (ChangeCapture capture = reporting.capture("catalog-import")) {    // snapshot before
        // ... any business logic ...
        capture.addError(ReportError.of("the price must not be negative")
                .on("Product", line.sku()).at("price").with("line", 12));
        if (capture.hasErrors()) {
            throw new ImportFailed();                                        // rollback → errors report only
        }
    }                                                                        // snapshot after, diff
}
```

Restrict a capture with a Java callback (both snapshots use it):

```java
reporting.capture("import-A", SnapshotFilter.of(Book.class, t -> t.getGenre().getCode().equals("A"))
        .and(SnapshotFilter.onlyTypes(Genre.class, Book.class)));   // other tables are not read at all
```

**3. Write the reports after the commit**

```java
void write(@Observes ChangeReport report) {
    report.writeTo(Path.of("reports"));   // catalog-import-added.xlsx, -updated.xlsx, -removed.xlsx, -errors.xlsx
}
```

`ChangeReport` has `outcome()` (`COMMITTED`/`ROLLED_BACK`), `diff()`, `errors()`, `kinds()` (the reports that have
entries), `workbooks()` (`Map<ReportKind, byte[]>`) and `write(kind, OutputStream)`.

| Outcome | Reports |
|---|---|
| commit | added, updated, removed (each only with entries), errors (if any were added) |
| rollback | errors (if any were added); the diff is discarded |

An optional `ColumnTags` bean adds a second header row to the diff reports, e.g. the column names of an import format.

## Converters

A `ReportConverter<T>` turns an attribute's value into its text in the reports. That text is also what the diff
compares and what keys are built from, so a converter decides when two values count as equal: one that rounds hides
changes below its precision.

```java
public class Euro implements ReportConverter<BigDecimal> {
    public String toReport(BigDecimal price) {           // also called with null
        return price == null ? null : price.setScale(2, RoundingMode.HALF_UP) + " EUR";   // null → the null text
    }
}
```

- **On an attribute** (`@Reported(converter = Euro.class)` on the field or getter): the attribute's own converter.
  A reference's converter gets the loaded referenced entity, also for a lazy one. An embedded value with a converter
  becomes one column instead of being flattened. `name` and `order` don't apply to attributes.
- **On the entity** (`@Reported(converter = Trimmed.class)`): the converter of every basic attribute of the entity
  (also inside embedded values) whose type it accepts and that has no converter of its own.
- **Default** (`DefaultReportConverter`): `null` is the null text (`-`, see below), every other value its
  `toString`. The exceptions are
  values whose `toString` isn't stable or canonical:
  - decimals lose trailing zeros and never use exponents (`10.50` → `10.5`);
  - enums are their name;
  - `byte[]` is Base64, and other arrays list their elements;
  - legacy dates are ISO, independent of the JVM time zone.

  Without a converter, a reference is the referenced entry's key and an embedded value is flattened.
- **Type safety:** an annotation can't make the compiler check the type argument. When the snapshot model is built,
  `T` is resolved, also through generic superclasses, and checked against the attribute's type. A
  `ReportConverter<BigDecimal>` on a `String` fails at the first capture, together with every other problem.
- **Instances:** one per converter class and persistence unit, created through a no-argument constructor (it may be
  non-public). It is shared by all threads, so keep it stateless.

### Null text

`null` is `-` in the reports. `@Reported(nullText = "…")` changes that:

```java
@Entity
@Reported(nullText = "n/a")                           // every column of the entity
public class Offer {
    @Reported(converter = Euro.class, nullText = "no price")   // this attribute only
    BigDecimal price;
}
```

- **Precedence:** an attribute's `nullText` wins over the entity's. An attribute that sets the default `-` keeps the
  entity's, because the annotation can't tell an explicit `-` from an unset one.
- **Where it applies:** the null text is also used for a missing reference, for a missing embedded value (in all its
  flattened columns, by the embedded attribute's null text) and for a `null` result of a converter.
- **Custom converters** are still called with `null`. Return `null` to get the configured null text, or return a text
  of your own.

## Reports

Every cell is text, so long numbers and canonical values stay exact. The workbooks are written with POI's streaming
API.

- **added / removed**: the first sheet is `contents` (sheet, entity, entries). Then one sheet per entity that has
  entries: a frozen, bold header row (key columns grey) and one row per entry in key order.
- **updated**: same layout, plus a leading `row` column. Each entry gets an `old` row and a `new` row, and the changed
  cells are yellow.
- **errors**: one sheet `errors` with `entity`, `key`, `field`, `message`, plus every detail name used by
  `ReportError.with(...)`.

Values are the converters' texts (`-` for `null` unless [configured](#null-text)). Keys sort
numerically where possible (`9` before `10`).

## How it works

- **Snapshot model** (`SnapshotModel.of(metamodel)`, built once per persistence unit): it covers every entity with a
  class-level `@Reported`. A subclass without its own `@Reported` is part of its superclass's table. Supported
  attributes are basic attributes, embedded values, to-one references, `@IdClass` and `@EmbeddedId` keys, and both
  field and property access. Problems fail at the first capture with all of them listed, e.g. a cycle of
  `@ReportKey` references or duplicate table or column names.
- **Snapshots** (`Snapshots.take`):
  - The caller's session is flushed first.
  - Rows are read by a short-lived, read-only child session that shares the caller's JDBC connection. It sees the
    transaction's uncommitted state and leaves the caller's persistence context alone.
  - The child session is cleared every 1000 rows. A snapshot holds only text.
- **After the transaction**: the capture registers a `jakarta.transaction.Synchronization` with Hibernate's
  transaction coordinator, which behaves the same for resource-local and JTA transactions.
  - It deliberately doesn't use `@Observes(during = AFTER_SUCCESS)`. Without a JTA integration of the CDI container
    (plain Weld SE or OpenWebBeans SE), transactional observers are notified immediately, before the commit.
  - The `ChangeReport` event fires synchronously in the completing thread. An exception in an observer is logged,
    because it can't undo the commit.
- **Weld client proxies**: `entityManager.unwrap(Session.class)` returns the *proxy* when the `EntityManager` is a Weld
  client proxy, because Weld replaces a returned `this`. `HibernateSessions.of(em)` reaches the session through its
  persistence context instead.

## Notes and limits

- The `EntityManager` must be the business flow's own:
  - **No argument:** `capture(name)` uses the `@Default EntityManager` bean. That bean must be contextual, e.g. a
    container-managed transaction-scoped one, or one the application produces as `@RequestScoped`.
  - **Explicit:** otherwise pass it with `capture(entityManager, name, filter)`.
- A capture needs an active transaction. Close it inside the transaction; changes made after `close()` are not part
  of the diff. If the transaction is already marked for rollback, `close()` takes no snapshot.
- The snapshot reads every row of every reported entity (minus the tables a filter excludes) and keeps them as text
  in memory, twice. The Java-callback filter runs after each row is loaded; a query filter that restricts what the
  database reads is planned for later.
- Bulk `UPDATE`/`DELETE` statements are visible, because the snapshot reads the database state.
- The reports are produced after the commit, so a failure while writing them can't roll the data back.
- With `-Xlint:try`, javac warns about a try-with-resources capture that the block never references. Use
  `@SuppressWarnings("try")` or reference the capture, e.g. for `addError`.
- Tested: resource-local transactions on Weld SE and OpenWebBeans SE, with H2. Not tested yet: JTA in an application
  server.

## Modules

| Module | Contents | Dependencies |
|---|---|---|
| `deltabook-api` | `@Reported`, `@ReportKey`, `@NotReported`, `ReportConverter`, `DefaultReportConverter` | none |
| `deltabook-core` | snapshot model, snapshots, diff, `SnapshotFilter`, `ReportError` | JPA, Hibernate (provided) |
| `deltabook-excel` | `ExcelReports`, `ReportKind`, `ColumnTags` | core, Apache POI |
| `deltabook-cdi` | `ChangeReporting`, `ChangeCapture`, `ChangeReport` | core, excel; CDI, JTA API, Hibernate (provided) |
| `deltabook-tests` | shared CDI scenarios (entities, request-scoped `EntityManager`, transaction interceptor, flows) | not published |
| `deltabook-tests-weld`, `deltabook-tests-owb` | the scenarios on Weld SE and on OpenWebBeans SE | not published |
| `deltabook-demo` | a catalog import with three business flows | not published |

## Build and demo

```
./mvnw clean verify                         # all modules and tests (Weld and OpenWebBeans)
./mvnw install -DskipTests
./mvnw -pl deltabook-demo exec:exec          # Weld; reports in deltabook-demo/target/deltabook-reports
./mvnw -pl deltabook-demo exec:exec -Powb    # the same on OpenWebBeans
```

The versions are pinned in the root `pom.xml`. `jaxb-runtime`, `commons-codec` and `log4j-api` are pinned to
patch releases newer than the ones Hibernate and POI ask for (the ones available in the local repository when the
project was created).
