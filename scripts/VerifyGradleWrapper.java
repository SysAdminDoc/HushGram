/*
 * Copyright 2026 HushGram contributors. https://github.com/SysAdminDoc/HushGram
 * SPDX-License-Identifier: GPL-3.0-only
 */
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;

/** Runs from the JDK before either launcher loads any wrapper JAR code. */
public final class VerifyGradleWrapper {
    // Independently reviewed on 2026-12-12 against the .sha256 files on services.gradle.org for
    // 9.9.4 (its wrapper JAR is 9.9.3's). 9.9.1 fixed the critical GHSA-3cfg-jpcr-gfp3 (9.0.0 to 9.9.0), and 9.9.2 fixed
    // GHSA-7f7r-77ff-fr6f, GHSA-35pj-rg5r-8rpv, GHSA-99wf-vhq9-wm2x and GHSA-4mf6-7pm2-6wm8 (all
    // HIGH, 9.0.0 to 9.9.1).
    private static final String VERSION = "9.9.4";
    private static final String JAR_SHA256 = "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8";
    private static final String ZIP_SHA256 = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b";

    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException("Expected the checkout directory.");
            Path wrapper = Path.of(args[0]).resolve("gradle/wrapper");
            Properties properties = new Properties();
            try (InputStream input = Files.newInputStream(wrapper.resolve("gradle-wrapper.properties"))) {
                properties.load(input);
            } catch (Exception failure) {
                throw new IllegalStateException("Gradle wrapper properties are unreadable.", failure);
            }
            String reviewedUrl = "https://services.gradle.org/distributions/gradle-" + VERSION + "-bin.zip";
            if (!reviewedUrl.equals(properties.getProperty("distributionUrl"))) {
                throw new IllegalStateException("The wrapper distribution is not the reviewed Gradle " + VERSION + " binary URL.");
            }
            if (!ZIP_SHA256.equals(properties.getProperty("distributionSha256Sum"))) {
                throw new IllegalStateException("Gradle distribution ZIP SHA-256 does not match the reviewed publisher checksum.");
            }
            Path jar = wrapper.resolve("gradle-wrapper.jar");
            if (!Files.isRegularFile(jar)) throw new IllegalStateException("Gradle wrapper JAR is missing.");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(jar)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            if (!JAR_SHA256.equals(HexFormat.of().formatHex(digest.digest()))) {
                throw new IllegalStateException("Gradle wrapper JAR SHA-256 does not match the reviewed Gradle " + VERSION + " publisher checksum.");
            }
        } catch (Exception failure) {
            System.err.println("[wrapper] Refusing to execute: " + failure.getMessage());
            System.err.println("Review the version and official checksums at https://gradle.org/release-checksums/ before changing this gate.");
            System.exit(1);
        }
    }
}
