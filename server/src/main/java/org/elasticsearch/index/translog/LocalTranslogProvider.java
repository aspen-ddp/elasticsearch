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
import org.elasticsearch.index.engine.TranslogOperationAsserter;

import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The translog in local files under the shard's translog path: Elasticsearch's own {@link Translog}. Used for every shard unless a
 * plugin supplies another provider.
 */
public final class LocalTranslogProvider implements TranslogProvider {

    public static final LocalTranslogProvider INSTANCE = new LocalTranslogProvider();

    private LocalTranslogProvider() {}

    @Override
    public EngineTranslog openTranslog(
        EngineConfig config,
        String translogUUID,
        TranslogDeletionPolicy deletionPolicy,
        LongSupplier globalCheckpointSupplier,
        LongSupplier primaryTermSupplier,
        Consumer<LongsRef> persistedSequenceNumbersConsumer
    ) throws IOException {
        return new Translog(
            config.getTranslogConfig(),
            translogUUID,
            deletionPolicy,
            globalCheckpointSupplier,
            primaryTermSupplier,
            persistedSequenceNumbersConsumer,
            TranslogOperationAsserter.withEngineConfig(config)
        );
    }

    @Override
    public long readGlobalCheckpoint(ShardTranslogContext shard, String translogUUID) throws IOException {
        return Translog.readGlobalCheckpoint(shard.translogConfig().getTranslogPath(), translogUUID);
    }

    @Override
    public String createEmptyTranslog(
        ShardTranslogContext shard,
        long initialGlobalCheckpoint,
        long primaryTerm,
        @Nullable String translogUUID
    ) throws IOException {
        return Translog.createEmptyTranslog(
            shard.translogConfig().getTranslogPath(),
            shard.shardId(),
            initialGlobalCheckpoint,
            primaryTerm,
            translogUUID,
            null
        );
    }

    @Override
    public TranslogStats readTranslogStats(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException {
        try (Translog translog = openReadOnly(config, translogUUID, deletionPolicy)) {
            return translog.stats();
        }
    }

    @Override
    public TranslogStats trimUnreferencedTranslog(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException {
        try (Translog translog = openReadOnly(config, translogUUID, deletionPolicy)) {
            translog.trimUnreferencedReaders();
            assert translog.currentFileGeneration() == translog.getMinFileGeneration()
                : "translog was not trimmed "
                    + " current gen "
                    + translog.currentFileGeneration()
                    + " != min gen "
                    + translog.getMinFileGeneration();
            return translog.stats();
        }
    }

    private static Translog openReadOnly(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException {
        return new Translog(
            config.getTranslogConfig(),
            translogUUID,
            deletionPolicy,
            config.getGlobalCheckpointSupplier(),
            config.getPrimaryTermSupplier(),
            seqNo -> {},
            TranslogOperationAsserter.DEFAULT
        );
    }
}
