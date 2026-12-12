package com.bakaroo.bingo.backend.feature.playerapp.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerApkReleaseResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.zip.ZipFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class PlayerApkStorageService {
    public static final long MAX_APK_SIZE_BYTES = 100L * 1024 * 1024;
    private static final String APK_FILENAME = "bingo-player-android.apk";
    private static final Set<PosixFilePermission> PUBLIC_READ_FILE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.GROUP_READ,
            PosixFilePermission.OTHERS_READ);

    private final boolean enabled;
    private final Path storageDirectory;
    private final String downloadUrl;

    public PlayerApkStorageService(
            @Value("${app.player-apk.enabled:false}") boolean enabled,
            @Value("${app.player-apk.storage-directory:/tmp/bingo-apk}") String storageDirectory,
            @Value("${app.player-apk.download-url:}") String downloadUrl) {
        this.enabled = enabled;
        this.storageDirectory = Path.of(storageDirectory).toAbsolutePath().normalize();
        this.downloadUrl = downloadUrl;
        if (enabled && (downloadUrl == null || downloadUrl.isBlank())) {
            throw new IllegalStateException("A public download URL is required when APK uploads are enabled");
        }
    }

    public PlayerApkReleaseResponse currentRelease() throws IOException {
        if (!enabled) {
            return new PlayerApkReleaseResponse(false, false, null, 0, null, null);
        }

        Path apk = apkPath();
        if (!Files.exists(apk, LinkOption.NOFOLLOW_LINKS)) {
            return new PlayerApkReleaseResponse(true, false, downloadUrl, 0, null, null);
        }
        if (!Files.isRegularFile(apk, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The configured APK path is not a regular file");
        }

        return releaseMetadata(apk);
    }

    public PlayerApkReleaseResponse upload(MultipartFile file) throws IOException {
        if (!enabled) {
            throw new BadRequestException("APK_UPLOAD_DISABLED", "APK uploads are not enabled in this environment");
        }
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("APK_FILE_REQUIRED", "Choose a non-empty APK file");
        }
        if (file.getSize() > MAX_APK_SIZE_BYTES) {
            throw new BadRequestException("APK_FILE_TOO_LARGE", "APK files must be 100 MB or smaller");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
            throw new BadRequestException("INVALID_APK_FILE", "Choose an Android APK file");
        }

        Files.createDirectories(storageDirectory);
        Path temporaryApk = Files.createTempFile(storageDirectory, ".bingo-player-android-", ".tmp");
        try {
            copyBounded(file, temporaryApk);
            validateApkArchive(temporaryApk);
            Files.setPosixFilePermissions(temporaryApk, PUBLIC_READ_FILE_PERMISSIONS);
            Path target = apkPath();
            try {
                Files.move(temporaryApk, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryApk, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return releaseMetadata(target);
        } finally {
            Files.deleteIfExists(temporaryApk);
        }
    }

    private static void copyBounded(MultipartFile file, Path destination) throws IOException {
        long bytesWritten = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = file.getInputStream();
                OutputStream output = Files.newOutputStream(destination)) {
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                bytesWritten += bytesRead;
                if (bytesWritten > MAX_APK_SIZE_BYTES) {
                    throw new BadRequestException("APK_FILE_TOO_LARGE", "APK files must be 100 MB or smaller");
                }
                output.write(buffer, 0, bytesRead);
            }
        }
        if (bytesWritten == 0) {
            throw new BadRequestException("APK_FILE_REQUIRED", "Choose a non-empty APK file");
        }
    }

    private static void validateApkArchive(Path apk) throws IOException {
        try (ZipFile archive = new ZipFile(apk.toFile())) {
            if (archive.getEntry("AndroidManifest.xml") == null) {
                throw new BadRequestException("INVALID_APK_FILE", "The selected file is not a valid Android APK");
            }
        } catch (java.util.zip.ZipException exception) {
            throw new BadRequestException("INVALID_APK_FILE", "The selected file is not a valid Android APK");
        }
    }

    private PlayerApkReleaseResponse releaseMetadata(Path apk) throws IOException {
        return new PlayerApkReleaseResponse(
                true,
                true,
                downloadUrl,
                Files.size(apk),
                sha256(apk),
                Files.getLastModifiedTime(apk, LinkOption.NOFOLLOW_LINKS).toInstant());
    }

    private Path apkPath() {
        return storageDirectory.resolve(APK_FILENAME);
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int bytesRead;
                while ((bytesRead = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, bytesRead);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
