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

Jakarta EE 11 and Java 21. The library uses only the specification APIs (CDI 4.1, JPA 3.2, JTA 2.0), with no
provider classes. It is tested on Weld 6 and OpenWebBeans 4.1, with Hibernate ORM 7 as the JPA provider.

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
    @Reported(name = "Preis", order = 1, converter = Euro.class)  // column name, position, text (see below)
    BigDecimal price;
    @ManyToOne Category category;    // a reference shows the referenced entry's key
    @Embedded Validity validity;     // flattened: validity.from, validity.to
    @Version long version;           // never a column
    @NotReported Instant lastImported; // excluded: would make every entry "updated"
}
```

Every part of `@Reported` on an attribute is optional:
- **`name`:** the column's name.
- **`order`:** its position among the entity's columns. The ordered columns come first, the others follow in
  declaration order. The order is scoped to the entity class, and key columns stay in front.
- **`converter`** and **`nullText`:** see [Converters](#converters).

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

With JTA (`@Transactional` in an application server), the report follows the transaction by itself. With a JPA
**resource-local** transaction (typical for CDI SE), JPA has no completion callback, so the application signals it:

```java
reporting.commit(entityManager);    // instead of entityManager.getTransaction().commit(); also rollback(em)
// or, after its own commit or rollback, e.g. in its transaction interceptor:
reporting.completed(entityManager, committed);
```

Without that signal a resource-local capture produces no report. The demo's `TransactionInterceptor` shows the
pattern.

**Restricting a capture** (optional, combined with `and`; both snapshots use the same filter):

```java
SnapshotFilter.onlyTypes(Genre.class, Book.class)                    // other tables aren't read at all
SnapshotFilter.where(Book.class, "e.genre.code = :code", Map.of("code", "A"))   // JPQL condition, alias e
SnapshotFilter.where(Book.class, (cb, t) -> cb.equal(t.get(Book_.genre).get(Genre_.code), "A"))   // Criteria
SnapshotFilter.of(Book.class, t -> t.getGenre().getCode().equals("A"))     // Java callback per entity
```

- **Query restrictions** (`where`) are applied by the database, so only matching rows are read. A restriction of an
  entity also applies to the tables of its reported subclasses. The restrictions of one table must be all JPQL or all
  Criteria. A restriction that matches no table of the snapshot fails instead of being ignored.
- **A Java callback** gets the entity, so the entries of the tables it tests are loaded into the persistence context.
  Prefer a query restriction for large tables.
- An entry that leaves or enters the filter's range during the flow shows up as removed or added.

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

**Several reports from one capture** (optional): an `EntityFilter` narrows a diff to entities, referenced by their
classes rather than by names.

```java
EntityFilter books = EntityFilter.of(Book.class, Genre.class);   // or EntityFilter.excluding(AuditEntry.class)

report.diff(books);                          // Optional<SnapshotDiff> of these entities
report.kinds(books);  report.workbooks(books);
report.writeTo(dir, "books", books);         // books-added.xlsx, … (the errors report is never filtered)

SnapshotDiff.of(before, after, books);       // core: the other tables aren't read at all
diff.filter(books);                          // narrow an existing diff
```

- **Which table a class stands for:** the class itself if it has its own `@Reported`, otherwise its nearest reported
  superclass. A reported subclass has a table of its own and must be listed separately.
- **Fails fast:** a class that isn't a reported entity is rejected when the filter is created.
- **Difference to `SnapshotFilter`:** a `SnapshotFilter` decides what a snapshot reads; an `EntityFilter` decides what
  a diff of two snapshots contains.

**A full report** (optional) gives the same reports compared with an empty "before": everything in the database is
added. Use it as an inventory, a baseline, or the first report of a new installation.

```java
ChangeReport full = reporting.fullReport("inventory");                 // @Default EntityManager
ChangeReport books = reporting.fullReport(em, "books", SnapshotFilter.tables(EntityFilter.of(Book.class)));
full.isFull();                       // true; COMMITTED, no errors, only ADDED
full.writeTo(dir);                   // inventory-added.xlsx

// large databases: streamed from the snapshot store into the workbook, no diff in memory
reporting.writeFullReport(em, "inventory", dir, SnapshotFilter.ALL, EntityFilter.of(Book.class));

