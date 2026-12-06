package com.microlift.mediaservice.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Real MySQL 8.4 and a real S3-compatible object store (RustFS) for integration tests.
 * The store checks signatures and expiry itself, so "this link no longer works" is proven
 * against the same protocol Amazon S3 speaks.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ContainersConfig {

    public static final String ACCESS_KEY = "integration-test-key";
    public static final String SECRET_KEY = "integration-test-secret-0123456789";
    private static final int S3_PORT = 9000;

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:8.4");
    }

    @Bean
    GenericContainer<?> objectStorage() {
        return new GenericContainer<>("rustfs/rustfs:1.0.7")
                .withEnv("RUSTFS_ACCESS_KEY", ACCESS_KEY)
                .withEnv("RUSTFS_SECRET_KEY", SECRET_KEY)
                // The same region the service signs for (its default, Mumbai).
                .withEnv("RUSTFS_REGION", "ap-south-1")
                .withExposedPorts(S3_PORT)
                // An unsigned request is refused once the store is ready; before that it answers 503.
                .waitingFor(Wait.forHttp("/").forPort(S3_PORT).forStatusCode(403));
    }

    @Bean
    DynamicPropertyRegistrar storageProperties(GenericContainer<?> objectStorage) {
        return registry -> {
            registry.add("microlift.media.storage.endpoint",
                    () -> "http://" + objectStorage.getHost() + ":" + objectStorage.getMappedPort(S3_PORT));
            registry.add("microlift.media.storage.access-key", () -> ACCESS_KEY);
            registry.add("microlift.media.storage.secret-key", () -> SECRET_KEY);
            registry.add("microlift.media.storage.path-style", () -> "true");
            registry.add("microlift.media.storage.create-buckets", () -> "true");
        };
    }
}
