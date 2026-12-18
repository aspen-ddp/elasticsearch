/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.snapshots;

import org.elasticsearch.cluster.metadata.IndexMetadata;

/**
 * Checks an index a restore is about to create or replace, so that a plugin can refuse a restore whose result it cannot
 * serve, such as one whose {@code index_settings} or {@code ignore_index_settings} change how the plugin stores the index,
 * before the restore changes anything. Without this, such an index would be created and then fail every shard.
 * <p>
 * {@link RestoreService} calls each validator for every index being restored, with the index's metadata as it was
 * snapshotted and as it will be restored (after the request's {@code index_settings} and {@code ignore_index_settings}
 * are applied and the metadata is verified for this version), while computing the restore's cluster state: a refusal
 * fails the whole restore and leaves the cluster state unchanged. Validators run on the master's cluster state update
 * thread, so they must be quick and must not block.
 */
@FunctionalInterface
public interface RestoredIndexMetadataValidator {

    /**
     * Throws to refuse the restore of this index. The exception's message is the reason the user sees, in a
     * {@link SnapshotRestoreException} naming the index; a {@link SnapshotRestoreException} is passed on as it is.
     *
     * @param snapshot              the snapshot being restored
     * @param snapshotIndexMetadata the index's metadata as it was snapshotted
     * @param restoredIndexMetadata the index's metadata as it will be restored
     */
    void validate(Snapshot snapshot, IndexMetadata snapshotIndexMetadata, IndexMetadata restoredIndexMetadata);
}
