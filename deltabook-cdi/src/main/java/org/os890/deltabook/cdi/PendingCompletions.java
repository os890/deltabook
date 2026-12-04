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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import jakarta.persistence.EntityTransaction;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;

/** The synchronizations of resource-local transactions until the application signals their completion. */
final class PendingCompletions {

    private final Map<EntityTransaction, List<Synchronization>> pending =
            Collections.synchronizedMap(new WeakHashMap<>());

    void add(EntityTransaction transaction, Synchronization synchronization) {
        pending.computeIfAbsent(transaction, ignored -> Collections.synchronizedList(new ArrayList<>()))
                .add(synchronization);
    }

    /** Completes the synchronizations of the transaction, in registration order; returns how many. */
    int complete(EntityTransaction transaction, boolean committed) {
        List<Synchronization> synchronizations = pending.remove(transaction);
        if (synchronizations == null) {
            return 0;
        }
        int status = committed ? Status.STATUS_COMMITTED : Status.STATUS_ROLLEDBACK;
        List<Synchronization> all;
        synchronized (synchronizations) {
            all = List.copyOf(synchronizations);
        }
        all.forEach(synchronization -> synchronization.afterCompletion(status));
        return all.size();
    }
}