SnapshotDiff.full(snapshot);         // core: SnapshotDiff.of(Snapshot.EMPTY, snapshot)
```

- **Transaction:** inside a transaction it also sees that transaction's changes. Outside one it reads the committed
  state (the snapshot flushes only when the `EntityManager` is joined to a transaction).
- **Returned, not fired:** observers of `ChangeReport` react to changes, and a full inventory would look like a huge
  change to them.
- **Streaming:** `writeFullReport` keeps memory at about one chunk with the `file` store, or any store that keeps its
  rows outside the heap. Tables the `EntityFilter` excludes are not read at all.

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
  A reference's converter gets the referenced entity, which the query loads. It may be the provider's proxy, so use
  its getters, not its fields. An embedded value with a converter becomes one column instead of being flattened.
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
  `ReportConverter<BigDecimal>` on a `String` fails at startup (see [Startup check](#startup-check)), together with
  every other problem.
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

## Snapshot storage

By default, snapshots are kept in memory. For large tables they can be kept somewhere else: the storage is an SPI,
and the configuration entry `deltabook.snapshot.storage` chooses the store per capture. The entry is read through
MicroProfile Config; without an implementation of it, from system properties.

| Store | `deltabook.snapshot.storage` | Settings |
|---|---|---|
| in memory (default) | `memory` | - |
| JSON files | `file` | `deltabook.snapshot.directory` (default `java.io.tmpdir`), `deltabook.snapshot.chunk-rows` (default 10000) |
| your own | its `name()` | whatever it reads from its `StoreSettings` |

**The file store** keeps memory low:
- each table is sorted in chunks of at most `chunk-rows` entries (the only entries in memory);
- the chunks are written as JSON with the Jakarta JSON Processing streaming API, then merged into one sorted JSON file
  per table (`{"entity": …, "columns": […], "rows": [[…], …]}`);
- the diff merges the files of the two snapshots as streams, so a capture needs about one chunk plus the diff instead
  of two whole snapshots in memory;
- the files are deleted right after the diff, after a rollback, and after a failure;
- it needs a JSON-P implementation at runtime (e.g. Parsson; application servers include one).

**A custom store**, e.g. in a database, implements `org.os890.deltabook.core.spi.SnapshotStore`:

```java
public class JdbcSnapshotStore implements SnapshotStore {
    public String name() { return "jdbc"; }                    // deltabook.snapshot.storage=jdbc
    public SnapshotWriter begin(StoreSettings settings) { … }  // settings.value("deltabook.snapshot.jdbc.url")
}
```

- **Contract:** a `SnapshotWriter` gets the tables one after the other. Each table's `TableWriter` gets its rows in any
  order, and `finish()` returns a `TableSource` that reads them back in key order (`Key.compareTo`). Closing the
  finished `SnapshotSource` releases the stored data; `abort()` releases it after a failure.
- **Duplicate keys** may be reported while writing (`TableWriter.duplicateKey`). The diff also checks for duplicates
  and for keys out of order.
- **Registration:** through the `ServiceLoader` (`META-INF/services/org.os890.deltabook.core.spi.SnapshotStore`), or as
  a CDI bean of type `SnapshotStore`, which can get resources injected and wins over a ServiceLoader store of the same
  name.
- **Example:** the tests have `JdbcSnapshotStore`. It keeps the rows in a database table and only the sorted keys in
  memory.

Without CDI: `Snapshots.take(em, model, filter, store, settings)` and `SnapshotStores.chosen(settings, List.of())`.

## Startup check

`deltabook-cdi` registers a portable extension. At `AfterDeploymentValidation` it builds the snapshot model of every
persistence unit behind an `EntityManagerFactory` or `EntityManager` bean, with any qualifier, activating a request
context for a request-scoped one.

- **Unsupported entities stop the startup:** a wrong converter type, duplicate orders, a key cycle and the like make
  the application fail to start, instead of failing at the first capture. Every problem is also logged, because not
  every container puts it into its exception.
- **Unavailable beans don't:** a bean that can't be created at startup is skipped with a warning.
- **Reuse:** the models are kept for the captures.
- **Opt-out:** set the configuration entry `deltabook.validate=false` (MicroProfile Config, or a system property).

## Testing business flows

`deltabook-assertj` (test scope) has AssertJ assertions of reports and diffs. `DeltabookAssertions` extends AssertJ's
`Assertions`, so one static import serves both:

```java
assertThat(report).isCommitted().hasNoErrors().hasKinds(ADDED, UPDATED, REMOVED)
        .diff().hasText("""
                Book: 1 added, 1 updated, 1 removed
                  + 4: id=4, name=four, price=40, genre=B
                  ~ 2: price 20 -> 25
                  - 3: id=3, name=three, price=30, genre=B
                """)
        .entity("Book").updated("2").hasChange("price", "20", "25");
