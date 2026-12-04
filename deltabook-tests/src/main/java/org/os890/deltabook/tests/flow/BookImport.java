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
package org.os890.deltabook.tests.flow;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.os890.deltabook.cdi.ChangeCapture;
import org.os890.deltabook.cdi.ChangeReporting;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.tests.infra.InTransaction;
import org.os890.deltabook.tests.model.Note;
import org.os890.deltabook.tests.model.Book;
import org.os890.deltabook.tests.model.Genre;

/**
 * A business flow: the delivered books replace the stored ones (of the delivered genres' codes when a genre filter is
 * given). A negative price is an error; errors roll the import back unless {@code lenient}.
 */
@ApplicationScoped
public class BookImport {

    @Inject
    EntityManager entityManager;

    @Inject
    ChangeReporting reporting;

    /** Imports the books; returns the number of reports observed before the commit (always 0). */
    @ActivateRequestContext
    @InTransaction
    public int run(List<BookData> books, IntSupplier reportsSoFar) {
        try (ChangeCapture capture = reporting.capture("book-import")) {
            apply(books, capture, null, false);
        }
        return reportsSoFar.getAsInt();
    }

    /** Imports the books; errors are reported but the import is committed. */
    @ActivateRequestContext
    @InTransaction
    public void runLenient(List<BookData> books) {
        try (ChangeCapture capture = reporting.capture("book-import")) {
            apply(books, capture, null, true);
        }
    }

    /** Imports the books of one genre; only that genre's books are part of the snapshots. */
    @ActivateRequestContext
    @InTransaction
    public void runForGenre(String genre, List<BookData> books) {
        SnapshotFilter onlyGenre = SnapshotFilter.of(
                Book.class, book -> book.getGenre() != null && book.getGenre().getCode().equals(genre));
        try (ChangeCapture capture = reporting.capture("import-" + genre, onlyGenre)) {
            apply(books, capture, genre, false);
        }
    }

    /** Leaves the capture open: the commit gets a report without a diff. */
    @ActivateRequestContext
    @InTransaction
    public void runWithoutClosing(List<BookData> books) {
        ChangeCapture capture = reporting.capture("unclosed");
        apply(books, capture, null, true);
        capture.addError("forgot to close");
    }

    /** Changes only what is not reported: no diff. */
    @ActivateRequestContext
    @InTransaction
    @SuppressWarnings("try") // closed explicitly to read the diff inside the block
    public boolean touchOnly() {
        try (ChangeCapture capture = reporting.capture("touch")) {
            entityManager
                    .createQuery("select t from Book t", Book.class)
                    .getResultList()
                    .forEach(book -> book.update(book.getName(), book.getPrice(), book.getGenre()));
            entityManager.persist(new Note("not reported"));
            capture.close();
            return capture.diff().orElseThrow().isEmpty();
        }
    }

    private void apply(List<BookData> books, ChangeCapture capture, String onlyGenre, boolean lenient) {
        Map<String, Genre> genres = new HashMap<>();
        entityManager
                .createQuery("select g from Genre g", Genre.class)
                .getResultList()
                .forEach(genre -> genres.put(genre.getCode(), genre));
        for (BookData data : books) {
            if (data.price().signum() < 0) {
                capture.addError(ReportError.of("the price must not be negative")
                        .on("Book", data.id())
                        .at("price")
                        .with("delivered", data.price()));
                continue;
            }
            Genre genre = genres.computeIfAbsent(data.genre(), code -> {
                Genre created = new Genre(code, "Genre " + code);
                entityManager.persist(created);
                return created;
            });
            Book book = entityManager.find(Book.class, data.id());
            if (book == null) {
                book = new Book(data.id());
                entityManager.persist(book);
            }
            // also unchanged books are updated: only their (not reported) timestamp changes
            book.update(data.name(), data.price(), genre);
        }
        Set<Long> delivered = books.stream().map(BookData::id).collect(Collectors.toSet());
        for (Book stored : entityManager.createQuery("select t from Book t", Book.class).getResultList()) {
            boolean inScope = onlyGenre == null || onlyGenre.equals(stored.getGenre().getCode());
            if (inScope && !delivered.contains(stored.getId())) {
                entityManager.remove(stored);
            }
        }
        if (capture.hasErrors() && !lenient) {
            throw new ImportFailedException(capture.errors().size());
        }
    }
}
