package com.chat.demo.security.config;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import io.github.bucket4j.Bucket;

/**
 * Buckets de rate limit por clave (IP, id de usuario) que se descartan tras un tiempo
 * sin uso, para que el mapa no crezca indefinidamente.
 *
 * El tiempo de inactividad debe ser mayor que la ventana de recarga del bucket: así,
 * cuando una entrada se descarta, su bucket ya estaba lleno y no se "regala" capacidad.
 */
final class ExpiringBucketStore {

    private static final long CLEANUP_INTERVAL_NANOS = Duration.ofMinutes(1).toNanos();

    private record Entry(Bucket bucket, AtomicLong lastAccess) {}

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Supplier<Bucket> bucketFactory;
    private final long idleNanos;
    private final AtomicLong lastCleanup = new AtomicLong(System.nanoTime());

    ExpiringBucketStore(Supplier<Bucket> bucketFactory, Duration idleTimeout) {
        this.bucketFactory = bucketFactory;
        this.idleNanos = idleTimeout.toNanos();
    }

    Bucket get(String key) {
        long now = System.nanoTime();
        Entry entry = entries.computeIfAbsent(key, k -> new Entry(bucketFactory.get(), new AtomicLong(now)));
        entry.lastAccess().set(now);
        maybeCleanup(now);
        return entry.bucket();
    }

    int size() {
        return entries.size();
    }

    private void maybeCleanup(long now) {
        long last = lastCleanup.get();
        if (now - last < CLEANUP_INTERVAL_NANOS || !lastCleanup.compareAndSet(last, now)) {
            return;
        }
        entries.values().removeIf(e -> now - e.lastAccess().get() > idleNanos);
    }
}
