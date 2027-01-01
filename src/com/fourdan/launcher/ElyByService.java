package com.fourdan.launcher;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

final class ElyByService {
    private static final String AUTH = "https://authserver.ely.by";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    MinecraftService.ElySession authenticate(String username, char[] password, String totp) throws IOException, InterruptedException, AuthException {
        if (username == null || username.isBlank()) throw new AuthException("Enter your Ely.by username or email.");
        if (password == null || password.length == 0) throw new AuthException("Enter your Ely.by password.");
        String secret = new String(password) + (totp == null || totp.isBlank() ? "" : ":" + totp.trim());
        String clientToken = UUID.randomUUID().toString();
        Map<String, Object> payload = Json.map("username", username.trim(), "password", secret,
                "clientToken", clientToken, "requestUser", true);
        HttpRequest request = HttpRequest.newBuilder(URI.create(AUTH + "/auth/authenticate"))
                .timeout(Duration.ofSeconds(45)).header("Content-Type", "application/json")
                .header("Accept", "application/json").header("User-Agent", "4Dan-Launcher/2.1")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(payload), StandardCharsets.UTF_8)).build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        Map<String, Object> body;
        try { body = Json.object(Json.parse(response.body())); }
        catch (RuntimeException ex) { throw new AuthException("Ely.by returned an unreadable response (HTTP " + response.statusCode() + ")."); }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String details = Json.string(body.get("errorMessage"), Json.string(body.get("error"), "Authentication failed."));
            if (details.toLowerCase().contains("two factor") || details.toLowerCase().contains("2fa")) {
                throw new TwoFactorRequired("This Ely.by account has two-factor authentication enabled. Enter the current 6-digit code and try again.");
            }
            throw new AuthException(details);
        }
        String token = Json.string(body.get("accessToken"), "");
        Map<String, Object> profile = Json.object(body.get("selectedProfile"));
        String name = Json.string(profile.get("name"), "");
        String uuid = Json.string(profile.get("id"), "");
        if (token.isBlank() || name.isBlank() || uuid.isBlank()) throw new AuthException("Ely.by did not return a usable Minecraft profile.");
        return new MinecraftService.ElySession(name, uuid, token, clientToken);
    }

    MinecraftService.ElySession refresh(MinecraftService.ElySession current) throws IOException, InterruptedException, AuthException {
        Map<String, Object> payload = Json.map(
                "accessToken", current.accessToken(),
                "clientToken", current.clientToken(),
                "requestUser", true);
        HttpRequest request = HttpRequest.newBuilder(URI.create(AUTH + "/auth/refresh"))
                .timeout(Duration.ofSeconds(45)).header("Content-Type", "application/json")
                .header("Accept", "application/json").header("User-Agent", "4Dan-Launcher/2.1")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(payload), StandardCharsets.UTF_8)).build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 500) {
            throw new IOException("Ely.by session refresh temporarily failed (HTTP " + response.statusCode() + ").");
        }
        Map<String, Object> body;
        try { body = response.body().isBlank() ? Json.map() : Json.object(Json.parse(response.body())); }
        catch (RuntimeException ex) { throw new AuthException("Ely.by returned an unreadable refresh response (HTTP " + response.statusCode() + ")."); }
        if (response.statusCode() == 400 || response.statusCode() == 401 || response.statusCode() == 403) {
            String details = Json.string(body.get("errorMessage"), Json.string(body.get("error"), "Ely.by session expired. Please reconnect."));
            throw new AuthException(details);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Ely.by session refresh temporarily failed (HTTP " + response.statusCode() + ").");
        }
        String token = Json.string(body.get("accessToken"), "");
        Map<String, Object> profile = Json.object(body.get("selectedProfile"));
        String name = Json.string(profile.get("name"), current.username());
        String uuid = Json.string(profile.get("id"), current.uuid());
        if (token.isBlank()) throw new AuthException("Ely.by did not return a refreshed access token.");
        return new MinecraftService.ElySession(name, uuid, token, current.clientToken());
    }

    static class AuthException extends Exception { AuthException(String message) { super(message); } }
    static final class TwoFactorRequired extends AuthException { TwoFactorRequired(String message) { super(message); } }
}
