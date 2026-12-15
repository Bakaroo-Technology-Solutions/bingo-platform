package com.bakaroo.bingo.backend.feature.playerapp.service;

public record PlayerApkReleaseIdentity(String versionName, long versionCode) {
    public String fileName() {
        return "bingo-player-android-v" + versionName + "+" + versionCode + ".apk";
    }
}
