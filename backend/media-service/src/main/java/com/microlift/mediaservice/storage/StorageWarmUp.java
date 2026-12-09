package com.microlift.mediaservice.storage;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Signs two throwaway links while the service starts, before it reports ready.
 *
 * <p>The storage library loads its signer and its address rules the first time it signs a
 * link, which took 2 to 3 seconds of the first upload after every start. Signing is done
 * here, on this machine, without calling the store, so it works even if the store is not
 * reachable yet; the links are never handed out.
 */
@Component
public class StorageWarmUp implements ApplicationRunner {

    static final String KEY = "warm-up/never-stored";

    private static final Logger log = LoggerFactory.getLogger(StorageWarmUp.class);

    private final ObjectStore store;

    public StorageWarmUp(ObjectStore store) {
        this.store = store;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            store.linkToUpload(true, KEY, "application/octet-stream", 1, Duration.ofMinutes(1));
            store.linkToRead(false, KEY, "application/octet-stream", Duration.ofMinutes(1));
        } catch (RuntimeException e) {
            log.warn("Could not sign links at start; the first upload will be slower: {}", e.getMessage());
        }
    }
}