assertThat(rolledBack).isRolledBack().hasErrors("the price must not be negative");
```

`hasText` compares with `SnapshotDiff.toText()`, a stable text form of a diff that is also handy for logs. Keys are
given as their text, with key parts joined by `|`.

## How it works

- **Snapshot model** (`SnapshotModel.of(metamodel)`, built once per persistence unit from the JPA metamodel): it
  covers every entity with a class-level `@Reported`. A subclass without its own `@Reported` is part of its
  superclass's table. Supported attributes are basic attributes, embedded values, to-one references, `@IdClass` and
  `@EmbeddedId` keys, and both field and property access.
- **Snapshots** (`Snapshots.take`, JPA API only):
  - The caller's `EntityManager` is flushed first, so the snapshot sees the transaction's uncommitted state.
  - Each table is read by one **projection query** of its column values, with to-one references left-joined and
    `TYPE(e)` when reported subclasses have tables of their own.
  - A projection returns values, not entities, so the caller's persistence context stays untouched (apart from the
    Java filter and reference converters, see above). A snapshot holds only text.
- **After the transaction:**
  - **JTA vs. resource-local** is decided by the persistence unit's transaction type
    (`EntityManagerFactory.getTransactionType()`, JPA 3.2). Providers may hand out an `EntityTransaction` even for a
    JTA unit, so that isn't a reliable signal.
  - **JTA:** a `Synchronization` registered with the `TransactionSynchronizationRegistry`, taken from a CDI bean or
    from JNDI at `java:comp/TransactionSynchronizationRegistry`.
  - **Resource-local:** the application's signal (see above).
  - It deliberately doesn't use `@Observes(during = AFTER_SUCCESS)`. Without a JTA integration of the CDI container
    (plain Weld SE or OpenWebBeans SE), transactional observers are notified immediately, before the commit.
  - The `ChangeReport` event fires synchronously in the completing thread. An exception in an observer is logged,
    because it can't undo the commit.
- **Client proxies:** the model cache is keyed by `em.getEntityManagerFactory()`, which returns the real factory even
  through a CDI client proxy. `unwrap` doesn't, because Weld replaces a returned `this` with the proxy.

## Notes and limits

- The `EntityManager` must be the business flow's own:
  - **No argument:** `capture(name)` uses the `@Default EntityManager` bean. That bean must be contextual, e.g. a
    container-managed transaction-scoped one, or one the application produces as `@RequestScoped`.
  - **Explicit:** otherwise pass it with `capture(entityManager, name, filter)`.
- A capture needs an active transaction. Close it inside the transaction; changes made after `close()` are not part
  of the diff. If the transaction is already marked for rollback, `close()` takes no snapshot.
- The snapshot reads every row of every reported entity that the filter doesn't exclude. With the default memory
  store it keeps them as text in memory, twice. For large tables, use query restrictions and/or the
  [file store](#snapshot-storage). The diff itself always stays in memory.
- Bulk `UPDATE`/`DELETE` statements are visible, because the snapshot reads the database state.
- The reports are produced after the commit, so a failure while writing them can't roll the data back.
- With `-Xlint:try`, javac warns about a try-with-resources capture that the block never references. Use
  `@SuppressWarnings("try")` or reference the capture, e.g. for `addError`.
- **Tested** on Weld SE and OpenWebBeans SE, with Hibernate and H2:
  - resource-local transactions;
  - JTA with the Geronimo transaction manager (`JtaScenarios`: commit, updates, rollback, marked for rollback, no
    transaction), where deltabook follows the transaction through its `TransactionSynchronizationRegistry` without any
    signal from the application.
- **Not tested yet:** the JNDI lookup of the registry (the tests provide it as a CDI bean), a full application
  server, and JPA providers other than Hibernate.

## Modules

| Module | Contents | Dependencies |
|---|---|---|
| `deltabook-api` | `@Reported`, `@ReportKey`, `@NotReported`, `ReportConverter`, `DefaultReportConverter` | none |
| `deltabook-core` | snapshot model, snapshots, diff, `SnapshotFilter`, `QueryRestriction`, `ReportError`; the storage SPI (`spi`) and the memory and file stores (`store`) | JPA API, JSON-P API (provided; an implementation only for the file store) |
| `deltabook-excel` | `ExcelReports`, `ReportKind`, `ColumnTags` | core, Apache POI |
| `deltabook-cdi` | `ChangeReporting`, `ChangeCapture`, `ChangeReport`, `DeltabookExtension` (startup check) | core, excel; CDI, JPA, JTA APIs (provided); MicroProfile Config API (provided, optional) |
| `deltabook-assertj` | `DeltabookAssertions`: assertions of reports and diffs | cdi, AssertJ |
| `deltabook-tests` | shared CDI scenarios: entities, request-scoped `EntityManager`, resource-local and JTA transaction interceptors, flows, and the stores (`JdbcSnapshotStore`, a CDI-bean store). Hibernate is the provider, Geronimo the JTA environment, with SmallRye Config and Parsson | not published |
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
patch releases newer than the ones Hibernate (the tests' JPA provider) and POI ask for, because those were the ones in
the local repository when the project was created.
