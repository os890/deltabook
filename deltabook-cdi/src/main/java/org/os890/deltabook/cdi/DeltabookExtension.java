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
package org.os890.deltabook.cdi;

import java.lang.System.Logger.Level;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import jakarta.enterprise.context.control.RequestContextController;
import jakarta.enterprise.context.spi.CreationalContext;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.spi.AfterDeploymentValidation;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.inject.spi.Extension;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.os890.deltabook.core.SnapshotModel;

/**
 * Checks the reported entities when the application starts: the snapshot model of every persistence unit that an
 * {@code EntityManagerFactory} or {@code EntityManager} bean (any qualifier) belongs to is built, so an unsupported
 * entity, attribute or converter fails the deployment instead of the first capture. The models are kept for the
 * captures.
 *
 * <p>A bean that cannot be obtained at startup is skipped with a warning (its model is checked at its first capture).
 * The configuration entry {@value #VALIDATE}{@code =false} (MicroProfile Config, else a system property) turns the
 * check off.
 */
public class DeltabookExtension implements Extension {

    /** The configuration entry that turns the check at startup off ({@code false}). */
    public static final String VALIDATE = "deltabook.validate";

    private static final System.Logger LOG = System.getLogger(DeltabookExtension.class.getName());

    void validate(@Observes AfterDeploymentValidation event, BeanManager beanManager) {
        if (DeltabookConfig.value(VALIDATE).map(String::trim).filter("false"::equalsIgnoreCase).isPresent()) {
            return;
        }
        Set<Bean<?>> factories = beanManager.getBeans(EntityManagerFactory.class, Any.Literal.INSTANCE);
        Set<Bean<?>> managers = beanManager.getBeans(EntityManager.class, Any.Literal.INSTANCE);
        if (factories.isEmpty() && managers.isEmpty()) {
            return;
        }
        ChangeReporting reporting = reference(beanManager, ChangeReporting.class);
        Set<String> problems = new HashSet<>();
        for (Bean<?> bean : factories) {
            check(event, beanManager, bean, EntityManagerFactory.class, reporting::model, problems);
        }
        if (managers.isEmpty()) {
            return;
        }
        // a request-scoped EntityManager (the usual one of a CDI SE application) needs an active request context
        RequestContextController requests = reference(beanManager, RequestContextController.class);
        boolean activated = requests.activate();
        try {
            for (Bean<?> bean : managers) {
                check(event, beanManager, bean, EntityManager.class, reporting::model, problems);
            }
        } finally {
            if (activated) {
                requests.deactivate();
            }
        }
    }

    private static <T> void check(
            AfterDeploymentValidation event,
            BeanManager beanManager,
            Bean<?> bean,
            Class<T> type,
            Function<T, SnapshotModel> modelOf,
            Set<String> problems) {
        CreationalContext<?> context = beanManager.createCreationalContext(bean);
        try {
            T reference;
            try {
                reference = type.cast(beanManager.getReference(bean, type, context));
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "deltabook cannot check the reported entities of " + bean + " at startup", e);
                return;
            }
            try {
                modelOf.apply(reference);
            } catch (IllegalStateException unsupported) {
                // the same persistence unit may be behind several beans: one problem each
                if (problems.add(unsupported.getMessage())) {
                    // logged as well: not every container shows the problems in its exception
                    LOG.log(Level.ERROR, unsupported.getMessage());
                    event.addDeploymentProblem(unsupported);
                }
            }
        } finally {
            context.release();
        }
    }

    private static <T> T reference(BeanManager beanManager, Class<T> type) {
        Bean<?> bean = beanManager.resolve(beanManager.getBeans(type));
        return type.cast(beanManager.getReference(bean, type, beanManager.createCreationalContext(bean)));
    }
}
