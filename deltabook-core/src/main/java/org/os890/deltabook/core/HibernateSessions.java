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

import java.util.Objects;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;

import org.hibernate.engine.spi.PersistenceContext;
import org.hibernate.engine.spi.SessionImplementor;

/**
 * The Hibernate session behind an {@code EntityManager}, also behind a CDI client proxy.
 *
 * <p>{@code entityManager.unwrap(Session.class)} does not work through every client proxy: the session's {@code
 * unwrap} returns the session itself, and a client proxy that replaces a returned {@code this} by itself (Weld) gives
 * back the proxy. The persistence context is another object, so unwrapping it and asking it for its session reaches the
 * session.
 */
public final class HibernateSessions {

    private HibernateSessions() {}

    /**
     * The session of the {@code EntityManager} (for a contextual one: of the current context).
     *
     * @throws IllegalArgumentException when the {@code EntityManager} is not Hibernate's
     */
    public static SessionImplementor of(EntityManager entityManager) {
        Objects.requireNonNull(entityManager, "entityManager");
        if (entityManager instanceof SessionImplementor session) {
            return session;
        }
        try {
            if (entityManager.unwrap(PersistenceContext.class).getSession() instanceof SessionImplementor session) {
                return session;
            }
        } catch (PersistenceException | IllegalStateException | ClassCastException notThisWay) {
            // e.g. an EntityManager wrapper that only unwraps to the session; try that
        }
        try {
            Object session = entityManager.unwrap(SessionImplementor.class);
            if (session instanceof SessionImplementor implementor) {
                return implementor;
            }
        } catch (PersistenceException | IllegalStateException | ClassCastException notThisWayEither) {
            // reported below
        }
        throw new IllegalArgumentException("the EntityManager " + entityManager.getClass().getName()
                + " is not backed by a Hibernate session (deltabook needs Hibernate ORM)");
    }
}
