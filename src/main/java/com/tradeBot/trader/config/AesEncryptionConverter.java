
package com.tradeBot.trader.config;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

@Component
@Converter
public class AesEncryptionConverter
        implements AttributeConverter<String, String> {

    private static final String PREFIX = "ENC:v1:";
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH = 128;

    private final byte[] encryptionKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesEncryptionConverter(
            @Value("${app.encryption.key}") String base64Key
    ) {
        try {
            this.encryptionKey = Base64.getDecoder().decode(base64Key);

            if (this.encryptionKey.length != 32) {
                throw new IllegalArgumentException(
                        "Encryption key must contain exactly 32 bytes."
                );
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "Invalid application encryption key. "
                            + "Provide a valid Base64-encoded 32-byte key.",
                    e
            );
        }
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {

        if (attribute == null || attribute.isBlank()) {
            return attribute;
        }

        try {
            byte[] nonce = new byte[NONCE_LENGTH];
            secureRandom.nextBytes(nonce);

            Cipher cipher = Cipher.getInstance(ALGORITHM);

            SecretKeySpec keySpec =
                    new SecretKeySpec(encryptionKey, "AES");

            GCMParameterSpec parameterSpec =
                    new GCMParameterSpec(TAG_LENGTH, nonce);

            cipher.init(Cipher.ENCRYPT_MODE, keySpec, parameterSpec);

            byte[] encrypted = cipher.doFinal(
                    attribute.getBytes(StandardCharsets.UTF_8)
            );

            byte[] combined = new byte[nonce.length + encrypted.length];

            System.arraycopy(
                    nonce, 0,
                    combined, 0,
                    nonce.length
            );

            System.arraycopy(
                    encrypted, 0,
                    combined, nonce.length,
                    encrypted.length
            );

            return PREFIX + Base64.getEncoder().encodeToString(combined);

        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not encrypt sensitive user data.",
                    e
            );
        }
    }

    @Override
    public String convertToEntityAttribute(String databaseValue) {

        if (databaseValue == null || databaseValue.isBlank()) {
            return databaseValue;
        }

        // Backward compatibility with existing plaintext records.
        if (!databaseValue.startsWith(PREFIX)) {
            return databaseValue;
        }

        try {
            String encoded = databaseValue.substring(PREFIX.length());

            byte[] combined = Base64.getDecoder().decode(encoded);

            if (combined.length <= NONCE_LENGTH) {
                throw new IllegalArgumentException(
                        "Invalid encrypted value."
                );
            }

            byte[] nonce = new byte[NONCE_LENGTH];
            byte[] encrypted = new byte[combined.length - NONCE_LENGTH];

            System.arraycopy(
                    combined, 0,
                    nonce, 0,
                    NONCE_LENGTH
            );

            System.arraycopy(
                    combined, NONCE_LENGTH,
                    encrypted, 0,
                    encrypted.length
            );

            Cipher cipher = Cipher.getInstance(ALGORITHM);

            SecretKeySpec keySpec =
                    new SecretKeySpec(encryptionKey, "AES");

            GCMParameterSpec parameterSpec =
                    new GCMParameterSpec(TAG_LENGTH, nonce);

            cipher.init(Cipher.DECRYPT_MODE, keySpec, parameterSpec);

            byte[] decrypted = cipher.doFinal(encrypted);

            return new String(
                    decrypted,
                    StandardCharsets.UTF_8
            );

        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not decrypt sensitive user data. "
                            + "Check the configured encryption key.",
                    e
            );
        }
    }
}
