import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts a request body / decrypts a gateway response by hand (for Postman or curl checks).
 * Needs only Java 21, no build:
 *
 *   java EncryptTool.java encrypt ../jmeter/gateway-public-key.txt "{\"email\":\"a@b.com\",\"password\":\"x\"}"
 *   java EncryptTool.java decrypt <aesKey printed by encrypt> "{\"message\":\"...\"}"
 */
public class EncryptTool {

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("encrypt")) {
            String publicKeyBase64 = Files.readString(Path.of(args[1])).replaceAll("\\s", "");
            encrypt(publicKeyBase64, args[2]);
        } else if (args.length == 3 && args[0].equals("decrypt")) {
            System.out.println(decrypt(args[1], extractMessage(args[2])));
        } else {
            System.out.println("Usage:\n  java EncryptTool.java encrypt <public-key-file> '<plain json>'\n"
                    + "  java EncryptTool.java decrypt <aesKey> '<gateway response json or message value>'");
            System.exit(1);
        }
    }

    static void encrypt(String publicKeyBase64, String plainJson) throws Exception {
        PublicKey publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64)));

        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(256);
        SecretKey aesKey = keyGenerator.generateKey();

        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(128, iv));
        byte[] cipherText = aes.doFinal(plainJson.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[iv.length + cipherText.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);

        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, publicKey);

        System.out.println("Request body:");
        System.out.println("{\"message\":\"" + Base64.getEncoder().encodeToString(combined) + "\",\"enc_key\":\""
                + Base64.getEncoder().encodeToString(rsa.doFinal(aesKey.getEncoded())) + "\"}");
        System.out.println();
        System.out.println("aesKey (keep it to decrypt the response):");
        System.out.println(Base64.getEncoder().encodeToString(aesKey.getEncoded()));
    }

    static String decrypt(String aesKeyBase64, String messageBase64) throws Exception {
        byte[] combined = Base64.getDecoder().decode(messageBase64);
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(aesKeyBase64), "AES"),
                new GCMParameterSpec(128, combined, 0, 12));
        return new String(aes.doFinal(combined, 12, combined.length - 12), StandardCharsets.UTF_8);
    }

    static String extractMessage(String input) {
        Matcher m = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]+)\"").matcher(input);
        return m.find() ? m.group(1) : input.trim();
    }
}
