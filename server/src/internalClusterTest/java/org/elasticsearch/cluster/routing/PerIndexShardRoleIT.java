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
import org.elasticsearch.cluster.routing.allocation.decider.EnableAllocationDecider;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.plugins.ClusterPlugin;
import org.elasticsearch.plugins.Plugin;
import org.elasticsearch.test.ESIntegTestCase;

import java.util.Collection;
import java.util.List;

import static org.hamcrest.Matchers.equalTo;

/**
 * Checks that a {@link ShardRoutingRoleStrategy} installed by a plugin sees the index metadata, so it can give one index's copies
 * different roles from another's: the index named {@code "special"} gets {@link ShardRouting.Role#SEARCH_ONLY} replicas, every other
 * index keeps {@link ShardRouting.Role#DEFAULT} copies. Replicas are kept unassigned (allocation of primaries only): the test is about
 * the roles the master writes into the routing table, not about recovering a search-only copy.
 */
@ESIntegTestCase.ClusterScope(scope = ESIntegTestCase.Scope.TEST, numDataNodes = 0)
public class PerIndexShardRoleIT extends ESIntegTestCase {

    public static class TestPlugin extends Plugin implements ClusterPlugin {
        @Override
        public ShardRoutingRoleStrategy getShardRoutingRoleStrategy() {
            return new ShardRoutingRoleStrategy() {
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
        }
    }

    @Override
    protected Collection<Class<? extends Plugin>> nodePlugins() {
        return List.of(TestPlugin.class);
    }

    public void testRolesFollowIndexMetadata() {
        internalCluster().startNodes(2);
        final Settings indexSettings = indexSettings(1, 1).put(
            EnableAllocationDecider.INDEX_ROUTING_ALLOCATION_ENABLE_SETTING.getKey(),
            EnableAllocationDecider.Allocation.PRIMARIES
        ).build();
        createIndex("special", indexSettings);
        createIndex("plain", indexSettings);
        ensureYellow("special", "plain");

        final RoutingTable routingTable = clusterAdmin().prepareState(TEST_REQUEST_TIMEOUT).get().getState().routingTable();
        assertRoles(routingTable.index("special"), ShardRouting.Role.SEARCH_ONLY);
        assertRoles(routingTable.index("plain"), ShardRouting.Role.DEFAULT);

        // raising the replica count of an existing index asks the strategy with the index metadata too
        updateIndexSettings(Settings.builder().put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 2), "special", "plain");
        final RoutingTable raised = clusterAdmin().prepareState(TEST_REQUEST_TIMEOUT).get().getState().routingTable();
        assertRoles(raised.index("special"), ShardRouting.Role.SEARCH_ONLY);
        assertRoles(raised.index("plain"), ShardRouting.Role.DEFAULT);
        assertThat(raised.index("special").shard(0).size(), equalTo(3));
    }

    private static void assertRoles(IndexRoutingTable table, ShardRouting.Role replicaRole) {
        for (int shard = 0; shard < table.size(); shard++) {
            final IndexShardRoutingTable shardTable = table.shard(shard);
            assertThat(shardTable.primaryShard().role(), equalTo(ShardRouting.Role.DEFAULT));
            assertThat(shardTable.replicaShards().isEmpty(), equalTo(false));
            for (ShardRouting replica : shardTable.replicaShards()) {
                assertThat(replica.toString(), replica.role(), equalTo(replicaRole));
            }
        }
    }
}
