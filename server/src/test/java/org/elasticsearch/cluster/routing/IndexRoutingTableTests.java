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
import org.elasticsearch.cluster.routing.RecoverySource.SnapshotRecoverySource;
import org.elasticsearch.common.UUIDs;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.IndexVersion;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.repositories.IndexId;
import org.elasticsearch.snapshots.Snapshot;
import org.elasticsearch.snapshots.SnapshotId;
import org.elasticsearch.test.ESTestCase;

import java.util.List;
import java.util.Set;

public class IndexRoutingTableTests extends ESTestCase {

    /**
     * A strategy that singles out the index named {@code "special"}: its replicas are {@link ShardRouting.Role#SEARCH_ONLY}. Every
     * other index gets {@link ShardRouting.Role#DEFAULT} copies, through the plain methods, as a strategy must for indices it does not
     * single out.
     */
    static final ShardRoutingRoleStrategy SPECIAL_INDEX_SEARCH_ONLY_REPLICAS = new ShardRoutingRoleStrategy() {
        @Override
        public ShardRouting.Role newEmptyRole(int copyIndex) {
            return ShardRouting.Role.DEFAULT;
        }

        @Override
        public ShardRouting.Role newReplicaRole() {
            return ShardRouting.Role.DEFAULT;
        }

        @Override
        public ShardRouting.Role newEmptyRole(int copyIndex, IndexMetadata indexMetadata) {
            return isSpecial(indexMetadata) && copyIndex > 0 ? ShardRouting.Role.SEARCH_ONLY : newEmptyRole(copyIndex);
        }

        @Override
        public ShardRouting.Role newReplicaRole(IndexMetadata indexMetadata) {
            return isSpecial(indexMetadata) ? ShardRouting.Role.SEARCH_ONLY : newReplicaRole();
        }

        @Override
        public ShardRouting.Role newRestoredRole(int copyIndex, IndexMetadata indexMetadata) {
            return isSpecial(indexMetadata) && copyIndex > 0 ? ShardRouting.Role.SEARCH_ONLY : newRestoredRole(copyIndex);
        }

        private static boolean isSpecial(IndexMetadata indexMetadata) {
            return "special".equals(indexMetadata.getIndex().getName());
        }
    };

    static IndexMetadata indexMetadata(String name, int shards, int replicas) {
        return IndexMetadata.builder(name)
            .settings(
                indexSettings(IndexVersion.current(), shards, replicas).put(IndexMetadata.SETTING_INDEX_UUID, UUIDs.randomBase64UUID())
            )
            .build();
    }

    public void testRolesComeFromIndexMetadataForNewIndex() {
        final IndexMetadata special = indexMetadata("special", between(1, 3), 2);
        assertRoles(
            new IndexRoutingTable.Builder(SPECIAL_INDEX_SEARCH_ONLY_REPLICAS, special.getIndex()).initializeAsNew(special).build(),
            ShardRouting.Role.SEARCH_ONLY
        );
        final IndexMetadata plain = indexMetadata("plain", between(1, 3), 2);
        assertRoles(
            new IndexRoutingTable.Builder(SPECIAL_INDEX_SEARCH_ONLY_REPLICAS, plain.getIndex()).initializeAsNew(plain).build(),
            ShardRouting.Role.DEFAULT
        );
    }

    public void testRolesComeFromIndexMetadataForRestore() {
        for (String name : List.of("special", "plain")) {
            final IndexMetadata indexMetadata = indexMetadata(name, 2, 2);
            final SnapshotRecoverySource recoverySource = new SnapshotRecoverySource(
                UUIDs.randomBase64UUID(),
                new Snapshot("repo", new SnapshotId("snap", UUIDs.randomBase64UUID())),
                IndexVersion.current(),
                new IndexId(name, UUIDs.randomBase64UUID())
            );
            // shard 0 was not completely snapshotted, so it is restored as a new empty shard; shard 1 is restored from the snapshot
            final IndexRoutingTable table = new IndexRoutingTable.Builder(SPECIAL_INDEX_SEARCH_ONLY_REPLICAS, indexMetadata.getIndex())
                .initializeAsNewRestore(indexMetadata, recoverySource, Set.of(0))
                .build();
            assertRoles(table, name.equals("special") ? ShardRouting.Role.SEARCH_ONLY : ShardRouting.Role.DEFAULT);
        }
    }

    private static void assertRoles(IndexRoutingTable table, ShardRouting.Role replicaRole) {
        for (int shard = 0; shard < table.size(); shard++) {
            final IndexShardRoutingTable shardTable = table.shard(shard);
            assertEquals(3, shardTable.size());
            for (int copy = 0; copy < shardTable.size(); copy++) {
                final ShardRouting routing = shardTable.shard(copy);
                assertEquals(routing.toString(), routing.primary() ? ShardRouting.Role.DEFAULT : replicaRole, routing.role());
            }
        }
    }

