package com.fintech.platform.ledger;

import org.junit.jupiter.api.condition.EnabledIf;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Skips integration tests when no Docker daemon is reachable, mirroring what
 * {@code @Testcontainers(disabledWithoutDocker = true)} does for annotation-managed
 * containers — needed because the singleton containers here are started manually.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@EnabledIf("com.fintech.platform.ledger.DockerCondition#dockerAvailable")
@interface EnabledIfDockerAvailable {
}
