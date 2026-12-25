package io.github.dornol.webkit.mvc.guard;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Keeps the state of idempotent requests. Applications may provide their own implementation as a bean, for example
 * for a database. Every method has to be atomic across all servers. Entries disappear after their time to live.
 *
 * <p>If a method throws, the request is rejected with 503 instead of being processed without protection.
 */
public interface IdempotencyStore {

    /**
     * Stores the value unless the key has one.
     *
     * @param key the key
     * @param value the value
     * @param ttl how long to keep it
     * @return {@code null} if the value was stored, otherwise the value that is already there
     */
    @Nullable String putIfAbsent(String key, String value, Duration ttl);

    /**
     * Replaces the value if it is still the expected one.
     *
     * @param key the key
     * @param expected the value that has to be there
     * @param value the new value
     * @param ttl how long to keep it, starting now
     * @return whether the value was replaced
     */
    boolean replace(String key, String expected, String value, Duration ttl);

    /**
     * Removes the value if it is still the expected one.
     *
     * @param key the key
     * @param expected the value that has to be there
     */
    void remove(String key, String expected);
}
