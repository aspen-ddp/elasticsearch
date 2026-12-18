/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */
package org.elasticsearch.index.translog;

import org.apache.lucene.util.LongsRef;
import org.elasticsearch.core.Nullable;
import org.elasticsearch.index.engine.EngineConfig;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * A {@link LocalTranslogProvider} that records each call, so tests can show that a shard reaches its translog only through the
 * provider on its config.
 */
public class RecordingTranslogProvider implements TranslogProvider {

    /** One call: the operation's method name and the translog UUID it was given or returned. */
    public record Call(String operation, String translogUUID) {}

    private final List<Call> calls = new CopyOnWriteArrayList<>();

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    @Override
    public EngineTranslog openTranslog(
        EngineConfig config,
        String translogUUID,
        TranslogDeletionPolicy deletionPolicy,
        LongSupplier globalCheckpointSupplier,
        LongSupplier primaryTermSupplier,
        Consumer<LongsRef> persistedSequenceNumbersConsumer
    ) throws IOException {
        calls.add(new Call("openTranslog", translogUUID));
        return LocalTranslogProvider.INSTANCE.openTranslog(
            config,
            translogUUID,
            deletionPolicy,
            globalCheckpointSupplier,
            primaryTermSupplier,
            persistedSequenceNumbersConsumer
        );
    }

    @Override
    public long readGlobalCheckpoint(ShardTranslogContext shard, String translogUUID) throws IOException {
        calls.add(new Call("readGlobalCheckpoint", translogUUID));
        return LocalTranslogProvider.INSTANCE.readGlobalCheckpoint(shard, translogUUID);
    }

    @Override
    public String createEmptyTranslog(
        ShardTranslogContext shard,
        long initialGlobalCheckpoint,
        long primaryTerm,
        @Nullable String translogUUID
    ) throws IOException {
        final String uuid = LocalTranslogProvider.INSTANCE.createEmptyTranslog(shard, initialGlobalCheckpoint, primaryTerm, translogUUID);
        calls.add(new Call("createEmptyTranslog", uuid));
        return uuid;
    }

    @Override
    public TranslogStats readTranslogStats(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException {
        calls.add(new Call("readTranslogStats", translogUUID));
        return LocalTranslogProvider.INSTANCE.readTranslogStats(config, translogUUID, deletionPolicy);
    }

    @Override
    public TranslogStats trimUnreferencedTranslog(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException {
        calls.add(new Call("trimUnreferencedTranslog", translogUUID));
        return LocalTranslogProvider.INSTANCE.trimUnreferencedTranslog(config, translogUUID, deletionPolicy);
    }
}