    public void testReadyForSearch() {
        Index index = new Index(randomIdentifier(), UUIDs.randomBase64UUID());

        // 2 primaries that are search and index
        ShardId p1 = new ShardId(index, 0);
        IndexShardRoutingTable shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(getShard(p1, true, ShardRoutingState.STARTED, ShardRouting.Role.DEFAULT))
        );
        ShardId p2 = new ShardId(index, 1);
        IndexShardRoutingTable shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(getShard(p2, true, ShardRoutingState.STARTED, ShardRouting.Role.DEFAULT))
        );
        IndexRoutingTable indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertTrue(indexRoutingTable.readyForSearch());

        // 2 primaries that are index only
        shardTable1 = new IndexShardRoutingTable(p1, List.of(getShard(p1, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY)));
        shardTable2 = new IndexShardRoutingTable(p2, List.of(getShard(p2, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY)));
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertFalse(indexRoutingTable.readyForSearch());

        // 2 unassigned primaries that are index only
        shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(getShard(p1, true, ShardRoutingState.UNASSIGNED, ShardRouting.Role.INDEX_ONLY))
        );
        shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(getShard(p2, true, ShardRoutingState.UNASSIGNED, ShardRouting.Role.INDEX_ONLY))
        );
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertFalse(indexRoutingTable.readyForSearch());

        // 2 primaries that are index only with replicas that are not all available
        shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(
                getShard(p1, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(
                getShard(p2, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p2, false, ShardRoutingState.UNASSIGNED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p2, false, ShardRoutingState.UNASSIGNED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertFalse(indexRoutingTable.readyForSearch());

        // 2 primaries that are index only with some replicas that are all available
        shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(
                getShard(p1, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(
                getShard(p2, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p2, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p2, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertTrue(indexRoutingTable.readyForSearch());

        // 2 unassigned primaries that are index only with some replicas that are all available
        shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(
                getShard(p1, true, ShardRoutingState.UNASSIGNED, ShardRouting.Role.INDEX_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(
                getShard(p2, true, ShardRoutingState.UNASSIGNED, ShardRouting.Role.INDEX_ONLY),
                getShard(p2, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p2, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertTrue(indexRoutingTable.readyForSearch());

        // 2 primaries that are index only with at least 1 replica per primary that is available
        shardTable1 = new IndexShardRoutingTable(
            p1,
            List.of(
                getShard(p1, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p1, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p1, false, ShardRoutingState.UNASSIGNED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        shardTable2 = new IndexShardRoutingTable(
            p2,
            List.of(
                getShard(p2, true, ShardRoutingState.STARTED, ShardRouting.Role.INDEX_ONLY),
                getShard(p2, false, ShardRoutingState.UNASSIGNED, ShardRouting.Role.SEARCH_ONLY),
                getShard(p2, false, ShardRoutingState.STARTED, ShardRouting.Role.SEARCH_ONLY)
            )
        );
        indexRoutingTable = new IndexRoutingTable(index, new IndexShardRoutingTable[] { shardTable1, shardTable2 });
        assertTrue(indexRoutingTable.readyForSearch());
    }

    private record RandomIndexRoutingTable(IndexRoutingTable irt, RoutingTableGenerator.ShardCounter counter) {
        static RandomIndexRoutingTable generate(String indexName, int priLow, int priHigh, int repLow, int repHigh) {
            assert indexName != null;
            assert priLow <= priHigh && repLow <= repHigh;
            final var rtGen = new RoutingTableGenerator();
            final var counter = new RoutingTableGenerator.ShardCounter();
            final var indexMeta = IndexMetadata.builder(randomIndexName())
                .settings(settings(IndexVersion.current()))
                .numberOfShards(between(1, 10))
                .numberOfReplicas(between(0, 9))
                .build();
            final var irt = rtGen.genIndexRoutingTable(indexMeta, counter);
            return new RandomIndexRoutingTable(irt, counter);
        }
    }

    public void testAllActivePrimaries() {
        final var randomIRT = RandomIndexRoutingTable.generate(randomIndexName(), 1, 10, 0, 9);
        assertEquals(randomIRT.counter.primaryActive, randomIRT.irt.allActivePrimaries().count());
    }

    public void testAllActiveReplicas() {
        final var randomIRT = RandomIndexRoutingTable.generate(randomIndexName(), 1, 10, 0, 9);
        final var activeReplicas = randomIRT.counter.active - randomIRT.counter.primaryActive;
        assertEquals(activeReplicas, randomIRT.irt.allActiveReplicas().count());
    }

    private ShardRouting getShard(ShardId shardId, boolean isPrimary, ShardRoutingState state, ShardRouting.Role role) {
        final boolean hasRelocatingNodeId = TestShardRouting.randomHasRelocatingNodeId(state);
        return new ShardRouting(
            shardId,
            state == ShardRoutingState.UNASSIGNED ? null : randomIdentifier(),
            hasRelocatingNodeId ? randomIdentifier() : null,
            isPrimary,
            state,
            TestShardRouting.buildRecoverySource(isPrimary, state),
            TestShardRouting.buildRecoveryPriority(state, hasRelocatingNodeId),
            TestShardRouting.buildUnassignedInfo(state, hasRelocatingNodeId),
            TestShardRouting.buildRelocationFailureInfo(state),
            TestShardRouting.buildAllocationId(state),
            randomLongBetween(-1, 1024),
            role
        );
    }

}
