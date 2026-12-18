/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.snapshots;

import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.common.util.CollectionUtils;
import org.elasticsearch.plugins.ClusterPlugin;
import org.elasticsearch.plugins.Plugin;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * A plugin's {@link RestoredIndexMetadataValidator} refuses a restore before it changes the cluster state: here, one that changes a
 * test setting the plugin locks.
 */
public class RestoredIndexMetadataValidatorIT extends AbstractSnapshotIntegTestCase {

    public static final Setting<String> LOCKED_SETTING = Setting.simpleString("index.test.locked", Setting.Property.IndexScope);

    /** Refuses a restore that changes {@code index.test.locked} from its snapshot's value */
    public static class LockingPlugin extends Plugin implements ClusterPlugin {
        @Override
        public List<Setting<?>> getSettings() {
            return List.of(LOCKED_SETTING);
        }

        @Override
        public Collection<RestoredIndexMetadataValidator> getRestoredIndexMetadataValidators() {
            return List.of((snapshot, snapshotIndexMetadata, restoredIndexMetadata) -> {
                final String before = LOCKED_SETTING.get(snapshotIndexMetadata.getSettings());
                final String after = LOCKED_SETTING.get(restoredIndexMetadata.getSettings());
                if (Objects.equals(before, after) == false) {
                    throw new IllegalArgumentException("[index.test.locked] cannot change from [" + before + "] to [" + after + "]");
                }
            });
        }
    }

    @Override
    protected Collection<Class<? extends Plugin>> nodePlugins() {
        return CollectionUtils.appendToCopy(super.nodePlugins(), LockingPlugin.class);
    }

    public void testRestoreChangingALockedSettingIsRefusedAndCreatesNothing() {
        internalCluster().startMasterOnlyNode();
        internalCluster().startDataOnlyNode();
        createRepository("repo", "fs");
        createIndex("locked", indexSettings(1, 0).put(LOCKED_SETTING.getKey(), "a").build());
        createIndex("open", indexSettings(1, 0).put(LOCKED_SETTING.getKey(), "b").build());
        ensureGreen("locked", "open");
        createFullSnapshot("repo", "snap");

        final SnapshotRestoreException e = expectThrows(
            SnapshotRestoreException.class,
            clusterAdmin().prepareRestoreSnapshot(TEST_REQUEST_TIMEOUT, "repo", "snap")
                .setIndices("locked")
                .setRenamePattern("(.+)")
                .setRenameReplacement("restored-$1")
                .setIndexSettings(Settings.builder().put(LOCKED_SETTING.getKey(), "b"))
                .setWaitForCompletion(true)
        );
        assertThat(e.getMessage(), containsString("cannot restore index [locked]: [index.test.locked] cannot change from [a] to [b]"));
        assertFalse(indexExists("restored-locked"));

        // One index refused, the other accepted (its locked setting is already "b"): neither is restored
        expectThrows(
            SnapshotRestoreException.class,
            clusterAdmin().prepareRestoreSnapshot(TEST_REQUEST_TIMEOUT, "repo", "snap")
                .setIndices("locked", "open")
                .setRenamePattern("(.+)")
                .setRenameReplacement("restored-$1")
                .setIndexSettings(Settings.builder().put(LOCKED_SETTING.getKey(), "b"))
                .setWaitForCompletion(true)
        );
        assertFalse(indexExists("restored-locked"));
        assertFalse(indexExists("restored-open"));

        // The same request for the accepted index alone succeeds
        final var openResponse = clusterAdmin().prepareRestoreSnapshot(TEST_REQUEST_TIMEOUT, "repo", "snap")
            .setIndices("open")
            .setRenamePattern("(.+)")
            .setRenameReplacement("restored-$1")
            .setIndexSettings(Settings.builder().put(LOCKED_SETTING.getKey(), "b"))
            .setWaitForCompletion(true)
            .get();
        assertThat(openResponse.getRestoreInfo().failedShards(), equalTo(0));
        ensureGreen("restored-open");

        // A restore keeping the setting succeeds
        final var response = clusterAdmin().prepareRestoreSnapshot(TEST_REQUEST_TIMEOUT, "repo", "snap")
            .setIndices("locked")
            .setRenamePattern("(.+)")
            .setRenameReplacement("restored-$1")
            .setWaitForCompletion(true)
            .get();
        assertThat(response.getRestoreInfo().failedShards(), equalTo(0));
        ensureGreen("restored-locked");
        assertThat(
            LOCKED_SETTING.get(
                indicesAdmin().prepareGetSettings(TEST_REQUEST_TIMEOUT, "restored-locked").get().getIndexToSettings().get("restored-locked")
            ),
            equalTo("a")
        );
    }
}
