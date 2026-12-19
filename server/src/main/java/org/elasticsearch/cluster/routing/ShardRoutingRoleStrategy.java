/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.routing;

import org.elasticsearch.cluster.metadata.IndexMetadata;

public interface ShardRoutingRoleStrategy {

    /**
     * @return the role for a copy of a new empty shard, where {@code copyIndex} is the index of the copy ({@code 0} for the primary and
     * {@code 1..N} for replicas).
     */
    ShardRouting.Role newEmptyRole(int copyIndex);

    /**
     * @return the role for a new replica copy of an existing shard.
     */
    ShardRouting.Role newReplicaRole();

    /**
     * @return the role for a copy of a new shard being restored from snapshot, where {@code copyIndex} is the index of the copy ({@code 0}
     * for the primary and {@code 1..N} for replicas).
     */
    default ShardRouting.Role newRestoredRole(int copyIndex) {
        return newEmptyRole(copyIndex);
    }

    /**
     * As {@link #newEmptyRole(int)}, but for a copy of a shard of the given index. This exists so that a strategy can give one index's
     * copies different roles from another's, as a plugin that stores some indices' data only once must (their replicas search the shared
     * data instead of holding a copy). Shard creation that knows the index calls this form; a strategy that overrides it must still
     * answer {@link #newEmptyRole(int)} the same way for every index it does not single out, since callers without the index use that.
     * The default delegates to {@link #newEmptyRole(int)}. This method is not a stable API and may change.
     *
     * @param copyIndex     the index of the copy, as for {@link #newEmptyRole(int)}
     * @param indexMetadata the metadata of the index the shard belongs to
     * @return the role of the copy
     */
    default ShardRouting.Role newEmptyRole(int copyIndex, IndexMetadata indexMetadata) {
        return newEmptyRole(copyIndex);
    }

    /**
     * As {@link #newReplicaRole()}, but for a new replica of a shard of the given index. This exists so that a strategy can give one
     * index's copies different roles from another's, as a plugin that stores some indices' data only once must. Shard creation that
     * knows the index calls this form; a strategy that overrides it must still answer {@link #newReplicaRole()} the same way for every
     * index it does not single out, since callers without the index use that. The default delegates to {@link #newReplicaRole()}. This
     * method is not a stable API and may change.
     *
     * @param indexMetadata the metadata of the index the replica is added to, as it was before the change that adds the replica: on a
     *                      replica count increase its {@link IndexMetadata#getNumberOfReplicas()} is still the old count
     * @return the role of the new replica
     */
    default ShardRouting.Role newReplicaRole(IndexMetadata indexMetadata) {
        return newReplicaRole();
    }

    /**
     * As {@link #newRestoredRole(int)}, but for a copy of a shard of the given index being restored from snapshot. This exists so that a
     * strategy can give one index's copies different roles from another's, as a plugin that stores some indices' data only once must.
     * Shard creation that knows the index calls this form; a strategy that overrides it must still answer {@link #newRestoredRole(int)}
     * the same way for every index it does not single out, since callers without the index use that. The default delegates to
     * {@link #newRestoredRole(int)}. This method is not a stable API and may change.
     *
     * @param copyIndex     the index of the copy, as for {@link #newRestoredRole(int)}
     * @param indexMetadata the metadata of the index being restored
     * @return the role of the copy
     */
    default ShardRouting.Role newRestoredRole(int copyIndex, IndexMetadata indexMetadata) {
        return newRestoredRole(copyIndex);
    }

    /**
     * A strategy that refuses to create any new shard copies, which is used (for instance) when reading shard copies from a remote node.
     */
    ShardRoutingRoleStrategy NO_SHARD_CREATION = new ShardRoutingRoleStrategy() {
        @Override
        public ShardRouting.Role newEmptyRole(int copyIndex) {
            return newReplicaRole();
        }

        @Override
        public ShardRouting.Role newReplicaRole() {
            assert false : "no shard creation permitted";
            throw new IllegalStateException("no shard creation permitted");
        }
    };
}
