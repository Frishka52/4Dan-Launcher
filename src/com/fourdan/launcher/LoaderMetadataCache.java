package com.fourdan.launcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

final class LoaderMetadataCache {
    private static final long FRESH_MILLIS = Duration.ofHours(6).toMillis();
    private static final ExecutorService IO = Executors.newFixedThreadPool(3, task -> {
        Thread thread = new Thread(task, "4dan-loader-metadata");
        thread.setDaemon(true);
        return thread;
    });
    private static final ConcurrentHashMap<Path, CompletableFuture<?>> IN_FLIGHT = new ConcurrentHashMap<>();

    private LoaderMetadataCache() {}

    static CompletableFuture<Set<String>> fabric(LauncherData data,
            java.util.concurrent.Callable<Set<String>> fetch, Consumer<String> log) {
        return load(data, "fabric-game-versions", fetch,
                raw -> {
                    Set<String> result = new LinkedHashSet<>();
                    for (Object value : Json.array(raw)) {
                        String version = Json.string(value, "");
                        if (!version.isBlank()) result.add(version);
                    }
                    return result;
                }, value -> new ArrayList<>(value), log);
    }

    static CompletableFuture<Map<String, String>> forge(LauncherData data,
            java.util.concurrent.Callable<Map<String, String>> fetch, Consumer<String> log) {
        return load(data, "forge-game-versions", fetch, LoaderMetadataCache::decodeMap,
                LoaderMetadataCache::encodeMap, log);
    }

    static CompletableFuture<Map<String, String>> optifine(LauncherData data,
            java.util.concurrent.Callable<Map<String, String>> fetch, Consumer<String> log) {
        return load(data, "optifine-game-versions", fetch, LoaderMetadataCache::decodeMap,
                LoaderMetadataCache::encodeMap, log);
    }

    private static <T> CompletableFuture<T> load(LauncherData data, String key,
            java.util.concurrent.Callable<T> fetch, Function<Object, T> decode,
            Function<T, Object> encode, Consumer<String> log) {
        Path file = data.cacheDir.resolve("metadata").resolve(key + ".json");
        Cached<T> cached = read(file, decode);
        if (cached != null) {
            if (System.currentTimeMillis() - cached.fetchedAt() > FRESH_MILLIS)
                refresh(file, fetch, encode, key, log);
            return CompletableFuture.completedFuture(cached.value());
        }
        return fetchOnce(file, () -> fetchAndCache(file, fetch, encode, key, log), key, log);
    }

    private static <T> T fetchAndCache(Path file, java.util.concurrent.Callable<T> fetch,
                                       Function<T, Object> encode, String key, Consumer<String> log) throws Exception {
        T value = fetch.call();
        try {
            write(file, value, encode);
        } catch (RuntimeException cacheError) {
            if (log != null) log.accept("Could not save " + key + " cache: " + cacheError.getMessage());
        }
        return value;
    }

    private static <T> void refresh(Path file, java.util.concurrent.Callable<T> fetch,
                                    Function<T, Object> encode, String key, Consumer<String> log) {
        fetchOnce(file, () -> fetchAndCache(file, fetch, encode, key, log), key, log);
    }

    @SuppressWarnings("unchecked")
    private static <T> CompletableFuture<T> fetchOnce(Path file, java.util.concurrent.Callable<T> operation,
                                                       String label, Consumer<String> log) {
        Path key = file.toAbsolutePath().normalize();
        CompletableFuture<T> created = new CompletableFuture<>();
        CompletableFuture<?> existing = IN_FLIGHT.putIfAbsent(key, created);
        if (existing != null) return (CompletableFuture<T>) existing;
        created.whenComplete((value, error) -> {
            if (error != null && log != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null
                        ? error.getCause() : error;
                log.accept("Could not load " + label + ": " + cause.getMessage());
            }
        });
        try {
            IO.execute(() -> {
                try {
                    created.complete(operation.call());
                } catch (Throwable ex) {
                    created.completeExceptionally(ex);
                } finally {
                    IN_FLIGHT.remove(key, created);
                }
            });
        } catch (RuntimeException rejected) {
            IN_FLIGHT.remove(key, created);
            created.completeExceptionally(rejected);
        }
        return created;
    }

    private static <T> Cached<T> read(Path file, Function<Object, T> decode) {
        if (!Files.isRegularFile(file)) return null;
        try {
            Map<String, Object> saved = Json.object(Json.read(file, Json.map()));
            long fetchedAt = Json.longValue(saved.get("fetchedAt"), 0);
            Object raw = saved.get("data");
            if (fetchedAt <= 0 || raw == null) return null;
            T value = decode.apply(raw);
            return value == null ? null : new Cached<>(fetchedAt, value);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static <T> void write(Path file, T value, Function<T, Object> encode) {
        Json.write(file, Json.map("fetchedAt", System.currentTimeMillis(), "data", encode.apply(value)));
    }

    private static Map<String, String> decodeMap(Object raw) {
        Map<String, String> result = new LinkedHashMap<>();
        Json.object(raw).forEach((key, value) -> {
            String text = Json.string(value, "");
            if (!key.isBlank() && !text.isBlank()) result.put(key, text);
        });
        return result;
    }

    private static Object encodeMap(Map<String, String> value) {
        return new LinkedHashMap<>(value);
    }

    private record Cached<T>(long fetchedAt, T value) {}
}
