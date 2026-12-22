package com.famcura.service.medication;

import com.famcura.config.AppProperties;
import com.famcura.entity.PushSubscription;
import com.famcura.repository.PushSubscriptionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

/**
 * Pure Java 21 Web Push delivery service implementing VAPID (RFC 8292) and
 * aes128gcm payload encryption (RFC 8291) using only the standard JDK crypto APIs.
 *
 * Security & honesty guarantees:
 * - Zero external Maven dependencies required.
 * - Reports {@link #isConfigured()} as {@code false} until valid VAPID keys are configured.
 * - Never logs VAPID private keys, subscription secrets, endpoints, or medical text.
 * - Automatically disables subscriptions returning HTTP 404 or 410 from push services.
 */
@Slf4j
@Service
public class WebPushService {

    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_URL_DEC = Base64.getUrlDecoder();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final byte[] INFO_PREFIX = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CEK_INFO = "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NONCE_INFO = "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_FAILURE_COUNT = 5;

    private final AppProperties appProperties;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final RestClient restClient;

    public WebPushService(AppProperties appProperties, PushSubscriptionRepository pushSubscriptionRepository) {
        this.appProperties = appProperties;
        this.pushSubscriptionRepository = pushSubscriptionRepository;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        AppProperties.WebPush wp = appProperties.getWebPush();
        return wp != null
                && StringUtils.hasText(wp.getPublicKey())
                && StringUtils.hasText(wp.getPrivateKey())
                && StringUtils.hasText(wp.getSubject())
                && !wp.getPublicKey().trim().startsWith("YOUR_")
                && !wp.getPrivateKey().trim().startsWith("YOUR_");
    }

    public String getPublicKey() {
        return isConfigured() ? appProperties.getWebPush().getPublicKey().trim() : "";
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public boolean sendNotification(PushSubscription subscription, String jsonPayload) {
        if (!isConfigured() || subscription == null || !subscription.isEnabled()) {
            return false;
        }
        try {
            byte[] encryptedBody = encryptAes128Gcm(
                    jsonPayload.getBytes(StandardCharsets.UTF_8),
                    subscription.getP256dh(),
                    subscription.getAuthKey()
            );
            String vapidAuth = buildVapidAuthorizationHeader(subscription.getEndpoint());

            restClient.post()
                    .uri(URI.create(subscription.getEndpoint()))
                    .contentType(MediaType.parseMediaType("application/octet-stream"))
                    .header("Content-Encoding", "aes128gcm")
                    .header("TTL", "3600")
                    .header("Urgency", "high")
                    .header("Authorization", vapidAuth)
                    .body(encryptedBody)
                    .retrieve()
                    .toBodilessEntity();

            subscription.setLastSuccessAt(Instant.now());
            subscription.setFailureCount(0);
            pushSubscriptionRepository.save(subscription);
            return true;
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == 404 || status.value() == 410) {
                subscription.setEnabled(false);
                log.info("Disabled expired Web Push subscription id={}", subscription.getId());
            } else {
                int fails = subscription.getFailureCount() + 1;
                subscription.setFailureCount(fails);
                if (fails >= MAX_FAILURE_COUNT) {
                    subscription.setEnabled(false);
                }
                log.warn("Web Push delivery failed for subscription id={} status={}", subscription.getId(), status.value());
            }
            pushSubscriptionRepository.save(subscription);
            return false;
        } catch (Exception ex) {
            int fails = subscription.getFailureCount() + 1;
            subscription.setFailureCount(fails);
            if (fails >= MAX_FAILURE_COUNT) {
                subscription.setEnabled(false);
            }
            pushSubscriptionRepository.save(subscription);
            log.warn("Web Push delivery error for subscription id={} type={}", subscription.getId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    private String buildVapidAuthorizationHeader(String endpoint) throws Exception {
        URI uri = URI.create(endpoint);
        String audience = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
        long exp = Instant.now().plusSeconds(12 * 3600L).getEpochSecond();

        String headerJson = "{\"typ\":\"JWT\",\"alg\":\"ES256\"}";
        String payloadJson = "{\"aud\":\"" + escapeJson(audience) + "\",\"exp\":" + exp
                + ",\"sub\":\"" + escapeJson(appProperties.getWebPush().getSubject().trim()) + "\"}";

        String signingInput = B64_URL.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "." + B64_URL.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));

        PrivateKey privateKey = decodeEcPrivateKey(appProperties.getWebPush().getPrivateKey().trim());
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(privateKey);
        sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        byte[] derSignature = sig.sign();
        byte[] rawSignature = derToRawP1363(derSignature, 32);

        String jwt = signingInput + "." + B64_URL.encodeToString(rawSignature);
        return "vapid t=" + jwt + ", k=" + appProperties.getWebPush().getPublicKey().trim();
    }

    private byte[] encryptAes128Gcm(byte[] plaintext, String uaPublicB64, String authSecretB64) throws Exception {
        ECParameterSpec ecSpec = p256Spec();
        byte[] uaPublicBytes = B64_URL_DEC.decode(uaPublicB64);
        byte[] authSecret = B64_URL_DEC.decode(authSecretB64);
        PublicKey uaPublicKey = decodeUncompressedEcPublicKey(uaPublicBytes, ecSpec);

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"), SECURE_RANDOM);
        KeyPair asKeyPair = kpg.generateKeyPair();
        byte[] asPublicBytes = encodeUncompressedEcPublicKey((ECPublicKey) asKeyPair.getPublic());

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(asKeyPair.getPrivate());
        ka.doPhase(uaPublicKey, true);
        byte[] ecdhSecret = ka.generateSecret();

        byte[] salt = new byte[16];
        SECURE_RANDOM.nextBytes(salt);

        // RFC 8291 key derivation
        byte[] keyInfo = concat(INFO_PREFIX, uaPublicBytes, asPublicBytes);
        byte[] prkKey = hkdfExtract(authSecret, ecdhSecret);
        byte[] ikm = hkdfExpand(prkKey, keyInfo, 32);

        byte[] prk = hkdfExtract(salt, ikm);
        byte[] cek = hkdfExpand(prk, CEK_INFO, 16);
        byte[] nonce = hkdfExpand(prk, NONCE_INFO, 12);

        // Record payload with RFC 8291 single-record delimiter byte 0x02
        byte[] paddedPlaintext = new byte[plaintext.length + 1];
        System.arraycopy(plaintext, 0, paddedPlaintext, 0, plaintext.length);
        paddedPlaintext[plaintext.length] = 0x02;

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] ciphertext = cipher.doFinal(paddedPlaintext);

        // aes128gcm content-coding header: salt(16) || rs(4) || idlen(1) || keyid(65) || ciphertext
        ByteBuffer buffer = ByteBuffer.allocate(16 + 4 + 1 + asPublicBytes.length + ciphertext.length);
        buffer.put(salt);
        buffer.putInt(4096);
        buffer.put((byte) asPublicBytes.length);
        buffer.put(asPublicBytes);
        buffer.put(ciphertext);
        return buffer.array();
    }

