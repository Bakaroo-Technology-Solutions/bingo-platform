package com.bakaroo.bingo.backend.feature.playerapp.service;

import com.android.apksig.ApkVerifier;
import com.android.apksig.apk.ApkFormatException;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import net.dongliu.apk.parser.ApkFile;
import net.dongliu.apk.parser.bean.ApkMeta;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class AndroidPlayerApkValidator implements PlayerApkValidator {
    private static final String EXPECTED_PACKAGE = "com.bakaroo.bingo_app";
    private static final int MINIMUM_ANDROID_SDK = 24;
    private final String expectedSignerSha256;

    public AndroidPlayerApkValidator(ObjectMapper objectMapper) throws IOException {
        try (InputStream input = new ClassPathResource("android-signing-certificates.json").getInputStream()) {
            Map<String, String> certificates = objectMapper.readValue(input, new TypeReference<>() {});
            expectedSignerSha256 = certificates.get("bingo-player");
        }
        if (expectedSignerSha256 == null || !expectedSignerSha256.matches("[a-f0-9]{64}")) {
            throw new IllegalStateException("The Player APK signing certificate fingerprint is not configured");
        }
    }

    @Override
    public PlayerApkReleaseIdentity validate(Path apk) throws IOException {
        ApkMeta metadata;
        try (ApkFile apkFile = new ApkFile(apk.toFile())) {
            metadata = apkFile.getApkMeta();
            Long versionCode = metadata.getVersionCode();
            if (!EXPECTED_PACKAGE.equals(metadata.getPackageName())
                    || Integer.parseInt(metadata.getMinSdkVersion()) != MINIMUM_ANDROID_SDK
                    || metadata.getVersionName() == null
                    || !metadata.getVersionName().matches("[0-9]+(?:\\.[0-9]+){1,2}")
                    || versionCode == null
                    || versionCode < 1) {
                throw invalidApk();
            }
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof BadRequestException badRequestException) {
                throw badRequestException;
            }
            throw invalidApk();
        }

        ApkVerifier.Result result;
        try {
            result = new ApkVerifier.Builder(apk.toFile()).build().verify();
        } catch (IOException | ApkFormatException | NoSuchAlgorithmException exception) {
            throw invalidApk();
        }
        if (!result.isVerified() || !result.isVerifiedUsingV2Scheme()) {
            throw invalidApk();
        }

        List<X509Certificate> signers = result.getSignerCertificates();
        if (signers.size() != 1 || !expectedSignerSha256.equals(sha256(signers.getFirst()))) {
            throw invalidApk();
        }
        return new PlayerApkReleaseIdentity(metadata.getVersionName(), metadata.getVersionCode());
    }

    private static String sha256(X509Certificate certificate) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        } catch (NoSuchAlgorithmException | CertificateEncodingException exception) {
            throw new IOException("Unable to verify APK signing certificate", exception);
        }
    }

    private static BadRequestException invalidApk() {
        return new BadRequestException("INVALID_APK_FILE",
                "The APK must be a valid signed Player release for the supported package and Android version");
    }
}
