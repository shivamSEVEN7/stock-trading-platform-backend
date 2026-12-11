package com.trading.userservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public class AesEncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12; // 96 bits for GCM
    private static final int GCM_TAG_LENGTH = 16; // 128 bits
    private static final int KEY_LENGTH = 256; // bits

    private final SecretKey secretKey;

    public AesEncryptionService(@Value("${aes.secret:}") String secret) {
        if (secret == null || secret.isBlank()) {
            // Generate a random key if not provided (for dev only)
            this.secretKey = generateRandomKey();
        } else {
            // Derive key from secret using SHA-256
            this.secretKey = deriveKey(secret);
        }
    }

    private SecretKey generateRandomKey() {
        SecureRandom random = new SecureRandom();
        byte[] keyBytes = new byte[KEY_LENGTH / 8];
        random.nextBytes(keyBytes);
        return new SecretKeySpec(keyBytes, "AES");
    }

    private SecretKey deriveKey(String secret) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = digest.digest(secret.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (Exception e) {
            throw new RuntimeException("Failed to derive AES key", e);
        }
    }

    /**
     * Encrypts plaintext using AES-256-GCM with session ID as AAD.
     * Returns Base64 URL-safe encoded string: IV (12 bytes) + ciphertext + authTag (16 bytes)
     */
    public String encryptWithSessionAad(String plaintext, String sessionId) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            new SecureRandom().nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, spec);

            // Use session ID as Additional Authenticated Data (AAD)
            if (sessionId != null && !sessionId.isBlank()) {
                cipher.updateAAD(sessionId.getBytes(StandardCharsets.UTF_8));
            }

            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            // Combine IV + ciphertext (includes auth tag at the end)
            ByteBuffer buffer = ByteBuffer.allocate(GCM_IV_LENGTH + ciphertext.length);
            buffer.put(iv);
            buffer.put(ciphertext);

            return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.array());

        } catch (Exception e) {
            throw new RuntimeException("AES encryption failed", e);
        }
    }

    /**
     * Decrypts Base64 URL-safe encoded string (IV + ciphertext + authTag) using AES-256-GCM with session ID as AAD.
     */
    public String decryptWithSessionAad(String encrypted, String sessionId) {
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(encrypted);

            if (decoded.length < GCM_IV_LENGTH + GCM_TAG_LENGTH) {
                throw new IllegalArgumentException("Invalid encrypted data length");
            }

            ByteBuffer buffer = ByteBuffer.wrap(decoded);
            byte[] iv = new byte[GCM_IV_LENGTH];
            buffer.get(iv);

            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec);

            // Use session ID as Additional Authenticated Data (AAD)
            if (sessionId != null && !sessionId.isBlank()) {
                cipher.updateAAD(sessionId.getBytes(StandardCharsets.UTF_8));
            }

            byte[] plaintext = cipher.doFinal(ciphertext);
            return new String(plaintext, StandardCharsets.UTF_8);

        } catch (Exception e) {
            throw new RuntimeException("AES decryption failed", e);
        }
    }
}