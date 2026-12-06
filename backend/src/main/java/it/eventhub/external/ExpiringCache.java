package it.eventhub.external;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Tiny in-memory cache: each value is kept for "ttl", then loaded again.
 * Errors are not cached: if the loader throws, the next request tries again.
 * Limits: one copy per app instance, lost on restart, old keys are only replaced, never removed
 * (fine here: few venues x 16 days, few currency pairs). Many instances or many keys -> Redis/Caffeine.
 */
public class ExpiringCache<K, V> {

    private record Entry<V>(V value, Instant expiresAt) {
    }

    private final Map<K, Entry<V>> entries = new ConcurrentHashMap<>();
    private final Duration ttl;

    public ExpiringCache(Duration ttl) {
        this.ttl = ttl;
    }

    public V get(K key, Supplier<V> loader) {
        Entry<V> e = entries.get(key);
        if (e != null && Instant.now().isBefore(e.expiresAt())) {
            return e.value();
        }
        V value = loader.get();
        entries.put(key, new Entry<>(value, Instant.now().plus(ttl)));
        return value;
    }

    public void clear() {
        entries.clear();
    }
}
