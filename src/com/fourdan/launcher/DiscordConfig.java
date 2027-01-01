package com.fourdan.launcher;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

final class DiscordConfig {
    private DiscordConfig() {}

    static String applicationId() {
        try (InputStream in = DiscordConfig.class.getResourceAsStream("/discord.json")) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            byte[] data = Base64.getDecoder().decode(Json.string(Json.object(Json.parse(json)).get("applicationId"), ""));
            byte[] key = Arrays.copyOf(MessageDigest.getInstance("SHA-256")
                    .digest("4Dan/discord/v1".getBytes(StandardCharsets.UTF_8)), 16);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, data, 0, 12));
            return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return "";
        }
    }
}
