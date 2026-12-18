package com.bakaroo.bingo.backend.feature.playerapp.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerApkReleaseResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class PlayerApkStorageService {
    public static final long MAX_APK_SIZE_BYTES = 100L * 1024 * 1024;
    private static final String APK_FILENAME = "bingo-player-android.apk";
    private static final String CURRENT_APK_TARGET_FILENAME = ".bingo-player-android-current";
    private static final Pattern VERSIONED_APK_FILENAME =
            Pattern.compile("bingo-player-android-v[0-9]+(?:\\.[0-9]+){1,2}\\+[0-9]+\\.apk");
    private static final DateTimeFormatter BACKUP_TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC);
    private static final Set<PosixFilePermission> PUBLIC_READ_FILE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.GROUP_READ,
            PosixFilePermission.OTHERS_READ);
    private static final Set<PosixFilePermission> PRIVATE_BACKUP_FILE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE);

    private final boolean enabled;
    private final Path storageDirectory;
    private final String downloadUrl;
    private final PlayerApkValidator apkValidator;

    public PlayerApkStorageService(
            @Value("${app.player-apk.enabled:false}") boolean enabled,
            @Value("${app.player-apk.storage-directory:/tmp/bingo-apk}") String storageDirectory,
            @Value("${app.player-apk.download-url:}") String downloadUrl,
            PlayerApkValidator apkValidator) {
        this.enabled = enabled;
        this.storageDirectory = Path.of(storageDirectory).toAbsolutePath().normalize();
        this.downloadUrl = downloadUrl;
        this.apkValidator = apkValidator;
        if (enabled && (downloadUrl == null || downloadUrl.isBlank())) {
            throw new IllegalStateException("A public download URL is required when APK uploads are enabled");
        }
    }

    public synchronized PlayerApkReleaseResponse currentRelease() throws IOException {
        if (!enabled) {
            return new PlayerApkReleaseResponse(false, false, null, null, 0, null, null);
        }

        Path apk = currentApkTarget();
        if (apk == null) {
            return new PlayerApkReleaseResponse(true, false, downloadUrl, null, 0, null, null);
        }

        return releaseMetadata(apk);
    }

    public synchronized Optional<Path> currentApkForDownload() throws IOException {
        if (!enabled) {
            return Optional.empty();
        }
        return Optional.ofNullable(currentApkTarget());
    }

    public synchronized PlayerApkReleaseResponse upload(MultipartFile file) throws IOException {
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
        Path temporaryAlias = null;
        try {
            copyBounded(file, temporaryApk);
            PlayerApkReleaseIdentity identity = apkValidator.validate(temporaryApk);
            setPosixPermissionsIfSupported(temporaryApk, PUBLIC_READ_FILE_PERMISSIONS);
            Path versionedApk = storageDirectory.resolve(identity.fileName());
            if (Files.exists(versionedApk, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(versionedApk, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("The versioned APK path is not a regular file");
                }
                if (!sha256(temporaryApk).equals(sha256(versionedApk))) {
                    throw new BadRequestException(
                            "APK_VERSION_CONFLICT",
                            "An APK with this version and build number already exists");
                }
            }

            Path currentApk = currentApkTarget();
            if (currentApk != null) {
                backupCurrentApk(currentApk);
            }
            if (!Files.exists(versionedApk, LinkOption.NOFOLLOW_LINKS)) {
                moveFile(temporaryApk, versionedApk, false);
            }

            temporaryAlias = storageDirectory.resolve(".bingo-player-android-current-" + UUID.randomUUID() + ".tmp");
            publishCurrentApk(versionedApk, temporaryAlias);
            return releaseMetadata(versionedApk);
        } finally {
            if (temporaryAlias != null) {
                Files.deleteIfExists(temporaryAlias);
            }
            Files.deleteIfExists(temporaryApk);
        }
    }

    private Path currentApkTarget() throws IOException {
        Path publishedApk = apkPath();
        if (!Files.exists(publishedApk, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.isSymbolicLink(publishedApk)) {
            Path targetName = Files.readSymbolicLink(publishedApk);
            if (targetName.isAbsolute() || targetName.getNameCount() != 1) {
                throw new IOException("The configured APK link does not point to a versioned release");
            }
            return versionedApkTarget(targetName.toString());
        }
        if (!Files.isRegularFile(publishedApk, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The configured APK path is not a regular file");
        }
        Path currentTargetFile = storageDirectory.resolve(CURRENT_APK_TARGET_FILENAME);
        if (Files.exists(currentTargetFile, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(currentTargetFile, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("The configured APK target marker is not a regular file");
            }
            return versionedApkTarget(Files.readString(currentTargetFile, StandardCharsets.UTF_8));
        }
        return publishedApk;
    }

    private Path versionedApkTarget(String fileName) throws IOException {
        if (!VERSIONED_APK_FILENAME.matcher(fileName).matches()) {
            throw new IOException("The configured APK target does not have a versioned filename");
        }
        Path target = storageDirectory.resolve(fileName).normalize();
        if (!storageDirectory.equals(target.getParent())
                || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The configured APK target is not a regular file");
        }
        return target;
    }

    private void publishCurrentApk(Path versionedApk, Path temporaryAlias) throws IOException {
        try {
            Files.createSymbolicLink(temporaryAlias, versionedApk.getFileName());
        } catch (IOException | UnsupportedOperationException symlinkFailure) {
            publishRegularFileAlias(versionedApk, temporaryAlias, symlinkFailure);
            return;
        }
        moveFile(temporaryAlias, apkPath(), true);
    }

    private void publishRegularFileAlias(
            Path versionedApk,
            Path temporaryAlias,
            Exception symlinkFailure) throws IOException {
        Path temporaryTargetFile = Files.createTempFile(storageDirectory, ".bingo-player-android-target-", ".tmp");
        try {
            Files.copy(versionedApk, temporaryAlias, StandardCopyOption.REPLACE_EXISTING);
            setPosixPermissionsIfSupported(temporaryAlias, PUBLIC_READ_FILE_PERMISSIONS);
            Files.writeString(temporaryTargetFile, versionedApk.getFileName().toString(), StandardCharsets.UTF_8);
            moveFile(temporaryAlias, apkPath(), true);
            moveFile(temporaryTargetFile, storageDirectory.resolve(CURRENT_APK_TARGET_FILENAME), true);
        } catch (IOException exception) {
            exception.addSuppressed(symlinkFailure);
            throw exception;
        } finally {
            Files.deleteIfExists(temporaryAlias);
            Files.deleteIfExists(temporaryTargetFile);
        }
    }

    private void backupCurrentApk(Path currentApk) throws IOException {
        Path backupDirectory = storageDirectory.resolve("backups");
        Files.createDirectories(backupDirectory);
        Path temporaryBackup = Files.createTempFile(backupDirectory, ".bingo-player-android-backup-", ".tmp");
        Path backup = backupDirectory.resolve(
                "bingo-player-android-" + BACKUP_TIMESTAMP_FORMATTER.format(Instant.now()) + "-" + UUID.randomUUID()
                        + ".apk");
        try {
            Files.copy(currentApk, temporaryBackup, StandardCopyOption.REPLACE_EXISTING);
            setPosixPermissionsIfSupported(temporaryBackup, PRIVATE_BACKUP_FILE_PERMISSIONS);
            moveFile(temporaryBackup, backup, false);
        } finally {
            Files.deleteIfExists(temporaryBackup);
        }
    }

    private static void setPosixPermissionsIfSupported(
            Path path,
            Set<PosixFilePermission> permissions) throws IOException {
        PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class);
        if (view != null) {
            view.setPermissions(permissions);
        }
    }

    private static void moveFile(Path source, Path target, boolean replaceExisting) throws IOException {
        try {
            if (replaceExisting) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (AtomicMoveNotSupportedException exception) {
            if (replaceExisting) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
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

    private PlayerApkReleaseResponse releaseMetadata(Path apk) throws IOException {
        return new PlayerApkReleaseResponse(
                true,
                true,
                downloadUrl,
                apk.getFileName().toString(),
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
