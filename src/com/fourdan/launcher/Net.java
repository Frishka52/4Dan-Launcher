package com.fourdan.launcher;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

final class Net {
    private static final int ATTEMPTS = 5;

    private Net() {}

    static <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        return send(client, request, handler, ATTEMPTS, 1500L);
    }

    /** Short retry policy for optional metadata checks; do not make a UI list wait through long retries. */
    static <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler,
                                   int maxAttempts, long retryBaseMillis)
            throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                return client.send(request, handler);
            } catch (IOException ex) {
                if (attempt >= Math.max(1, maxAttempts)) throw ex;
                Thread.sleep(Math.max(0, retryBaseMillis) * attempt);
            }
        }
    }
}
