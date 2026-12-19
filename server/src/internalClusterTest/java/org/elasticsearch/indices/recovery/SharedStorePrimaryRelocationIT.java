/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.recovery;

import org.apache.lucene.store.NIOFSDirectory;
import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.ActionResponse;
import org.elasticsearch.action.admin.cluster.reroute.ClusterRerouteUtils;
import org.elasticsearch.action.admin.indices.recovery.RecoveryResponse;
import org.elasticsearch.action.admin.indices.recovery.ShardRecoveryInfo;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.TransportAction;
import org.elasticsearch.cluster.routing.RecoverySource;
import org.elasticsearch.cluster.routing.allocation.command.MoveAllocationCommand;
import org.elasticsearch.common.util.CollectionUtils;
import org.elasticsearch.common.util.concurrent.EsExecutors;
import org.elasticsearch.index.IndexModule;
import org.elasticsearch.index.IndexSettings;
import org.elasticsearch.index.shard.ShardPath;
import org.elasticsearch.injection.guice.Inject;
import org.elasticsearch.plugins.ActionPlugin;
import org.elasticsearch.plugins.IndexStorePlugin;
import org.elasticsearch.plugins.Plugin;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.test.ESIntegTestCase;
import org.elasticsearch.transport.TransportService;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.not;

/**
 * A primary on a store that every copy of its shard shares relocates through {@link StatelessPrimaryRelocationAction} instead of a peer
 * recovery that copies files.
 */
@ESIntegTestCase.ClusterScope(scope = ESIntegTestCase.Scope.TEST, numDataNodes = 0)
public class SharedStorePrimaryRelocationIT extends ESIntegTestCase {

    private static final String SHARED_STORE_TYPE = "shared_test";

    public static class TestPlugin extends Plugin implements IndexStorePlugin, ActionPlugin {

        static final AtomicInteger RELOCATION_ACTION_CALLS = new AtomicInteger();
        static final List<RecoveryState> RELOCATION_RECOVERY_STATES = new CopyOnWriteArrayList<>();

        @Override
        public Map<String, DirectoryFactory> getDirectoryFactories() {
            return Map.of(SHARED_STORE_TYPE, new SharedFsDirectoryFactory());
        }

        @Override
        public Collection<ActionHandler> getActions() {
            return List.of(new ActionHandler(StatelessPrimaryRelocationAction.TYPE, TransportTestPrimaryRelocationAction.class));
        }

        static class SharedFsDirectoryFactory implements DirectoryFactory {
            @Override
            public org.apache.lucene.store.Directory newDirectory(IndexSettings indexSettings, ShardPath shardPath) throws IOException {
                return new NIOFSDirectory(shardPath.resolveIndex());
            }

            @Override
            public boolean sharesStoreAcrossCopies() {
                return true;
            }
        }

        public static class TransportTestPrimaryRelocationAction extends TransportAction<
            StatelessPrimaryRelocationAction.Request,
            ActionResponse.Empty> {

            private final PeerRecoveryTargetService peerRecoveryTargetService;

            @Inject
            public TransportTestPrimaryRelocationAction(
                ActionFilters actionFilters,
                TransportService transportService,
                PeerRecoveryTargetService peerRecoveryTargetService
            ) {
                super(
                    StatelessPrimaryRelocationAction.TYPE.name(),
                    actionFilters,
                    transportService.getTaskManager(),
                    EsExecutors.DIRECT_EXECUTOR_SERVICE
                );
                this.peerRecoveryTargetService = peerRecoveryTargetService;
            }

            @Override
            protected void doExecute(
                Task task,
                StatelessPrimaryRelocationAction.Request request,
                ActionListener<ActionResponse.Empty> listener
            ) {
                RELOCATION_ACTION_CALLS.incrementAndGet();
                try (var recoveryRef = peerRecoveryTargetService.getRecoveryRef(request.recoveryId(), request.shardId())) {
                    RELOCATION_RECOVERY_STATES.add(recoveryRef.target().state());
                }
                listener.onFailure(new IllegalStateException("test handler does not relocate"));
            }
        }
    }

    @Override
    protected Collection<Class<? extends Plugin>> nodePlugins() {
        return CollectionUtils.appendToCopy(super.nodePlugins(), TestPlugin.class);
    }

    public void testSharedStorePrimaryRelocationReachesAction() throws Exception {
        TestPlugin.RELOCATION_ACTION_CALLS.set(0);
        TestPlugin.RELOCATION_RECOVERY_STATES.clear();
        final String source = internalCluster().startNode();
        createIndex("test", indexSettings(1, 0).put(IndexModule.INDEX_STORE_TYPE_SETTING.getKey(), SHARED_STORE_TYPE).build());
        ensureGreen("test");
        indexRandom(true, prepareIndex("test").setSource("f", "v"));
        final String target = internalCluster().startNode();

        ClusterRerouteUtils.reroute(client(), new MoveAllocationCommand("test", 0, source, target));

        assertBusy(() -> assertThat(TestPlugin.RELOCATION_ACTION_CALLS.get(), greaterThanOrEqualTo(1)));
        // the handler fails the recovery, so the primary stays where it was and the target copied nothing
        ensureGreen("test");
        final String primaryNodeId = clusterService().state().routingTable().index("test").shard(0).primaryShard().currentNodeId();
        assertThat(clusterService().state().nodes().get(primaryNodeId).getName(), equalTo(source));
        // the relocation reached the action as a peer recovery that had copied nothing
        assertThat(TestPlugin.RELOCATION_RECOVERY_STATES, not(empty()));
        for (RecoveryState state : TestPlugin.RELOCATION_RECOVERY_STATES) {
            assertThat(state.getRecoverySource().getType(), equalTo(RecoverySource.Type.PEER));
            assertThat(state.getIndex().recoveredFileCount(), equalTo(0));
        }
        // and no peer recovery of the index reported since copied a file
        for (ShardRecoveryInfo info : indicesAdmin().prepareRecoveries("test").get().shardRecoveryInfos().get("test")) {
            if (info.recoveryState().getRecoverySource().getType() == RecoverySource.Type.PEER) {
                assertThat(info.recoveryState().getIndex().recoveredFileCount(), equalTo(0));
            }
        }
    }

    public void testDefaultStoreRelocatesByPeerRecovery() throws Exception {
        TestPlugin.RELOCATION_ACTION_CALLS.set(0);
        final String source = internalCluster().startNode();
        createIndex("test", indexSettings(1, 0).put(IndexModule.INDEX_STORE_TYPE_SETTING.getKey(), "fs").build());
        ensureGreen("test");
        indexRandom(true, prepareIndex("test").setSource("f", "v"));
        final String target = internalCluster().startNode();

        ClusterRerouteUtils.reroute(client(), new MoveAllocationCommand("test", 0, source, target));
        ensureGreen("test");

        assertThat(TestPlugin.RELOCATION_ACTION_CALLS.get(), equalTo(0));
        final RecoveryResponse response = indicesAdmin().prepareRecoveries("test").get();
        final List<ShardRecoveryInfo> infos = response.shardRecoveryInfos().get("test");
        assertTrue(
            "peer recovery copied files",
            infos.stream()
                .anyMatch(
                    i -> i.recoveryState().getTargetNode().getName().equals(target) && i.recoveryState().getIndex().recoveredFileCount() > 0
                )
        );
        assertThat(infos.size(), greaterThan(0));
    }
}
