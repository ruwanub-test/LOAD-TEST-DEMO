package com.todo.gateway.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.function.Supplier;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * The same scheme as banking-api-gateway's CryptographyHelper:
 * <ul>
 * <li>{@code enc_key}: a random AES key, encrypted with the gateway's RSA public key (RSA/ECB/PKCS1Padding), base64.</li>
 * <li>{@code message}: base64 of IV (12 bytes) + AES/GCM/NoPadding ciphertext with a 128-bit tag.</li>
 * </ul>
 * Each operation is timed as the {@code gateway.crypto} metric (tag {@code op}), so a load test can see how much of the
 * gateway's time goes to cryptography.
 */
@Component
public class CryptographyHelper {

    public static final String AES_ALGORITHM = "AES";
    public static final String AES_ALGORITHM_GCM = "AES/GCM/NoPadding";
    public static final String RSA_KEY_ALGORITHM = "RSA";
    public static final String RSA_ALGORITHM = "RSA/ECB/PKCS1Padding";

    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String privateKeyBase64;
    private final boolean reloadPrivateKeyPerRequest;
    private final PrivateKey cachedPrivateKey;
    private final MeterRegistry meterRegistry;

    public CryptographyHelper(@Value("${crypto.rsa.private-key}") String privateKeyBase64,
            @Value("${crypto.rsa.reload-private-key-per-request:true}") boolean reloadPrivateKeyPerRequest,
            MeterRegistry meterRegistry) throws GeneralSecurityException {
        this.privateKeyBase64 = privateKeyBase64.replaceAll("\\s", "");
        this.reloadPrivateKeyPerRequest = reloadPrivateKeyPerRequest;
        this.cachedPrivateKey = parsePrivateKey(this.privateKeyBase64); // also fails fast on a bad key at startup
        this.meterRegistry = meterRegistry;
    }

    /** Reads the AES key a client sent as {@code enc_key}. */
    public SecretKey decodeSecretKey(String encKeyBase64) {
        return timed("rsa-decrypt-key", () -> {
            try {
                // The banking gateway parses its private key again for every request; by default this does the same,
                // so the load test measures the same work. Set crypto.rsa.reload-private-key-per-request=false to
                // measure the gain from parsing it once.
                PrivateKey privateKey = reloadPrivateKeyPerRequest ? parsePrivateKey(privateKeyBase64) : cachedPrivateKey;
                Cipher cipher = Cipher.getInstance(RSA_ALGORITHM);
                cipher.init(Cipher.DECRYPT_MODE, privateKey);
                byte[] key = cipher.doFinal(Base64.getDecoder().decode(encKeyBase64));
                return new SecretKeySpec(key, AES_ALGORITHM);
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                throw new CryptoException(HttpStatus.BAD_REQUEST, "enc_key could not be decrypted", e);
            }
        });
    }

    public String decryptAesGcm(String base64EncryptedText, SecretKey secretKey) {
        return timed("aes-decrypt", () -> {
            try {
                byte[] combined = Base64.getDecoder().decode(base64EncryptedText);
                if (combined.length <= GCM_IV_LENGTH) {
                    throw new CryptoException(HttpStatus.BAD_REQUEST, "message is too short");
                }
                Cipher cipher = Cipher.getInstance(AES_ALGORITHM_GCM);
                cipher.init(Cipher.DECRYPT_MODE, secretKey,
                        new GCMParameterSpec(GCM_TAG_LENGTH, combined, 0, GCM_IV_LENGTH));
                byte[] plain = cipher.doFinal(combined, GCM_IV_LENGTH, combined.length - GCM_IV_LENGTH);
                return new String(plain, StandardCharsets.UTF_8);
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                throw new CryptoException(HttpStatus.BAD_REQUEST, "message could not be decrypted", e);
            }
        });
    }

    public String encryptAesGcm(String plainText, SecretKey secretKey) {
        return timed("aes-encrypt", () -> {
            try {
                byte[] iv = new byte[GCM_IV_LENGTH];
                RANDOM.nextBytes(iv);
                Cipher cipher = Cipher.getInstance(AES_ALGORITHM_GCM);
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
                byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

                byte[] combined = new byte[iv.length + encrypted.length];
                System.arraycopy(iv, 0, combined, 0, iv.length);
                System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
                return Base64.getEncoder().encodeToString(combined);
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Response could not be encrypted", e);
            }
        });
    }

    public SecretKey secretKeyFromBase64(String keyBase64) {
        byte[] key = Base64.getDecoder().decode(keyBase64);
        return new SecretKeySpec(key, AES_ALGORITHM);
    }

    private static PrivateKey parsePrivateKey(String base64) throws GeneralSecurityException {
        byte[] keyBytes = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance(RSA_KEY_ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
    }

    private <T> T timed(String op, Supplier<T> work) {
        return Timer.builder("gateway.crypto").tag("op", op).register(meterRegistry).record(work);
    }
}
