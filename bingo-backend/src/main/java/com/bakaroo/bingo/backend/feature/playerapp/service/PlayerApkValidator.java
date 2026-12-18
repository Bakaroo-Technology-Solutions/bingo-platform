package com.bakaroo.bingo.backend.feature.playerapp.service;

import java.io.IOException;
import java.nio.file.Path;

@FunctionalInterface
public interface PlayerApkValidator {
    PlayerApkReleaseIdentity validate(Path apk) throws IOException;
}
