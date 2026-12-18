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
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Where a shard's translog lives. Every shard-level operation on the translog goes through the provider on the shard's
 * {@link EngineConfig}, so a plugin (see {@link org.elasticsearch.plugins.EnginePlugin#getTranslogProvider}) can keep the translog
 * somewhere other than local files, such as beside the shard's data in the store. {@link LocalTranslogProvider} keeps it in local
 * files, as Elasticsearch always has.
 * <p>
 * This interface is new and may change.
 */
public interface TranslogProvider {

    /** Opens the translog with UUID {@code translogUUID} for an engine to write. */
    EngineTranslog openTranslog(
        EngineConfig config,
        String translogUUID,
        TranslogDeletionPolicy deletionPolicy,
        LongSupplier globalCheckpointSupplier,
        LongSupplier primaryTermSupplier,
        Consumer<LongsRef> persistedSequenceNumbersConsumer
    ) throws IOException;

    /** Reads the last durable global checkpoint of the translog with UUID {@code translogUUID}, without opening it for writing. */
    long readGlobalCheckpoint(ShardTranslogContext shard, String translogUUID) throws IOException;

    /**
     * Creates an empty translog, replacing any translog the shard had, and returns its UUID ({@code translogUUID} when given).
     */
    String createEmptyTranslog(ShardTranslogContext shard, long initialGlobalCheckpoint, long primaryTerm, @Nullable String translogUUID)
        throws IOException;

    /** Reads statistics of a translog no engine writes, for an engine that does not open one. */
    TranslogStats readTranslogStats(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy) throws IOException;

    /**
     * Releases what {@code deletionPolicy} no longer needs from a translog no engine writes, and returns its statistics after.
     */
    TranslogStats trimUnreferencedTranslog(EngineConfig config, String translogUUID, TranslogDeletionPolicy deletionPolicy)
        throws IOException;
}
