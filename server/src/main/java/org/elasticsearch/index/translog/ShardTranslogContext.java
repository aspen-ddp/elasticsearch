/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */
package org.elasticsearch.index.translog;

import org.elasticsearch.index.IndexSettings;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.index.store.Store;

/**
 * What a {@link TranslogProvider} is given about a shard when there is no engine: before an engine opens (reading the global
 * checkpoint for recovery) and while a shard's store is first created (writing an empty translog). A provider that keeps the
 * translog beside the shard's data finds it through the {@link Store}; one that keeps it in files finds it through the
 * {@link TranslogConfig}.
 */
public record ShardTranslogContext(ShardId shardId, IndexSettings indexSettings, TranslogConfig translogConfig, Store store) {}