    private ECParameterSpec p256Spec() throws Exception {
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        return params.getParameterSpec(ECParameterSpec.class);
    }

    private PublicKey decodeUncompressedEcPublicKey(byte[] raw, ECParameterSpec spec) throws Exception {
        if (raw.length != 65 || raw[0] != 0x04) {
            throw new IllegalArgumentException("Expected 65-byte uncompressed EC P-256 public key");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(raw, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(raw, 33, 65));
        ECPoint point = new ECPoint(x, y);
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, spec));
    }

    private PrivateKey decodeEcPrivateKey(String b64) throws Exception {
        byte[] raw = B64_URL_DEC.decode(b64);
        BigInteger s = new BigInteger(1, raw);
        return KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(s, p256Spec()));
    }

    private byte[] encodeUncompressedEcPublicKey(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        byte[] x = toFixedLength(key.getW().getAffineX(), 32);
        byte[] y = toFixedLength(key.getW().getAffineY(), 32);
        System.arraycopy(x, 0, out, 1, 32);
        System.arraycopy(y, 0, out, 33, 32);
        return out;
    }

    private byte[] toFixedLength(BigInteger value, int len) {
        byte[] raw = value.toByteArray();
        if (raw.length == len) return raw;
        byte[] out = new byte[len];
        if (raw.length > len) {
            System.arraycopy(raw, raw.length - len, out, 0, len);
        } else {
            System.arraycopy(raw, 0, out, len - raw.length, raw.length);
        }
        return out;
    }

    private byte[] hkdfExtract(byte[] salt, byte[] ikm) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt, "HmacSHA256"));
        return mac.doFinal(ikm);
    }

    private byte[] hkdfExpand(byte[] prk, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] input = new byte[info.length + 1];
        System.arraycopy(info, 0, input, 0, info.length);
        input[info.length] = 0x01;
        return Arrays.copyOf(mac.doFinal(input), length);
    }

    private byte[] derToRawP1363(byte[] der, int componentLength) {
        int offset = 2;
        if (der[1] < 0) offset = 3;
        if (der[offset] != 0x02) throw new IllegalArgumentException("Invalid DER signature");
        int rLen = der[offset + 1] & 0xFF;
        byte[] r = Arrays.copyOfRange(der, offset + 2, offset + 2 + rLen);
        int sOffset = offset + 2 + rLen;
        if (der[sOffset] != 0x02) throw new IllegalArgumentException("Invalid DER signature");
        int sLen = der[sOffset + 1] & 0xFF;
        byte[] s = Arrays.copyOfRange(der, sOffset + 2, sOffset + 2 + sLen);

        byte[] out = new byte[componentLength * 2];
        copyUnsigned(r, out, 0, componentLength);
        copyUnsigned(s, out, componentLength, componentLength);
        return out;
    }

    private void copyUnsigned(byte[] src, byte[] dst, int dstOffset, int len) {
        int srcPos = 0;
        int srcLen = src.length;
        if (srcLen > len) {
            srcPos = srcLen - len;
            srcLen = len;
        }
        System.arraycopy(src, srcPos, dst, dstOffset + (len - srcLen), srcLen);
    }

    private byte[] concat(byte[] a, byte[] b, byte[] c) {
        byte[] out = new byte[a.length + b.length + c.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        System.arraycopy(c, 0, out, a.length + b.length, c.length);
        return out;
    }

    private String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
