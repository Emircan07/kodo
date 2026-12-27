package com.tradeBot.trader.security;

import com.tradeBot.trader.config.AesEncryptionConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class AesEncryptionConverterTest {

    private static final String KEY = Base64.getEncoder()
            .encodeToString(new byte[32]);

    private AesEncryptionConverter converter;

    @BeforeEach
    void setUp() {
        converter = new AesEncryptionConverter(KEY);
    }

    @Test
    @DisplayName("API credentials are encrypted and can be decrypted")
    void encryptsAndDecryptsCredentials() {
        String plain = "test-api-secret-value";
        String encrypted = converter.convertToDatabaseColumn(plain);

        assertNotEquals(plain, encrypted);
        assertTrue(encrypted.startsWith("ENC:v1:"));
        assertEquals(plain, converter.convertToEntityAttribute(encrypted));
    }

    @Test
    @DisplayName("Encryption uses a fresh nonce for every encryption")
    void usesRandomNonce() {
        String first = converter.convertToDatabaseColumn("same-secret");
        String second = converter.convertToDatabaseColumn("same-secret");

        assertNotEquals(first, second);
        assertEquals("same-secret", converter.convertToEntityAttribute(first));
        assertEquals("same-secret", converter.convertToEntityAttribute(second));
    }

    @Test
    @DisplayName("Tampered ciphertext must fail authentication")
    void rejectsTamperedCiphertext() {
        String encrypted = converter.convertToDatabaseColumn("secret");
        char last = encrypted.charAt(encrypted.length() - 1);
        String tampered = encrypted.substring(0, encrypted.length() - 1)
                + (last == 'A' ? 'B' : 'A');

        assertThrows(IllegalStateException.class,
                () -> converter.convertToEntityAttribute(tampered));
    }

    @Test
    @DisplayName("Wrong encryption key must not decrypt ciphertext")
    void rejectsWrongKey() {
        String encrypted = converter.convertToDatabaseColumn("secret");
        String otherKey = Base64.getEncoder().encodeToString(new byte[32].clone());
        byte[] different = new byte[32];
        different[0] = 1;
        otherKey = Base64.getEncoder().encodeToString(different);

        AesEncryptionConverter otherConverter = new AesEncryptionConverter(otherKey);
        assertThrows(IllegalStateException.class,
                () -> otherConverter.convertToEntityAttribute(encrypted));
    }

    @Test
    @DisplayName("Null, blank and legacy plaintext values remain backward compatible")
    void handlesNullBlankAndLegacyValues() {
        assertNull(converter.convertToDatabaseColumn(null));
        assertEquals("", converter.convertToDatabaseColumn(""));
        assertEquals("   ", converter.convertToDatabaseColumn("   "));
        assertNull(converter.convertToEntityAttribute(null));
        assertEquals("legacy-value", converter.convertToEntityAttribute("legacy-value"));
    }

    @Test
    @DisplayName("Invalid AES key lengths are rejected")
    void rejectsInvalidKeyLength() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThrows(IllegalStateException.class,
                () -> new AesEncryptionConverter(shortKey));
    }
}
