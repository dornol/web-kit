package io.github.dornol.webkit.web.internal;

import io.github.dornol.webkit.web.guard.IdempotencyStore;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/** Decides with the store whether a request is processed, answered from the store or rejected. */
public final class IdempotencyGuard {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotency-Replayed";
    public static final String STORE_PROPERTY = "web-kit.guard.idempotency.store";

    private static final int MAX_KEY_LENGTH = 255;

    /** Belong to the connection or to one client, or are written again for every response. */
    private static final Set<String> NOT_STORED = Set.of(
            "set-cookie", "content-type", "content-length", "transfer-encoding", "connection", "date");

    private static final Logger log = LoggerFactory.getLogger(IdempotencyGuard.class);

    private final ObjectProvider<IdempotencyStore> store;
    private final Duration ttl;
    private final Duration inProgressTtl;
    private final String keyPrefix;

    /** Services that share a store are told apart by their name. */
    public IdempotencyGuard(ObjectProvider<IdempotencyStore> store, IdempotencyProperties properties,
            String applicationName) {
        this.store = store;
        this.ttl = properties.ttl();
        this.inProgressTtl = properties.inProgressTtl();
        this.keyPrefix = "web-kit:idempotency:" + applicationName + ":";
    }

    public boolean hasStore() {
        return store.getIfAvailable() != null;
    }

    /** For applications that need a store but have none. */
    public static IllegalStateException missingStore(Object method) {
        return new IllegalStateException("@Idempotent on " + method + " needs a store. Add "
                + "spring-boot-starter-data-redis, set " + STORE_PROPERTY + "=jdbc to use the "
                + "database, provide an IdempotencyStore bean, or set " + STORE_PROPERTY
                + "=memory for development with a single server");
    }

    public static String checkKey(@Nullable String clientKey) {
        if (clientKey == null || clientKey.isBlank() || clientKey.length() > MAX_KEY_LENGTH) {
            throw IdempotencyException.keyRequired();
        }
        return clientKey;
    }

    /** Whether filters may keep a header for repeated responses. */
    public static boolean isStoredHeader(String name) {
        return !NOT_STORED.contains(name.toLowerCase(Locale.ROOT));
    }

    /** Whether the client may try again with the same key. */
    public static boolean isTemporary(int status) {
        return status >= 500 || status == 408 || status == 425 || status == 429;
    }

    /** Asks the store. The result has either the right to process the request or an earlier response. */
    public Decision decide(@Nullable String user, String method, String path, String clientKey, String fingerprint) {
        String key = keyPrefix + new RequestHash().add(user).add(method).add(path).add(clientKey).toHex();
        String mark = StoredResponse.inProgress(fingerprint);
        String existing;
        try {
            existing = store.getObject().putIfAbsent(key, mark, inProgressTtl);
            if (existing == null) {
                return new Decision(new Claim(key, fingerprint, mark), null);
            }
            if (StoredResponse.fingerprint(existing).equals(fingerprint) && !StoredResponse.isInProgress(existing)) {
                return new Decision(null, StoredResponse.decode(existing));
            }
        }
        catch (RuntimeException ex) {
            throw IdempotencyException.storeFailed(ex);
        }
        throw StoredResponse.fingerprint(existing).equals(fingerprint)
                ? IdempotencyException.inProgress() : IdempotencyException.keyReused();
    }

    /** The work is done, so the client gets the response even if it cannot be stored. */
    public void save(Claim claim, StoredResponse response) {
        try {
            if (!store.getObject().replace(claim.key(), claim.mark(), response.encode(), ttl)) {
                log.warn("A request took longer than web-kit.guard.idempotency.in-progress-ttl, "
                        + "so a repeated one may have been processed again");
            }
        }
        catch (RuntimeException ex) {
            log.error("Could not store the response of an idempotent request. A repeated request is rejected until "
                    + "web-kit.guard.idempotency.in-progress-ttl is over, and processed again after that", ex);
        }
    }

    public void release(Claim claim) {
        try {
            store.getObject().remove(claim.key(), claim.mark());
        }
        catch (RuntimeException ex) {
            log.warn("Could not release an idempotency key. Repeated requests are rejected until "
                    + "web-kit.guard.idempotency.in-progress-ttl is over", ex);
        }
    }

    /** The right to process a request. {@code mark} is the value in the store. */
    public record Claim(String key, String fingerprint, String mark) {
    }

    /** Exactly one of the values is there. */
    public record Decision(@Nullable Claim claim, @Nullable StoredResponse stored) {
    }
}
