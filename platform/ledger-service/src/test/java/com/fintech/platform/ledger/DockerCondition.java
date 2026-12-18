package com.fintech.platform.ledger;

import org.testcontainers.DockerClientFactory;

/** Docker availability probe used by {@link EnabledIfDockerAvailable}. */
final class DockerCondition {

    private DockerCondition() {
    }

    static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
