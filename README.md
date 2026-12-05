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

What a snapshot contains is derived from the JPA metamodel and a few annotations: no list of entities or columns is
handed in.

**Contents:**
- [Quick start](#quick-start)
- [Use cases](#use-cases), from simple to complex:
  1. [The changes of a business flow](#1-the-changes-of-a-business-flow)
  2. [Business errors and rollbacks](#2-business-errors-and-rollbacks)
  3. [Shaping the report](#3-shaping-the-report)
  4. [Context from other entities (groups)](#4-context-from-other-entities-groups)
  5. [Reading less](#5-reading-less)
  6. [Several reports from one capture](#6-several-reports-from-one-capture)
  7. [A full report (inventory)](#7-a-full-report-inventory)
  8. [Comparing with a saved snapshot](#8-comparing-with-a-saved-snapshot)
  9. [Other report formats](#9-other-report-formats)
  10. [Large data: the file store or your own store](#10-large-data-the-file-store-or-your-own-store)
  11. [Testing business flows](#11-testing-business-flows)
  12. [Without CDI](#12-without-cdi)
  13. [Resource-local or JTA](#13-resource-local-or-jta)
- [Reference](#reference): report layout, converters, configuration, storage SPI, startup check, how it works, notes
  and limits, modules, build and demo

## Quick start

**All in one:** the CDI integration, every format (Excel, JSON, Markdown) and the
[report statistics](#statistics-a-summary-sheet-and-an-overview):

```xml
<dependency>
    <groupId>org.os890.deltabook</groupId>
    <artifactId>deltabook-all</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**Or only what you need,** e.g. the CDI integration and the Excel workbooks:

```xml
<dependency>
    <groupId>org.os890.deltabook</groupId>
    <artifactId>deltabook-cdi</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>org.os890.deltabook</groupId>
    <artifactId>deltabook-excel</artifactId>   <!-- or deltabook-json, deltabook-markdown -->
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Each format is a module of its own, so only the formats you add bring their dependencies (Apache POI comes with
`deltabook-excel` alone). See [Modules](#modules).

**1. Mark an entity:**

```java
@Entity
@Reported
public class Book {
    @Id Long id;
    @Reported String title;
}
```

**2. Capture the changes around the business logic:**

```java
@Inject ChangeReporting reporting;

@Transactional
public void importBooks(List<BookData> books) {
    try (ChangeCapture capture = reporting.capture("book-import")) {   // the snapshot before
        // ... any business logic ...
    }                                                                  // the snapshot after, the diff
}
```

**3. Write the reports once the transaction has committed:**

```java
void write(@Observes ChangeReport report) {
    report.writeTo(Path.of("reports"));   // book-import-added.xlsx, -updated.xlsx, -removed.xlsx
}
```

**What you get,** e.g. after an import that added book 3, changed the title of book 2 and deleted book 4:

`book-import-added.xlsx`, sheet `Book`:

| id | title |
|---|---|
| 3 | Apache Tomcat for Busy People |

`book-import-updated.xlsx`, sheet `Book` (changed cells are yellow, bold here):

| row | id | title |
|---|---|---|
| old | 2 | **Taming Apache OpenWebBeans** |
| new | 2 | **Taming Apache OpenWebBeans (2nd ed.)** |

`book-import-removed.xlsx`, sheet `Book` (Apache Click has moved to the Apache Attic):

| id | title |
|---|---|
| 4 | Apache Click by Example |

That's all with JTA, i.e. `@Transactional` in an application server: the report follows the transaction by itself.
The `@Default EntityManager` bean must be the business flow's own, e.g. `@Produces @PersistenceContext EntityManager
em;`. In CDI SE with a resource-local transaction, the application also signals the commit; see
[use case 13](#13-resource-local-or-jta).

## Use cases

Each use case starts with what it is for, followed by its variants. A variant has a bold label and a listing with
only the code it needs, so a listing can be copied as it is; the bullets after it explain it. Variants are
alternatives unless they say otherwise. Where it helps, a table shows what a sheet of the report then contains, with
sample entries.

### 1. The changes of a business flow

The code is the [quick start](#quick-start). A capture takes a snapshot of every `@Reported` entity when it starts,
and a second one when it is closed (inside the transaction). After the transaction completed, a `ChangeReport` event
is fired:

| Outcome | Reports |
|---|---|
| commit | added, updated, removed (each only with entries), errors (if any were added) |
| rollback | errors (if any were added); the diff is discarded |

Each workbook starts with a sheet `contents` that lists its entity sheets, e.g. in `book-import-added.xlsx`:

| sheet | entity | entries |
|---|---|---|
| Book | Book | 1 |

`ChangeReport` has:
- **State:** `name()`, `outcome()` (`COMMITTED`/`ROLLED_BACK`), `diff()` and `errors()`;
- **Report kinds:** `kinds()` (the reports that have entries) and `isEmpty()`;
- **Files:** `writeTo(directory[, baseName])`, in the [configured formats](#9-other-report-formats);
- **Content:** `content()`, the input of a format's own API, e.g. `ExcelReports.render(report.content())` for the
  workbooks in memory (`Map<ReportKind, byte[]>`), or `MarkdownReports.render(report.content())`.

The key of an entry is its `@Id` by default; an entry whose key appears only after the flow is added, one only before
is removed, and one in both with different values is updated.

### 2. Business errors and rollbacks

The business code reports errors to the capture. They become the errors report, also after a rollback.

**Report an error, and roll back if there were any:**

```java
try (ChangeCapture capture = reporting.capture("book-import")) {
    for (BookData data : books) {
        if (data.price().signum() < 0) {
            capture.addError(ReportError.of("the price must not be negative")
                    .on("Book", data.id())          // entity and key
                    .at("price")                    // attribute
                    .with("line", data.line()));    // any further columns
        }
    }
    if (capture.hasErrors()) {
        throw new ImportFailed();                   // rollback: the errors report only
    }
}
```

`book-import-errors.xlsx`, sheet `errors` (a column per detail name, here `line`):

| entity | key | field | message | line |
|---|---|---|---|---|
| Book | 7 | price | the price must not be negative | 12 |

- **On a commit** the errors report comes with the diff reports. **After a rollback** there is no diff, only the
  errors.
- **Marked for rollback:** if the transaction is already marked for rollback when the capture is closed, no "after"
  snapshot is taken.

### 3. Shaping the report

Only what carries `@Reported` is in the report: the entity class (a sheet), and every attribute that is a column. The
key (the `@Id`, or the `@ReportKey` attributes) is always a column.

**The columns of a sheet:**

```java
@Entity
@Reported
public class Product {
    @Id Long id;                   // the key: always a column
    @Reported String name;         // a column
    Instant lastImported;          // no @Reported: no column
}
```

Sheet `Product`:

| id | name |
|---|---|
| 1 | Feather Mug |

- **Columns:** basic attributes, embedded values (flattened into all their attributes: `validity.from`,
  `validity.to`), to-one references (the referenced entry's key) and collections (see below), in declaration order.
- **Subclasses:** a subclass without its own `@Reported` is part of its superclass's table; with its own, it has a
  table of its own.

Each variant below changes one thing; combine them as needed.

**A business key instead of the `@Id`:**

```java
@Entity
@Reported
public class Product {
    @Id @GeneratedValue Long id;   // no column: the entity has a @ReportKey
    @ReportKey String sku;         // the key in the reports
    @Reported String name;
}
```

Sheet `Product`:

| sku | name |
|---|---|
| M-100 | Feather Mug |

- An entry deleted and inserted again with the same business key is updated, not removed and added.
- Several `@ReportKey` attributes form a composite key. Keys may be references (an entry keyed by its two ends).

**A column's name and position:**

```java
@Reported(name = "price (EUR)", order = 1)
BigDecimal price;
```

Sheet `Product`, with the business key above:

| sku | price (EUR) | name |
|---|---|---|
| M-100 | 12.9 | Feather Mug |

- The ordered columns come first, the others follow in declaration order. The order is scoped to the entity class,
  and key columns stay in front.
- The same on the class, `@Reported(name = "Products", order = 1)`, names the sheet and sets its position.

**A column's text:**

```java
@Reported(converter = Euro.class, nullText = "no price")
BigDecimal price;
```

Sheet `Product`, with the [`Euro` converter](#converters):

| sku | name | price |
|---|---|---|
| M-100 | Feather Mug | 12.90 EUR |
| H-200 | Camel Hoodie | no price |

- A [converter](#converters) decides the text, and with it what counts as equal; [`nullText`](#null-text) is the
  text of `null` (`-` by default).

**A collection as a column:**

```java
@Reported
@ElementCollection
Set<String> tags;       // one column: [a, b]
```

Sheet `Product`:

| sku | name | tags |
|---|---|---|
| M-100 | Feather Mug | [kitchen, new] |
| H-200 | Camel Hoodie | [] |

- **Where:** `@Reported` on an `@ElementCollection`, `@OneToMany` or `@ManyToMany` field or getter.
- **Order:** the elements are sorted, so the order a database returns doesn't count as a change. A `List` with
  `@OrderColumn` keeps its order, so reordering it is a change. `[]` when empty.
- **Element texts:** basic elements use the attribute's converter (checked against the element type), else the
  entity's, else the default. Entities are their key, embeddables their attributes' texts, joined by `|`; with a
  converter either is one text.
- **Not supported:** maps, collections inside embeddables, and collections as `@ReportKey`; they fail at startup.

**A second header row:** an optional `ColumnTags` bean adds one to the diff reports, e.g. the column names of an
import format.

### 4. Context from other entities (groups)

A sheet can show columns of other entities, so the readers of a report see each entry in its context, e.g. the
genre's name next to every book. Every reported entity has a **group**. An attribute adds itself to the sheet of
another group, and a relationship with `follow = true` is **followed** for a group's sheet to reach it.

**The genre's name in the books' sheet:**

```java
@Entity
@Reported                                // the group: Book.class
public class Book {
    @Id Long id;
    @Reported String title;

    @Reported(follow = true)             // followed for its own sheet, no column itself
    @ManyToOne Genre genre;
}
```

```java
@Entity
@Reported
public class Genre {
    @Id @GeneratedValue Long id;
    @ReportKey String code;

    @Reported                            // a column of the genres' sheet
    @Reported(group = Book.class)        // and of the books' sheet
    String name;
}
```

Sheet `Book`:

| id | title | name |
|---|---|---|
| 1 | Apache DeltaSpike Unleashed | CDI Extensions |
| 3 | Apache Tomcat for Busy People | Servers |

**The relationship as a column too:**

```java
@Reported                                // the column "genre": the genre's key
@Reported(follow = true)                 // followed for its own sheet
@ManyToOne Genre genre;
```

Sheet `Book`:

| id | title | genre | name |
|---|---|---|---|
| 1 | Apache DeltaSpike Unleashed | CDI | CDI Extensions |

**Group markers, so that the genre doesn't need the book class:**

```java
public interface Catalog {               // e.g. in a module both entities see
    interface Books {}
    interface Genres {}
}
```

```java
@Entity
@Reported(group = Catalog.Books.class)
public class Book {
    @Id Long id;

    @Reported(follow = true)
    @ManyToOne Genre genre;
}
```

**A prefix, for names that several entities add:**

```java
@ReportKey
@Reported(group = Catalog.Books.class, addPrefix = true)   // "Genre.code" in the books' sheet
String code;
```

Sheet `Book`, with the genre's name added too:

| id | title | Genre.code | name |
|---|---|---|---|
| 1 | Apache DeltaSpike Unleashed | CDI | CDI Extensions |

**Further along, the shelf's label in the books' sheet (book → genre → shelf),** in `Genre`:

```java
@Reported(follow = true, group = Catalog.Books.class)   // followed for the books' sheet, not for its own
@ManyToOne Shelf shelf;
```

and in `Shelf`:

```java
@Reported(group = Catalog.Books.class)
String label;
```

Sheet `Book`:

| id | title | name | label |
|---|---|---|---|
| 1 | Apache DeltaSpike Unleashed | CDI Extensions | Front |

**A column per path, e.g. for a book's author and publisher, both a `Person`:**

```java
@Reported(group = Catalog.Books.class, useAsMultiColumn = true)   // Person[author].name, Person[publisher].name
String name;
```

Sheet `Book`:

| id | title | Person[author].name | Person[publisher].name |
|---|---|---|---|
| 1 | Apache DeltaSpike Unleashed | Ann | Bob |

**The titles of a genre's books in the genres' sheet (to-many),** in `Genre`:

```java
@Reported(follow = true)
@OneToMany(mappedBy = "genre")
Set<Book> books;                         // followed for its own sheet
```

and in `Book`:

```java
@Reported
@Reported(group = Catalog.Genres.class)  // the genres' sheet: the titles of each genre's books
String title;
```

Sheet `Genre`:

| code | name | title |
|---|---|---|
| CDI | CDI Extensions | [Apache DeltaSpike Unleashed, Taming Apache OpenWebBeans] |
| SRV | Servers | [Apache Tomcat for Busy People] |

- **Groups:** `@Reported(group = …)` on the class, a marker class or interface unique among the reported entities;
  without it, the entity class itself.
- **Adding:** `@Reported(group = X.class)` on an attribute adds it to the sheet of the group `X`, usually next to one
  `@Reported` without a group for its own sheet. Name, converter and null text come from the annotation without a
  group unless it sets its own; its `order` orders it among the columns its entity adds to that sheet.
- **Following:** `@Reported(follow = true)` follows a relationship for the sheet of the annotation's group, like
  every attribute-level `@Reported` by default its own entity's. On the sheet's own entity `follow = true` is enough;
  further along a path, a relationship is followed only with `follow = true` and the sheet's group. One annotation per
  group, for several sheets. It only follows: the relationship is a column only with another `@Reported`.
- **Paths:** only in the attribute's direction; for the other way, map the inverse side, e.g. `@OneToMany(mappedBy =
  …)`. A path may pass several relationships and entities that aren't reported themselves, but no entity twice.
- **Names:** the attribute's name; with `addPrefix` the entity's JPA name first (`Genre.code`).
- **Several paths to one entity:** its columns are added once, along the shortest path; of paths of equal length,
  along the first relationship in declaration order. Limit a relationship's `follow` to steer which path counts, or
  use `useAsMultiColumn` (above) for a column per path.
- **Values:** along to-one relationships one value. Along a to-many relationship each column lists the texts of every
  reached entry, `[Apache DeltaSpike Unleashed, Taming Apache OpenWebBeans]`, in the order of their keys, so the
  columns of one entity line up.
- **Position:** after the sheet's own columns, by the position of their entity's sheet (entities without a sheet
  last), then by path.
- **In the diff:** an added column is part of the entry, so renaming a genre also shows its books as updated.
- **Fails at startup:** an unknown or duplicate group, an added attribute no followed path reaches, `follow = true` on
  an attribute that is no relationship, that sets more than the group, or without a group on an entity without a
  sheet; `addPrefix` or `useAsMultiColumn` without a group, an attribute added to its own entity's sheet, a collection
  added along a to-many relationship, and two columns of the same name in a sheet.

### 5. Reading less

A `SnapshotFilter` restricts what both snapshots of a capture read.

**Only the books of one genre:**

```java
reporting.capture("import-A", SnapshotFilter.where(Book.class, "e.genre.code = :code", Map.of("code", "A")));
```

Other filters, passed the same way:

| Filter | Effect |
|---|---|
| `SnapshotFilter.onlyTypes(Genre.class, Book.class)` | other tables aren't read at all |
| `SnapshotFilter.where(Book.class, "e.genre.code = :code", Map.of("code", "A"))` | a JPQL condition (alias `e`), applied by the database |
| `SnapshotFilter.where(Book.class, (cb, b) -> cb.equal(b.get(Book_.genre).get(Genre_.code), "A"))` | the same, typesafe with JPA Criteria |
| `SnapshotFilter.of(Book.class, b -> b.getGenre().getCode().equals("A"))` | a Java callback per entity |
| `first.and(second)` | both |

- **Query restrictions** (`where`): only matching rows are read. A restriction of an entity also applies to the tables
  of its reported subclasses. The restrictions of one table must be all JPQL or all Criteria. A restriction that
  matches no table fails instead of being ignored.
- **A Java callback** gets the entity, so the entries of the tables it tests are loaded into the persistence context.
  Prefer a query restriction for large tables.
- **Range changes:** an entry that leaves or enters the filter's range during the flow shows up as removed or added.

### 6. Several reports from one capture

An `EntityFilter` narrows a diff to entities, referenced by their classes rather than by names.

**One report per team:**

```java
void write(@Observes ChangeReport report) {
    report.writeTo(dir, "books", EntityFilter.of(Book.class, Genre.class));   // books-added.xlsx, …
    report.writeTo(dir, "audit", EntityFilter.of(AuditEntry.class));          // audit-added.xlsx, …
}
```

- **Excluding instead:** `EntityFilter.excluding(AuditEntry.class)`.
- **Errors:** the errors report is never filtered; each call writes it.
- **More:** `report.diff(filter)`, `report.kinds(filter)`, `report.content(filter)`; in
  core `SnapshotDiff.of(before, after, filter)` (other tables aren't read at all) and `diff.filter(filter)`.
- **Which table a class stands for:** the class itself if it has its own `@Reported`, otherwise its nearest reported
  superclass. A reported subclass has a table of its own and must be listed separately.
- **Fails fast:** a class that isn't a reported entity is rejected when the filter is created.
- **Difference to `SnapshotFilter`:** a `SnapshotFilter` decides what a snapshot reads; an `EntityFilter` decides what
  a diff of two snapshots contains.

### 7. A full report (inventory)

The same reports compared with an empty "before": everything in the database is added. Use it as an inventory, a
baseline, or the first report of a new installation.

**Everything:**

```java
reporting.fullReport("inventory").writeTo(dir);   // inventory-added.xlsx
```

`inventory-added.xlsx`, sheet `Book`: every entry, as added:

| id | title |
|---|---|
| 1 | Apache DeltaSpike Unleashed |
| 2 | Taming Apache OpenWebBeans |

**Some entities:**

```java
reporting.fullReport("books", SnapshotFilter.tables(EntityFilter.of(Book.class))).writeTo(dir);
```

**A large database, streamed into the workbook:**

```java
reporting.writeFullReport("inventory", dir, EntityFilter.ALL);
```

- **The report:** `isFull()` is true, the outcome `COMMITTED`, and there are only added entries and no errors.
- **Transaction:** inside a transaction it also sees that transaction's changes. Outside one it reads the committed
  state (the snapshot flushes only when the `EntityManager` is joined to a transaction).
- **Returned, not fired:** observers of `ChangeReport` react to changes, and a full inventory would look like a huge
  change to them.
- **Streaming:** `writeFullReport` writes the configured formats (or the ones given after the `EntityFilter`). The
  `excel` and `markdown` formats stream it and build no diff in memory: with the
  [file store](#10-large-data-the-file-store-or-your-own-store), or any store that keeps its rows outside the heap,
  memory stays at about one chunk. Other formats build the diff in memory. Tables the `EntityFilter` excludes are not
  read at all.
- **Another `EntityManager`** than the `@Default` one: `fullReport(em, name, filter)` and `writeFullReport(em, name,
  dir, filter, entities)`.

### 8. Comparing with a saved snapshot

Save a snapshot to one file and compare it later with the database, or compare two saved snapshots, e.g. of two
months or two environments.

**Save the current state:**

```java
reporting.saveSnapshot(Path.of("2026-12.deltabook"));
```

**Compare the database with it later:**

```java
reporting.compare("since-december", Path.of("2026-12.deltabook")).writeTo(dir);
```

**Compare two saved snapshots:**

```java
reporting.compare("prod-vs-test", Path.of("prod.deltabook"), Path.of("test.deltabook")).writeTo(dir);
```

**Without CDI:**

```java
Snapshots.save(Snapshots.take(entityManager, model), file);
SnapshotDiff diff = SnapshotDiff.of(Snapshots.load(file), Snapshots.take(entityManager, model));
```

- **The file:** a zip of a `manifest.json` (format, version, the tables with their columns and sizes) and one JSON
  file per table in the file store's format. Written and read as streams, so large snapshots stay out of memory.
  It needs a JSON-P implementation at runtime.
- **Comparing with the database** takes a snapshot now. Only the tables of the saved snapshot count, so a table a
  filter skips isn't reported as removed. With a filter, `compare(entityManager, name, saved, filter)`; use the same
  query restrictions when saving (`saveSnapshot(entityManager, file, filter)`), otherwise entries outside one of the
  ranges show up as added or removed.
- **Changed entities:** if an entity's columns changed since saving, comparing fails and names both column lists.
- **Returned, not fired**, like the full report. The outcome is `COMMITTED` and there are no errors.

### 9. Other report formats

Next to the Excel workbooks, a report can be written as JSON, as Markdown (the workbooks' tables, or a short summary),
or in a format of your own. Each built-in format is a module of its own (all of them are in `deltabook-all`).

**For every report:**

```properties
deltabook.report.formats=excel,markdown   # what writeTo(...) writes; default: excel
```

**For one call:**

```java
report.writeTo(dir, "books", EntityFilter.ALL, "markdown");
```

`books-added.md`, `books-updated.md` and `books-removed.md`: a file per workbook, a table per sheet. E.g.
`books-updated.md`, for the report of the [quick start](#quick-start):

~~~markdown
# book-import: updated

## contents

| sheet | entity | entries |
|---|---|---|
| Book | Book | 1 |

## Book

| row | id | title |
|---|---|---|
| old | 2 | **Taming Apache OpenWebBeans** |
| new | 2 | **Taming Apache OpenWebBeans (2nd ed.)** |
~~~

**A short summary, e.g. for a chat or a pull request:**

```java
report.writeTo(dir, "books", EntityFilter.ALL, "summary");
```

`books.md`:

~~~markdown
# book-import

committed · 1 added, 1 updated, 1 removed · 0 errors

```text
Book: 1 added, 1 updated, 1 removed
  + 3: id=3, title=Apache Tomcat for Busy People
  ~ 2: title Taming Apache OpenWebBeans -> Taming Apache OpenWebBeans (2nd ed.)
  - 4: id=4, title=Apache Click by Example
```
~~~

| Format | Module | Files | Content |
|---|---|---|---|
| `excel` | `deltabook-excel` | `<base>-added.xlsx`, `-updated`, `-removed`, `-errors` | the [workbooks](#reports) |
| `json` | `deltabook-json` | `<base>.json` | name, outcome, full; per entity its columns and its added, updated and removed entries; the errors |
| `markdown` | `deltabook-markdown` | `<base>-added.md`, `-updated`, `-removed`, `-errors` | the workbooks as Markdown: a table per sheet, the changed cells in bold, column tags as a first row in italics |
| `summary` | `deltabook-markdown` | `<base>.md` | a heading, a summary line, the diff as text and a table of the errors, e.g. for a chat |

Each format writes only when the report has something to report. JSON needs a JSON-P implementation at runtime.
A format that isn't on the class path fails with the module to add. `MarkdownReports.render(report.content())` gives
the Markdown texts in memory, like `ExcelReports.render(report.content())` the workbooks; without CDI they take the
diff, the errors and the column tags.

**A format of your own:**

```java
public class TextRenderer implements ReportRenderer {

    @Override
    public String name() {
        return "text"; // deltabook.report.formats=excel,text
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        if (report.diff() == null || report.diff().isEmpty()) {
            return List.of();
        }
        Path file = directory.resolve(baseName + ".txt");
        try {
            Files.createDirectories(directory);
            Files.writeString(file, report.diff().toText());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return List.of(file);
    }
}
```

Register it through the `ServiceLoader` (`META-INF/services/org.os890.deltabook.render.ReportRenderer`) or as a CDI
bean, which wins over a `ServiceLoader` renderer of the same name.

#### Statistics: a summary sheet and an overview

With the module `deltabook-report-stats` on the class path (it is in `deltabook-all`), the `excel` and `markdown`
formats add statistics, only in addition: without the module the reports are exactly the same, with no empty
placeholders.

**Add the module:**

```xml
<dependency>
    <groupId>org.os890.deltabook</groupId>
    <artifactId>deltabook-report-stats</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**Sheet 0 `summary` in every report,** in front of `contents`, e.g. in `book-import-updated.xlsx` (in Markdown: a
section after the heading):

| report | kind | outcome | written at | sheets | entries |
|---|---|---|---|---|---|
| book-import | updated | committed | 2026-12-05 11:40 | 2 | 12 |

| entity | entries | share | changed cells | most changed columns |
|---|---|---|---|---|
| Book | 9 | 75 % | 14 | price (8), title (4), genre (2) |
| Genre | 3 | 25 % | 3 | name (3) |
| total | 12 | 100 % | 17 | |

The added and removed reports have the same summary without the two "changed" columns; the errors report counts the
errors per entity, per field and per message.

**An overview of all reports,** `book-import-overview.xlsx` (`.md`), next to the other reports:

| entity | entries before | entries after | added | updated | removed | changes |
|---|---|---|---|---|---|---|
| Genre | 4 | 5 | 1 | 3 | 0 | 4 |
| Book | 120 | 123 | 5 | 9 | 2 | 16 |
| total | 124 | 128 | 6 | 12 | 2 | 20 |

Above it the report (name, outcome, when it was written, entities, changes, errors), below it the reports written with
their entries. A full report gets both too, also when it is streamed. A report with nothing to report gets no
overview.

**Contributions of your own:** a `ReportContribution` (`deltabook-render`, registered through the `ServiceLoader`)
adds sheets in front of the reports (`leadingSheets`) and reports of its own (`reports`), as format-neutral tables
(`ReportSheet`, `ReportTable`, `ExtraReport`) that the `excel` and `markdown` formats render.

### 10. Large data: the file store or your own store

By default both snapshots are kept in memory as text. For large tables, choose another store with one configuration
entry (MicroProfile Config, or a system property).

**The file store:**

```properties
deltabook.snapshot.storage=file
deltabook.snapshot.directory=/var/tmp/deltabook   # default: java.io.tmpdir
deltabook.snapshot.chunk-rows=10000                # entries per sorted chunk
```

- Each table is sorted in chunks of at most `chunk-rows` entries (the only entries in memory).
- The chunks are written as JSON with the Jakarta JSON Processing streaming API, then merged into one sorted JSON file
  per table.
- The diff merges the files of the two snapshots as streams, so a capture needs about one chunk plus the diff instead
  of two whole snapshots in memory.
- The files are deleted right after the diff, after a rollback, and after a failure.
- It needs a JSON-P implementation at runtime (e.g. Apache Johnzon; application servers include one).

**A store of your own, e.g. in a database:**

```java
public class JdbcSnapshotStore implements SnapshotStore {

    @Override
    public String name() {
        return "jdbc"; // deltabook.snapshot.storage=jdbc
    }

    @Override
    public SnapshotWriter begin(StoreSettings settings) {
        String url = settings.value("deltabook.snapshot.jdbc.url").orElseThrow();
        return new JdbcSnapshotWriter(url); // writes the rows of a snapshot to a table of that database
    }
}
```

Register it through the `ServiceLoader` (`META-INF/services/org.os890.deltabook.core.spi.SnapshotStore`), or as a CDI
bean of type `SnapshotStore`, which can get resources injected. The contract is in the
[reference](#storage-spi); the tests have a complete `JdbcSnapshotStore`, which keeps the rows in a database table and
only the sorted keys in memory.

### 11. Testing business flows

`deltabook-assertj` (test scope) has AssertJ assertions of reports and diffs. `DeltabookAssertions` extends AssertJ's
`Assertions`, so one static import serves both.

**A committed flow:**

```java
assertThat(report).isCommitted().hasNoErrors().diff().hasText("""
        Book: 1 added, 1 updated, 1 removed
          + 4: id=4, name=four, price=40, genre=B
          ~ 2: price 20 -> 25
          - 3: id=3, name=three, price=30, genre=B
        """);
```

**A single change:**

```java
assertThat(report).diff().entity("Book").updated("2").hasChange("price", "20", "25");
```

**A rolled-back flow:**

```java
assertThat(report).isRolledBack().hasErrors("the price must not be negative");
```

**Some entities, or a full report:**

```java
assertThat(report).diff(EntityFilter.of(Genre.class)).hasNoChanges();
assertThat(inventory).isFull().diff().hasCounts("Book", 3, 0, 0);
```

- `hasText` compares with `SnapshotDiff.toText()`, a stable text form of a diff that is also handy for logs.
- Keys are given as their text, with key parts joined by `|`.
- More: `hasKinds(ADDED, UPDATED, REMOVED)`, `hasCounts`, `added(key)`, `removed(key)` and the row assertions.

### 12. Without CDI

`deltabook-core` and the format modules (`deltabook-excel`, `-json`, `-markdown`) work on their own, with any JPA
provider.

**A resource-local flow:**

```java
SnapshotModel model = SnapshotModel.of(entityManagerFactory.getMetamodel());   // once per persistence unit

entityManager.getTransaction().begin();
Snapshot before = Snapshots.take(entityManager, model);
// ... business logic ...
Snapshot after = Snapshots.take(entityManager, model);
entityManager.getTransaction().commit();

SnapshotDiff diff = SnapshotDiff.of(before, after);
Map<ReportKind, byte[]> workbooks = ExcelReports.render(diff, List.of(), null);   // errors, column tags
```

- **A filter:** `Snapshots.take(entityManager, model, filter)`.
- **Another store:** `Snapshots.take(entityManager, model, filter, store, settings)`, e.g. with
  `SnapshotStores.chosen(StoreSettings.systemProperties(), List.of())`. Close such a snapshot to release its data.

### 13. Resource-local or JTA

deltabook takes the transaction type from the persistence unit (`EntityManagerFactory.getTransactionType()`).

**JTA** (an application server, or a JTA transaction manager in CDI SE): nothing to do. The report follows the
transaction by itself, through the `TransactionSynchronizationRegistry`. It is taken from a CDI bean, or else from
JNDI (`java:comp/TransactionSynchronizationRegistry`).

**Resource-local, deltabook commits or rolls back:**

```java
reporting.commit(entityManager);     // instead of entityManager.getTransaction().commit()
reporting.rollback(entityManager);   // instead of entityManager.getTransaction().rollback()
```

**Resource-local, the application commits or rolls back itself:**

```java
entityManager.getTransaction().commit();
reporting.completed(entityManager, true);   // false after a rollback
```

**Resource-local, in a transaction interceptor** (as in `deltabook-demo`, with a `@RequestScoped EntityManager`
producer):

```java
@Interceptor @InTransaction @Priority(Interceptor.Priority.APPLICATION)
public class TransactionInterceptor {
    @Inject EntityManager entityManager;
    @Inject ChangeReporting reporting;

    @AroundInvoke
    Object inTransaction(InvocationContext invocation) throws Exception {
        entityManager.getTransaction().begin();
        try {
            Object result = invocation.proceed();
            reporting.commit(entityManager);
            return result;
        } catch (Exception | Error e) {
            reporting.rollback(entityManager);
            throw e;
        }
    }
}
```

- **Why a signal:** JPA has no completion callback for resource-local transactions. Without the signal a
  resource-local capture produces no report.
- **The `EntityManager`:** either way, the capture's `EntityManager` must be the business flow's own.
  `capture(name)` uses the `@Default EntityManager` bean, which must be contextual, e.g. a container-managed
  transaction-scoped one, or one the application produces as `@RequestScoped`. `capture(entityManager, name[,
  filter])` takes it explicitly.

## Reference

### Reports

Every cell is text, so long numbers and canonical values stay exact. The workbooks are written with POI's streaming
API.

- **added / removed**: the first sheet is `contents` (sheet, entity, entries). Then one sheet per entity that has
  entries: a frozen, bold header row (key columns grey) and one row per entry in key order.
- **updated**: same layout, plus a leading `row` column. Each entry gets an `old` row and a `new` row, and the changed
  cells are yellow.
- **errors**: one sheet `errors` with `entity`, `key`, `field`, `message`, plus every detail name used by
  `ReportError.with(...)`.

Values are the converters' texts (`-` for `null` unless [configured](#null-text)). Keys sort numerically where
possible (`9` before `10`).

### Converters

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
  `toString`. The exceptions are values whose `toString` isn't stable or canonical:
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

### Configuration

Read through MicroProfile Config when its API and an implementation are present (a live system property also counts),
otherwise from system properties. Read on every use, so changes take effect.

| Entry | Default | Meaning |
|---|---|---|
| `deltabook.snapshot.storage` | `memory` | the snapshot store: `memory`, `file`, or a custom store's `name()` |
| `deltabook.snapshot.directory` | `java.io.tmpdir` | the file store's directory (one subdirectory per snapshot) |
| `deltabook.snapshot.chunk-rows` | `10000` | the file store's entries per sorted chunk |
| `deltabook.validate` | `true` | `false` turns the [startup check](#startup-check) off |
| `deltabook.report.formats` | `excel` | the [formats](#9-other-report-formats) `ChangeReport.writeTo(...)` writes: `excel`, `json`, `markdown`, `summary`, or a custom renderer's `name()` |

A custom store reads its own entries from the `StoreSettings` it gets.

### Storage SPI

A store implements `org.os890.deltabook.core.spi.SnapshotStore`:

- **Selection:** its `name()` is the value of `deltabook.snapshot.storage`. A CDI bean of type `SnapshotStore` wins over
  a `ServiceLoader` store of the same name. The built-in stores, `memory` and `file`, are registered the same way.
- **Writing:** `begin(settings)` returns a `SnapshotWriter` that gets the tables one after the other. Each table's
  `TableWriter` gets its rows in any order.
- **Reading:** `TableWriter.finish()` returns a `TableSource` that reads the rows back in key order (`Key.compareTo`).
- **Releasing:** closing the finished `SnapshotSource` releases the stored data; `SnapshotWriter.abort()` releases it
  after a failure.
- **Duplicate keys** may be reported while writing (`TableWriter.duplicateKey`). The diff also checks for duplicates
  and for keys out of order.
- **Threads:** one store instance serves every capture, so it must be stateless or thread-safe.

### Startup check

`deltabook-cdi` registers a portable extension. At `AfterDeploymentValidation` it builds the snapshot model of every
persistence unit behind an `EntityManagerFactory` or `EntityManager` bean, with any qualifier, activating a request
context for a request-scoped one.

- **Unsupported entities stop the startup:** a wrong converter type, duplicate orders, a key cycle and the like make
  the application fail to start, instead of failing at the first capture. Every problem is also logged, because not
  every container puts it into its exception.
- **Unavailable beans don't:** a bean that can't be created at startup is skipped with a warning.
- **Reuse:** the models are kept for the captures.
- **Opt-out:** `deltabook.validate=false`.

### How it works

- **Snapshot model** (`SnapshotModel.of(metamodel)`, built once per persistence unit from the JPA metamodel): it
  covers every entity with a class-level `@Reported`, and the attributes with `@Reported`. Supported attributes are
  basic attributes, embedded values, to-one references, collections, `@IdClass` and `@EmbeddedId` keys, and both
  field and property access. The columns other entities add to a sheet come from walking the relationships that
  follow its group, once, when the model is built.
- **Snapshots** (`Snapshots.take`, JPA API only):
  - Inside a transaction, the caller's `EntityManager` is flushed first, so the snapshot sees the transaction's
    uncommitted state.
  - Each table is read by one **projection query** of its column values, with to-one references left-joined and
    `TYPE(e)` when reported subclasses have tables of their own.
  - A projection returns values, not entities, so the caller's persistence context stays untouched (apart from the
    Java filter and reference converters). A snapshot holds only text, in the configured store.
- **The diff** merges two snapshots table by table, in key order, as streams.
- **After the transaction:**
  - **JTA vs. resource-local** is decided by the persistence unit's transaction type. Providers may hand out an
    `EntityTransaction` even for a JTA unit, so that isn't a reliable signal.
  - **JTA:** a `Synchronization` registered with the `TransactionSynchronizationRegistry`.
  - **Resource-local:** the application's signal.
  - It deliberately doesn't use `@Observes(during = AFTER_SUCCESS)`. Without a JTA integration of the CDI container
    (plain Weld SE or OpenWebBeans SE), transactional observers are notified immediately, before the commit.
  - The `ChangeReport` event fires synchronously in the completing thread. An exception in an observer is logged,
    because it can't undo the commit.
- **Client proxies:** the model cache is keyed by `em.getEntityManagerFactory()`, which returns the real factory even
  through a CDI client proxy. `unwrap` doesn't, because Weld replaces a returned `this` with the proxy.

### Notes and limits

- A capture needs an active transaction. Close it inside the transaction; changes made after `close()` are not part
  of the diff.
- The snapshot reads every row of every reported entity that the filter doesn't exclude. With the default memory
  store it keeps them as text in memory, twice. For large tables, use query restrictions and/or the file store. The
  diff itself always stays in memory.
- Bulk `UPDATE`/`DELETE` statements are visible, because the snapshot reads the database state.
- **Collections** are read by one more query per collection, with the same query restrictions; so is every column
  added along a to-many relationship. Their texts per entry are kept in memory while a table is read, also with the
  file store. A text longer than an Excel cell holds (32,767 characters) is cut, ending with `…`.
- **Groups:** columns added along to-one relationships are read by the table's query through left joins. A path
  visits no entity twice, so an entity can't add columns to its own sheet, e.g. a manager's name next to each
  employee.
- The reports are produced after the commit, so a failure while writing them can't roll the data back.
- With `-Xlint:try`, javac warns about a try-with-resources capture that the block never references. Use
  `@SuppressWarnings("try")` or reference the capture, e.g. for `addError`.
- **Tested** on Weld SE and OpenWebBeans SE, with Hibernate and H2:
  - resource-local transactions;
  - JTA with the Geronimo transaction manager (commit, updates, rollback, marked for rollback, no transaction), where
    deltabook follows the transaction through its `TransactionSynchronizationRegistry` without any signal from the
    application;
  - the memory and file stores, a custom `ServiceLoader` store (JDBC) and a CDI-bean store.
- **Not tested yet:** the JNDI lookup of the registry (the tests provide it as a CDI bean), a full application
  server, and JPA providers other than Hibernate.

### Modules

| Module | Contents | Dependencies |
|---|---|---|
| `deltabook-all` | all in one: `deltabook-cdi`, every format and the report statistics | cdi, excel, json, markdown, report-stats |
| `deltabook-api` | `@Reported`, `@ReportKey`, `ReportConverter`, `DefaultReportConverter` | none |
| `deltabook-core` | snapshot model, snapshots, diff, `SnapshotFilter`, `QueryRestriction`, `EntityFilter`, `ReportError`, `ReportKind`, `ColumnTags`; the storage SPI (`spi`), the memory and file stores and saved snapshots (`store`) | JPA API, JSON-P API (provided; an implementation only for the file store) |
| `deltabook-render` | the renderer SPI (`ReportRenderer`, `ReportContent`, `ReportRenderers`) and the contribution SPI (`ReportContribution`, `ReportSheet`, `ReportTable`, `ExtraReport`, `ReportContributions`) | core |
| `deltabook-excel` | the format `excel`: `ExcelReports`, `ExcelRenderer` | core, render, Apache POI |
| `deltabook-json` | the format `json`: `JsonRenderer` | core, render, JSON-P API (provided; an implementation at runtime) |
| `deltabook-markdown` | the formats `markdown` and `summary`: `MarkdownReports`, `MarkdownRenderer`, `SummaryRenderer` | core, render |
| `deltabook-report-stats` | the [statistics](#statistics-a-summary-sheet-and-an-overview): a `summary` sheet in front of every report and an `overview` report (`ReportStats`, a `ReportContribution`) | core, render |
| `deltabook-cdi` | `ChangeReporting`, `ChangeCapture`, `ChangeReport`, `DeltabookExtension` (startup check) | core, render; CDI, JPA, JTA APIs (provided); MicroProfile Config API (provided, optional) |
| `deltabook-assertj` | `DeltabookAssertions`: assertions of reports and diffs | cdi, AssertJ |
| `deltabook-tests` | shared CDI scenarios: entities, request-scoped `EntityManager`, resource-local and JTA transaction interceptors, flows, and the stores (`JdbcSnapshotStore`, a CDI-bean store). Hibernate is the provider, Geronimo the JTA environment, with SmallRye Config and Apache Johnzon | not published |
| `deltabook-tests-weld`, `deltabook-tests-owb` | the scenarios on Weld SE and on OpenWebBeans SE | not published |
| `deltabook-demo` | a catalog import with three business flows | not published |
| `deltabook-docs` | checks the listings of this README with the project's Checkstyle rules | not published |

A domain module that only needs the annotations depends on `deltabook-api`. An application depends on
`deltabook-all`, or on `deltabook-cdi` and the format modules it needs: a format module on the class path registers
its formats through the `ServiceLoader`; `excel`, the default format, needs `deltabook-excel`.

### Build and demo

```
./mvnw clean verify                         # all modules and tests (Weld and OpenWebBeans)
./mvnw install -DskipTests
./mvnw -pl deltabook-demo exec:exec          # Weld; reports in deltabook-demo/target/deltabook-reports
./mvnw -pl deltabook-demo exec:exec -Powb    # the same on OpenWebBeans
```

The build checks, in the `validate` phase, so before anything is compiled:
- **Apache RAT** (`apache-rat-plugin`, run once from the root): every file carries the Apache License 2.0. Only
  `.mvn/jvm.config` is excluded, because it has no comment syntax.
- **Checkstyle** (`checkstyle/checkstyle.xml`): the license header of every Java file, the code style (4 spaces,
  120 columns, imports, braces, naming), and the spec-APIs-only rule. The library modules must not import Hibernate,
  Weld, OpenWebBeans, Johnzon or SmallRye classes; the tests and the demo may (`checkstyle/suppressions.xml`).
- **The README's listings** (`deltabook-docs`, a test): every Java listing passes the same Checkstyle rules, checked as
  a file, a class body or a method body. Every listing fits 120 columns, with no tabs and no trailing whitespace.

The versions are pinned in the root `pom.xml`. `jaxb-runtime`, `commons-codec` and `log4j-api` are pinned to
patch releases newer than the ones Hibernate (the tests' JPA provider) and POI ask for, because those were the ones in
the local repository when the project was created.

## License

[Apache License 2.0](LICENSE)
