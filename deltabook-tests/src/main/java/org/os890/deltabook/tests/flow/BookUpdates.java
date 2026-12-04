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
import java.util.stream.Collectors;
import jakarta.persistence.EntityManager;

import org.os890.deltabook.cdi.ChangeCapture;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.tests.model.Book;
import org.os890.deltabook.tests.model.Genre;

/**
 * The business logic of the book imports: the delivered books replace the stored ones (of one genre when given). A
 * negative price is an error; errors fail the import unless {@code lenient}.
 */
public final class BookUpdates {

    private BookUpdates() {}

    public static void apply(
            EntityManager entityManager,
            List<BookData> books,
            ChangeCapture capture,
            String onlyGenre,
            boolean lenient) {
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
