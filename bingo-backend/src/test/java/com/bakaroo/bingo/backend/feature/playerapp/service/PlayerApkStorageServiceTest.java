package com.bakaroo.bingo.backend.feature.playerapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

class PlayerApkStorageServiceTest {
    private static final String DOWNLOAD_URL = "https://bingo.bakaroo.com/download-apk";

    @TempDir
    Path temporaryDirectory;

    @Test
    void storesValidApkAndReturnsPublicReleaseMetadata() throws Exception {
        PlayerApkStorageService service = service(true);
        MockMultipartFile file = apk("bingo-player.apk");

        var uploaded = service.upload(file);
        Path storedApk = temporaryDirectory.resolve("bingo-player-android.apk");
        Path versionedApk = temporaryDirectory.resolve("bingo-player-android-v0.1.2+1.apk");

        assertTrue(uploaded.enabled());
        assertTrue(uploaded.available());
        assertEquals(DOWNLOAD_URL, uploaded.downloadUrl());
        assertEquals("bingo-player-android-v0.1.2+1.apk", uploaded.fileName());
        assertEquals(file.getSize(), uploaded.sizeBytes());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.getBytes())),
                uploaded.sha256());
        assertTrue(Files.isSymbolicLink(storedApk));
        assertTrue(Files.exists(storedApk));
        assertTrue(Files.isSameFile(storedApk, versionedApk));
        assertEquals(versionedApk, service.currentApkForDownload().orElseThrow());
        assertEquals(uploaded, service.currentRelease());
    }

    @Test
    void rejectsInvalidReplacementWithoutChangingCurrentRelease() throws Exception {
        PlayerApkStorageService service = service(true);
        var current = service.upload(apk("current.apk"));

        assertThrows(BadRequestException.class,
                () -> service.upload(new MockMultipartFile("file", "not-an-apk.apk", "application/octet-stream",
                        "not a zip".getBytes())));

        assertEquals(current, service.currentRelease());
        assertFalse(Files.exists(temporaryDirectory.resolve("backups")));
    }

    @Test
    void resolvesVersionedReleaseFromRegularFilePublicationMarker() throws Exception {
        String fileName = "bingo-player-android-v0.1.2+32.apk";
        Path versionedApk = temporaryDirectory.resolve(fileName);
        Files.writeString(versionedApk, "versioned-release");
        Files.writeString(temporaryDirectory.resolve("bingo-player-android.apk"), "stable-copy");
        Files.writeString(temporaryDirectory.resolve(".bingo-player-android-current"), fileName);

        assertEquals(versionedApk, service(true).currentApkForDownload().orElseThrow());
    }

    @Test
    void rejectsFakeManifestAndKeepsExistingReleaseIntact() throws Exception {
        Path storedApk = temporaryDirectory.resolve("bingo-player-android.apk");
        byte[] currentRelease = "working-release".getBytes();
        Files.write(storedApk, currentRelease);
        var service = new PlayerApkStorageService(
                true,
                temporaryDirectory.toString(),
                DOWNLOAD_URL,
                new AndroidPlayerApkValidator(new ObjectMapper()));

        assertThrows(BadRequestException.class, () -> service.upload(apk("fake.apk")));

        assertEquals(new String(currentRelease), Files.readString(storedApk));
    }

    @Test
    void replacesThePublishedApkAfterValidatingTheNewArchive() throws Exception {
        PlayerApkStorageService service = service(true);
        var first = service.upload(apk("first.apk"));
        MockMultipartFile replacement = new MockMultipartFile(
                "file", "replacement.apk", "application/octet-stream", apkBytes(new byte[] {4, 5, 6}));

        var updated = service.upload(replacement);
        Path previousRelease = temporaryDirectory.resolve("bingo-player-android-v0.1.2+1.apk");
        Path currentRelease = temporaryDirectory.resolve("bingo-player-android-v0.1.2+4.apk");
        Path publishedApk = temporaryDirectory.resolve("bingo-player-android.apk");

        assertNotEquals(first.sha256(), updated.sha256());
        assertEquals("bingo-player-android-v0.1.2+4.apk", updated.fileName());
        assertEquals(updated, service.currentRelease());
        assertTrue(Files.exists(previousRelease));
        assertTrue(Files.isSymbolicLink(publishedApk));
        assertTrue(Files.isSameFile(publishedApk, currentRelease));
        try (var backups = Files.list(temporaryDirectory.resolve("backups"))) {
            Path backup = backups.findFirst().orElseThrow();
            assertTrue(backup.getFileName().toString().matches(
                    "bingo-player-android-\\d{8}T\\d{9}Z-[0-9a-f-]{36}\\.apk"));
            assertEquals(
                    first.sha256(),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(backup))));
        }
    }

    @Test
    void rejectsWrongExtensionAndOversizedFilesBeforeWriting() {
        PlayerApkStorageService service = service(true);

        assertThrows(BadRequestException.class, () -> service.upload(
                new MockMultipartFile("file", "release.zip", "application/zip", apkBytes())));
        assertThrows(BadRequestException.class, () -> service.upload(oversizedApk()));

        assertFalse(Files.exists(temporaryDirectory.resolve("bingo-player-android.apk")));
    }

    @Test
    void disabledEnvironmentDoesNotExposeOrAcceptAnApk() throws Exception {
        PlayerApkStorageService service = service(false);

        var current = service.currentRelease();
        assertFalse(current.enabled());
        assertFalse(current.available());
        assertNull(current.downloadUrl());
        assertThrows(BadRequestException.class, () -> service.upload(apk("release.apk")));
    }

    private PlayerApkStorageService service(boolean enabled) {
        return new PlayerApkStorageService(enabled, temporaryDirectory.toString(),
                enabled ? DOWNLOAD_URL : "", PlayerApkStorageServiceTest::validateTestArchive);
    }

    private static PlayerApkReleaseIdentity validateTestArchive(Path apk) throws IOException {
        try (ZipFile archive = new ZipFile(apk.toFile())) {
            ZipEntry manifestEntry = archive.getEntry("AndroidManifest.xml");
            if (manifestEntry == null) {
                throw new BadRequestException("INVALID_APK_FILE", "Invalid test archive");
            }
            try (InputStream manifest = archive.getInputStream(manifestEntry)) {
                int versionCode = manifest.read();
                if (versionCode < 1) {
                    throw new BadRequestException("INVALID_APK_FILE", "Invalid test archive");
                }
                return new PlayerApkReleaseIdentity("0.1.2", versionCode);
            }
        } catch (java.util.zip.ZipException exception) {
            throw new BadRequestException("INVALID_APK_FILE", "Invalid test archive");
        }
    }

    private static MockMultipartFile apk(String name) {
        return new MockMultipartFile("file", name, "application/vnd.android.package-archive", apkBytes());
    }

    private static byte[] apkBytes() {
        return apkBytes(new byte[] {1, 2, 3});
    }

    private static byte[] apkBytes(byte[] manifest) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
                zip.write(manifest);
                zip.closeEntry();
            }
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static MultipartFile oversizedApk() {
        return new MultipartFile() {
            @Override
            public String getName() {
                return "file";
            }

            @Override
            public String getOriginalFilename() {
                return "release.apk";
            }

            @Override
            public String getContentType() {
                return "application/vnd.android.package-archive";
            }

            @Override
            public boolean isEmpty() {
                return false;
            }

            @Override
            public long getSize() {
                return PlayerApkStorageService.MAX_APK_SIZE_BYTES + 1;
            }

            @Override
            public byte[] getBytes() {
                return new byte[0];
            }

            @Override
            public InputStream getInputStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public void transferTo(File destination) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
