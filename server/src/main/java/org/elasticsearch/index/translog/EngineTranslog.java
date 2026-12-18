/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */
package org.elasticsearch.index.translog;

import org.elasticsearch.common.unit.ByteSizeValue;
import org.elasticsearch.index.engine.IndexOperationBatch;

import java.io.Closeable;
import java.io.IOException;

/**
 * The translog as an engine writes and reads it. {@link Translog} keeps it in local files; a plugin may keep it
 * elsewhere, which is why the engine depends on this interface and not on the class. A {@link Translog.Location} is
 * opaque to the engine except for its ordering and its generation: locations from one translog compare in write order,
 * and within one translog generations only grow.
 * <p>
 * This interface is new and may change.
 */
public interface EngineTranslog extends Closeable {

    /** Adds an operation and returns where it was written. */
    Translog.Location add(Translog.Operation operation) throws IOException;

    /** Adds a batch of index operations as one record and returns where it was written. */
    Translog.Location add(IndexOperationBatch.TranslogRecord batch) throws IOException;

    /** Makes every operation added so far durable. */
    void sync() throws IOException;

    /** Whether operations have been added since the last sync. */
    boolean syncNeeded();

    /**
     * Makes the operations up to and including {@code location} durable, with {@code globalCheckpoint}.
     *
     * @return whether a sync was needed
     */
    boolean ensureSynced(Translog.Location location, long globalCheckpoint) throws IOException;

    /** The global checkpoint last made durable. */
    long getLastSyncedGlobalCheckpoint();

    /**
     * Reads the operation at {@code location}, or row {@code rowIndex} of the batch there. A single operation is read
     * with a negative row; a batch read with a negative row throws. Returns {@code null} if it is no longer retained.
     */
    Translog.Operation readOperation(Translog.Location location, int rowIndex) throws IOException;

    /** A snapshot of the operations with sequence numbers in {@code [fromSeqNo, toSeqNo]}. */
    Translog.Snapshot newSnapshot(long fromSeqNo, long toSeqNo) throws IOException;

    /** Where the last operation was written. */
    Translog.Location getLastWriteLocation();

    /** The highest sequence number added, or {@code NO_OPS_PERFORMED}. */
    long getMaxSeqNo();

    /** The generation now being written. */
    long currentFileGeneration();

    /** The translog UUID with the generation now being written. */
    Translog.TranslogGeneration getGeneration();

    /** The lowest generation holding an operation with a sequence number at or above {@code seqNo}. */
    Translog.TranslogGeneration getMinGenerationForSeqNo(long seqNo);

    /** The bytes held from {@code minGeneration} on. */
    long sizeInBytesByMinGen(long minGeneration);

    /** Whether the current generation has grown past the generation threshold. */
    boolean shouldRollGeneration();

    /** Syncs and starts a new generation. */
    void rollGeneration() throws IOException;

    /** Releases what the deletion policy no longer needs. */
    void trimUnreferencedReaders() throws IOException;

    /** Drops operations of terms below {@code belowTerm} with sequence numbers above {@code aboveSeqNo}. */
    void trimOperations(long belowTerm, long aboveSeqNo) throws IOException;

    /** The policy deciding which generations are kept. */
    TranslogDeletionPolicy getDeletionPolicy();

    /** The UUID tying this translog to the index commits that reference it. */
    String getTranslogUUID();

    /** Statistics for the stats APIs. */
    TranslogStats stats();

    /** Whether the translog is open. */
    boolean isOpen();

    /** The failure that closed the translog, if any. */
    Exception getTragicException();

    /**
     * The total space of the storage the translog lives on. The engine caps its flush threshold at a fraction of it, so
     * a translog kept off the local disk reports the space that bounds it.
     */
    ByteSizeValue totalDiskSpace() throws IOException;
}
