/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.termvectors;

import org.elasticsearch.cluster.routing.ShardRouting;
import org.elasticsearch.cluster.routing.ShardRoutingState;
import org.elasticsearch.cluster.routing.TestShardRouting;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.test.ESTestCase;

public class TransportTermVectorsActionTests extends ESTestCase {

    private static ShardRouting routing(boolean primary, ShardRouting.Role role) {
        return TestShardRouting.newShardRouting(new ShardId("index", "_na_", 0), "node", primary, ShardRoutingState.STARTED, role);
    }

    public void testRealtimeOnUnpromotableShardGoesThroughPrimaryWithoutStateless() {
        assertTrue(TransportTermVectorsAction.mustEnsureDocsSearchable(routing(false, ShardRouting.Role.SEARCH_ONLY), false));
    }

    public void testRealtimeOnPromotableShardStaysLocal() {
        assertFalse(TransportTermVectorsAction.mustEnsureDocsSearchable(routing(true, ShardRouting.Role.DEFAULT), false));
        assertFalse(TransportTermVectorsAction.mustEnsureDocsSearchable(routing(false, ShardRouting.Role.DEFAULT), false));
    }

    public void testStatelessModeIsUnchanged() {
        assertTrue(TransportTermVectorsAction.mustEnsureDocsSearchable(routing(false, ShardRouting.Role.SEARCH_ONLY), true));
        assertTrue(TransportTermVectorsAction.mustEnsureDocsSearchable(routing(true, ShardRouting.Role.DEFAULT), true));
    }
}
