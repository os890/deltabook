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
package org.os890.deltabook.tests.store;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.enterprise.context.ApplicationScoped;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;
import org.os890.deltabook.core.store.MemorySnapshotStore;

/** A store as a CDI bean ({@value #NAME}): in memory, counting the snapshots taken and not yet released. */
@ApplicationScoped
public class RecordingSnapshotStore implements SnapshotStore {

    public static final String NAME = "recording";

    private final AtomicInteger taken = new AtomicInteger();

    private final AtomicInteger open = new AtomicInteger();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public SnapshotWriter begin(StoreSettings settings) {
        SnapshotWriter memory = new MemorySnapshotStore().begin(settings);
        return new SnapshotWriter() {
            @Override
            public TableWriter table(String entity, List<Column> columns) {
                return memory.table(entity, columns);
            }

            @Override
            public SnapshotSource finish() {
                SnapshotSource snapshot = memory.finish();
                taken.incrementAndGet();
                open.incrementAndGet();
                return new SnapshotSource() {
                    private boolean closed;

                    @Override
                    public List<? extends TableSource> tables() {
                        return snapshot.tables();
                    }

                    @Override
                    public synchronized void close() {
                        if (!closed) {
                            closed = true;
                            open.decrementAndGet();
                        }
                    }
                };
            }

            @Override
            public void abort() {
                memory.abort();
            }
        };
    }

    public int taken() {
        return taken.get();
    }

    public int open() {
        return open.get();
    }
}
