package com.nvidia.rtxremix.installer.download;

import java.util.Map;

/**
 * Known SHA-256 hashes for Prism Launcher portable releases.
 * Mirrored from installer.ps1 PRISM_KNOWN_HASHES.
 */
public final class PrismHashes {
    private PrismHashes() {}

    // Format: "version|variant" -> "sha256:hex"
    // Note: PowerShell used flat keys like '9.1|MSVC-Portable'
    // Here we use nested map: version -> variant -> hash
    public static final Map<String, Map<String, String>> KNOWN_HASHES = Map.ofEntries(
        // 9.x (minimum-supported; hashes computed locally from downloaded zips)
        Map.entry("9.1", Map.of(
            "MSVC-Portable", "b2441ce28e959627b0d5f6361c7ff8fee4ef8fa54ecb922ec734c259d4fe95ff",
            "MSVC-arm64-Portable", "6c9487fbcc87ebcce57dbff6bced512ee2cda8aceaccdb86a5dbd6ec32d9110f"
        )),
        Map.entry("9.2", Map.of(
            "MSVC-Portable", "82d485650049ff0ef834d08621292b0d1439ce433d43c130fd60686f9caad82b",
            "MSVC-arm64-Portable", "7f89eb7899a247efcc3f58aede04cdb02fc556d65dd41e144ce9d6b1f9905418"
        )),
        Map.entry("9.3", Map.of(
            "MSVC-Portable", "e04fc4f349610b83be14d083f9365e4a7974be8113ac7fa1530e6fa46cca528d",
            "MSVC-arm64-Portable", "3dc56a83cf168f3fb8d901c2a5a4e98d3c90fe6c202f148625a7277136ff4c1b"
        )),
        Map.entry("9.4", Map.of(
            "MSVC-Portable", "29c5cf47bc454fa6220925b4b988e4590dc7a3fa3920831d7d4fd79118773724",
            "MSVC-arm64-Portable", "c37514a0ae7f0051337119d80355389061ed8c2dfa98f8ff0688b965321c6477"
        )),

        // 10.x (GitHub API digest)
        Map.entry("10.0.0", Map.of(
            "MSVC-Portable", "b9606f5745bd6a85e2b077803006cc5db9f59c1833775b6e3528ee956cc09e48",
            "MSVC-arm64-Portable", "3e4e79abf1d3665bc9527b8d4112a17754c5395cec040fc8d48c76425b647558"
        )),
        Map.entry("10.0.1", Map.of(
            "MSVC-Portable", "f7958f7afb9a25883d128b628a9aeb1af93a53e09fe924c05f575370608f0aa1",
            "MSVC-arm64-Portable", "4e5a3cefc24ad36733acf173295298c684b0d68d4ebdd2b8b83efc251299051f"
        )),
        Map.entry("10.0.2", Map.of(
            "MSVC-Portable", "9e30e1fe0615184766d2a14b9d27b60c1c6c482b0fcc6174cb326a5fe276f2bf",
            "MSVC-arm64-Portable", "53341fda065d0bc43daa0240e084b9be0f5988fa0d50affefd8107fcb8bf51d4"
        )),
        Map.entry("10.0.5", Map.of(
            "MSVC-Portable", "2ef7b0da51c270ba8065dcb1900288df331ec8fd6a3521a786c10c76c70fcc06",
            "MSVC-arm64-Portable", "d0f02a7eddc1db22aac5ebce3b43195b6670352205dcb93e64077553a359f279"
        )),

        // 11.x (GitHub API digest)
        Map.entry("11.0.0", Map.of(
            "MSVC-Portable", "a00bc7efb0a57800bf7dbca181657264edc91c4eecbb23d37214d5ccbcca7a0f",
            "MSVC-arm64-Portable", "00810a6aa582e1515ec5b4693100750bd7ac536944ed15d67fc3cc4984f687ee"
        )),
        Map.entry("11.0.1", Map.of(
            "MSVC-Portable", "16bd4b074879f5029aefa8855be7929ec59fe69e2788054795e0b0d51595c67c",
            "MSVC-arm64-Portable", "ec85cbb95119bf58ed6406cc21caf5de1c5ec2ee7d39aa54051dbbbcc7f3b04c"
        )),
        Map.entry("11.0.2", Map.of(
            "MSVC-Portable", "2370410de1e631aa06da58d042fb0acfc69dedaf90e97b7dfa3dee1c48a77f71",
            "MSVC-arm64-Portable", "afa21a7de02d3635c74a4fa408f7a6765535ef200eef47b1f44e648bbef7e6e2"
        ))
    );

    public static final String FALLBACK_VERSION = "9.1";
    public static final String DEFAULT_VARIANT = "MSVC-Portable";
    public static final String ARM64_VARIANT = "MSVC-arm64-Portable";

    /**
     * Get expected SHA-256 for a Prism version and variant.
     * @param version Prism version (e.g., "11.0.2")
     * @param variant Variant (e.g., "MSVC-Portable", "MSVC-arm64-Portable")
     * @return SHA-256 hex string (lowercase, no prefix), or null if unknown
     */
    public static String getHash(String version, String variant) {
        Map<String, String> variants = KNOWN_HASHES.get(version);
        if (variants == null) return null;
        return variants.get(variant);
    }

    /**
     * Get expected SHA-256 for a Prism version, auto-selecting variant by host architecture.
     * @param version Prism version (e.g., "11.0.2")
     * @return SHA-256 hex string (lowercase, no prefix), or null if unknown
     */
    public static String getHashForHost(String version) {
        boolean isArm64 = System.getProperty("os.arch").toLowerCase().contains("aarch64") ||
                          System.getProperty("os.arch").toLowerCase().contains("arm64");
        String variant = isArm64 ? ARM64_VARIANT : DEFAULT_VARIANT;
        return getHash(version, variant);
    }
}