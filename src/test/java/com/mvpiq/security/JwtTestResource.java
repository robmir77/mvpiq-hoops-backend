package com.mvpiq.security;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;

/**
 * Creates an ephemeral RSA keypair for real JWT signature tests.
 * No signing key is stored in the repository or reused outside the test JVM.
 */
public class JwtTestResource implements QuarkusTestResourceLifecycleManager {

    private Path privateKeyPath;
    private Path publicKeyPath;

    @Override
    public Map<String, String> start() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();

            privateKeyPath = Files.createTempFile("mvpiq-jwt-test-private-", ".pem");
            publicKeyPath = Files.createTempFile("mvpiq-jwt-test-public-", ".pem");
            Files.writeString(privateKeyPath, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
            Files.writeString(publicKeyPath, pem("PUBLIC KEY", pair.getPublic().getEncoded()));

            return Map.of(
                    "smallrye.jwt.sign.key.location", privateKeyPath.toAbsolutePath().toString(),
                    "mp.jwt.verify.publickey.location", publicKeyPath.toAbsolutePath().toString(),
                    "mp.jwt.verify.issuer", "mvpiq-hoops"
            );
        } catch (Exception e) {
            throw new IllegalStateException("Unable to create ephemeral JWT test keys", e);
        }
    }

    @Override
    public void stop() {
        try {
            if (privateKeyPath != null) Files.deleteIfExists(privateKeyPath);
            if (publicKeyPath != null) Files.deleteIfExists(publicKeyPath);
        } catch (Exception ignored) {
            // Temporary test files are best-effort cleanup only.
        }
    }

    private static String pem(String type, byte[] encoded) {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}
