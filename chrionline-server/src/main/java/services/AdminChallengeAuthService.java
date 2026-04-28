package services;

import chrionline.BaseDonnees;
import chrionline.User;
import chrionline.UserDAO;
import common.JsonUtil;
import common.Message;
import server.SessionRegistry;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.sql.Connection;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Authentification admin par challenge-response RSA (sans mot de passe). */
public final class AdminChallengeAuthService {
    private AdminChallengeAuthService() {}

    private static final long CHALLENGE_TTL_SECONDS = 30;
    private static final ConcurrentHashMap<String, PendingChallenge> PENDING = new ConcurrentHashMap<>();

    public static Message issueChallenge(Message request) {
        try {
            Map<String, String> data = JsonUtil.toMap(request.getPayload());
            String email = data.get("email");
            if (email == null || email.isBlank()) return err(request, "MISSING_EMAIL");

            try (Connection c = BaseDonnees.getConnection()) {
                UserDAO dao = new UserDAO(c);
                User user = dao.findByEmail(email.trim());
                if (user == null) return err(request, "BAD_CREDENTIALS");
                if (!"ADMIN".equalsIgnoreCase(user.get_role())) return err(request, "NOT_ADMIN");
                String publicKeyPem = dao.findAdminPublicKeyPem(user.get_id_user());
                if (publicKeyPem == null || publicKeyPem.isBlank()) return err(request, "MISSING_ADMIN_PUBLIC_KEY");

                String challengeId = UUID.randomUUID().toString();
                String challenge = generateChallenge();
                long expiresAt = Instant.now().plusSeconds(CHALLENGE_TTL_SECONDS).toEpochMilli();
                PENDING.put(challengeId, new PendingChallenge(user.get_id_user(), challenge, publicKeyPem, expiresAt));

                String payload = "{\"challengeId\":\"" + esc(challengeId) + "\","
                        + "\"challenge\":\"" + esc(challenge) + "\","
                        + "\"expiresInSeconds\":" + CHALLENGE_TTL_SECONDS + "}";
                return new Message(request.getType(), request.getRequestId(), "SUCCESS", payload, "");
            }
        } catch (Exception e) {
            return err(request, "DB_ERROR");
        }
    }

    public static Message verifySignature(Message request) {
        try {
            Map<String, String> data = JsonUtil.toMap(request.getPayload());
            String challengeId = data.get("challengeId");
            String signatureB64 = data.get("signature");
            if (challengeId == null || signatureB64 == null) return err(request, "MISSING_FIELDS");

            PendingChallenge pending = PENDING.remove(challengeId.trim());
            if (pending == null) return err(request, "CHALLENGE_NOT_FOUND");
            if (Instant.now().toEpochMilli() > pending.expiresAtMs) return err(request, "CHALLENGE_EXPIRED");

            boolean ok = verify(pending.challenge, signatureB64.trim(), pending.publicKeyPem);
            if (!ok) return err(request, "BAD_SIGNATURE");

            String sessionToken = SessionRegistry.issueToken(pending.userId);
            String payload = "{\"userId\":" + pending.userId + ",\"role\":\"ADMIN\",\"sessionToken\":\"" + esc(sessionToken) + "\"}";
            return new Message(request.getType(), request.getRequestId(), "SUCCESS", payload, "");
        } catch (Exception e) {
            return err(request, "INVALID_SIGNATURE_PAYLOAD");
        }
    }

    private static String generateChallenge() {
        byte[] random = new byte[32];
        new java.security.SecureRandom().nextBytes(random);
        return Base64.getEncoder().encodeToString(random);
    }

    private static boolean verify(String challenge, String signatureB64, String publicKeyPem) throws Exception {
        PublicKey publicKey = parsePublicKey(publicKeyPem);
        byte[] signature = Base64.getDecoder().decode(signatureB64);
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(publicKey);
        verifier.update(challenge.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(signature);
    }

    private static PublicKey parsePublicKey(String pem) throws Exception {
        String cleaned = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] encoded = Base64.getDecoder().decode(cleaned);
        X509EncodedKeySpec spec = new X509EncodedKeySpec(encoded);
        return KeyFactory.getInstance("RSA").generatePublic(spec);
    }

    private static Message err(Message request, String code) {
        return new Message(request.getType(), request.getRequestId(), "ERROR", "", code);
    }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private static final class PendingChallenge {
        final int userId; final String challenge; final String publicKeyPem; final long expiresAtMs;
        PendingChallenge(int userId, String challenge, String publicKeyPem, long expiresAtMs) {
            this.userId = userId; this.challenge = challenge; this.publicKeyPem = publicKeyPem; this.expiresAtMs = expiresAtMs;
        }
    }
}
