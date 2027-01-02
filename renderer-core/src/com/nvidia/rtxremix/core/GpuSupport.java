/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides from GPU names and driver versions whether this machine can run RTX Remix.
 *
 * <p>Supported: an NVIDIA GeForce RTX 30 series or newer GPU (or the professional RTX
 * cards of the same generations) with at least {@link #MIN_DRIVER_HUNDREDTHS}.
 * Experimental: a discrete AMD Radeon RX 6000 series or newer (RDNA 2 and later, which
 * have hardware ray tracing) or Radeon PRO W6000 and newer, and a discrete Intel Arc.
 * Integrated Radeon and Arc graphics, RX 5000 and older, and older NVIDIA GPUs are
 * unsupported. Experimental GPUs count only when the caller allows them.
 *
 * <p>Pure string logic so the decision is testable; querying the adapters and the GL
 * context belongs to the caller.
 */
public final class GpuSupport {
    /** NVIDIA driver 616.92, the README minimum, in hundredths. */
    public static final int MIN_DRIVER_HUNDREDTHS = 61692;
    /** The oldest supported GeForce RTX series. */
    public static final int MIN_GEFORCE_RTX_SERIES = 30;
    /** The oldest experimental Radeon RX generation: 6 for the RX 6000 series (RDNA 2). */
    public static final int MIN_RADEON_GENERATION = 6;

    /**
     * The GL extensions the GL/Vulkan interop ({@code GlInterop}) cannot run without:
     * importing Remix's shared images through external memory with Win32 handles.
     */
    public static final List<String> REQUIRED_INTEROP_EXTENSIONS = List.of(
            "GL_EXT_memory_object",
            "GL_EXT_memory_object_win32");

    /**
     * The GL extensions that let GL itself wait on and signal Remix's Vulkan timeline
     * semaphores. NVIDIA's GL exposes them; AMD's lacks {@code GL_NV_timeline_semaphore}
     * and binary GL semaphores cannot hold a timeline payload, so without all three the
     * interop synchronises on the CPU instead.
     */
    public static final List<String> GL_SEMAPHORE_SYNC_EXTENSIONS = List.of(
            "GL_EXT_semaphore",
            "GL_EXT_semaphore_win32",
            "GL_NV_timeline_semaphore");

    private static final Pattern RTX_NUMBER = Pattern.compile("\\bRTX\\s*(\\d{4})\\b");
    private static final Pattern RTX_AMPERE_PRO = Pattern.compile("\\bRTX\\s*A\\d{3,4}\\b");
    private static final Pattern NEWER_PRO_GENERATION = Pattern.compile("\\b(ADA|BLACKWELL)\\b");
    private static final Pattern GL_VERSION_DRIVER = Pattern.compile("NVIDIA\\s+(\\d{3})\\.(\\d{1,2})\\b");
    private static final Pattern RADEON_RX = Pattern.compile("\\bRX\\s*(\\d{4})(?!\\d)");
    private static final Pattern RADEON_PRO_W = Pattern.compile("\\bPRO\\s*W(\\d{4})(?!\\d)");
    private static final Pattern INTEL_ARC_DISCRETE =
            Pattern.compile("\\bARC\\b(?:\\s*\\(TM\\))?\\s*(?:PRO\\s*)?[AB]\\d{2,3}M?\\b");

    /** The GPU families Remix may run on, best first. */
    public enum Tier {
        NVIDIA,
        EXPERIMENTAL_AMD,
        EXPERIMENTAL_INTEL;

        public boolean experimental() {
            return this != NVIDIA;
        }
    }

    /** The outcome of a check. */
    public enum Status {
        SUPPORTED_NVIDIA(Tier.NVIDIA),
        EXPERIMENTAL_AMD(Tier.EXPERIMENTAL_AMD),
        EXPERIMENTAL_INTEL(Tier.EXPERIMENTAL_INTEL),
        /** No GPU Remix may run on (or only experimental ones, and they are not allowed). */
        UNSUPPORTED(null),
        /** A supported NVIDIA GPU whose driver is older than the minimum. */
        DRIVER_TOO_OLD(null),
        /** Nothing could be learned; callers keep their default behaviour. */
        UNKNOWN(null);

        private final Tier tier;

        Status(Tier tier) {
            this.tier = tier;
        }

        /** The tier Remix runs on, or null when it does not run. */
        public Tier tier() {
            return tier;
        }

        static Status of(Tier tier) {
            return switch (tier) {
                case NVIDIA -> SUPPORTED_NVIDIA;
                case EXPERIMENTAL_AMD -> EXPERIMENTAL_AMD;
                case EXPERIMENTAL_INTEL -> EXPERIMENTAL_INTEL;
            };
        }
    }

    /** A status and the GPU (and driver, or reason) it was decided on, for logs and messages. */
    public record Verdict(Status status, String detail) {
        public Verdict {
            Objects.requireNonNull(status, "status");
            detail = detail == null ? "" : detail;
        }

        /** Whether Remix may run, supported or experimental. */
        public boolean allowed() {
            return status.tier() != null;
        }

        public boolean experimental() {
            return allowed() && status.tier().experimental();
        }
    }

    /**
     * A display adapter as Windows reports it; {@code windowsDriverVersion} may be empty and
     * {@code memoryBytes} is its dedicated video memory, 0 when unknown.
     */
    public record Adapter(String name, String windowsDriverVersion, long memoryBytes) {
        public Adapter {
            name = name == null ? "" : name.strip();
            windowsDriverVersion = windowsDriverVersion == null ? "" : windowsDriverVersion.strip();
            memoryBytes = Math.max(0L, memoryBytes);
        }

        public Adapter(String name, String windowsDriverVersion) {
            this(name, windowsDriverVersion, 0L);
        }
    }

    private GpuSupport() {
    }

    /** Whether the name is an NVIDIA GPU at all. */
    public static boolean isNvidia(String vendorOrName) {
        if (vendorOrName == null) {
            return false;
        }
        String upper = vendorOrName.toUpperCase(Locale.ROOT);
        return upper.contains("NVIDIA") || upper.contains("GEFORCE") || upper.contains("QUADRO");
    }

    /**
     * Whether a GPU name, as {@code GL_RENDERER} or Windows reports it, is a GeForce RTX
     * 30 series or newer, or a professional RTX card of the Ampere generation or newer.
     */
    public static boolean isSupportedModel(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.contains("RTX")) {
            return false;
        }
        // Turing professional and Titan cards carry RTX numbers that read like newer series.
        if (upper.contains("QUADRO") || upper.contains("TITAN RTX")) {
            return false;
        }
        if (NEWER_PRO_GENERATION.matcher(upper).find() || RTX_AMPERE_PRO.matcher(upper).find()) {
            return true;
        }
        Matcher number = RTX_NUMBER.matcher(upper);
        return number.find()
                && Integer.parseInt(number.group(1)) / 100 >= MIN_GEFORCE_RTX_SERIES;
    }

    /**
     * Whether a name is a discrete AMD GPU with hardware ray tracing: Radeon RX 6000 series
     * or newer, or Radeon PRO W6000 or newer. Integrated "Radeon Graphics" and "Radeon 780M"
     * style names carry no RX or W model number and do not match.
     */
    public static boolean isExperimentalAmdModel(String name) {
        if (name == null) {
            return false;
        }
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.contains("RADEON") && !upper.contains("AMD")) {
            return false;
        }
        Matcher rx = RADEON_RX.matcher(upper);
        if (rx.find()) {
            return Integer.parseInt(rx.group(1)) / 1000 >= MIN_RADEON_GENERATION;
        }
        Matcher pro = RADEON_PRO_W.matcher(upper);
        return pro.find() && Integer.parseInt(pro.group(1)) / 1000 >= MIN_RADEON_GENERATION;
    }

    /**
     * Whether a name is a discrete Intel Arc GPU (A or B series, including Arc Pro).
     * Integrated "Arc Graphics" and "Arc 140V" style names do not match.
     */
    public static boolean isExperimentalIntelModel(String name) {
        if (name == null) {
            return false;
        }
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.contains("INTEL") && INTEL_ARC_DISCRETE.matcher(upper).find();
    }

    /** Whether a GPU has ray tracing hardware, whatever Remix makes of it. */
    public enum RayTracing {
        HARDWARE,
        NONE,
        /** The name does not tell; callers leave such a GPU alone. */
        UNKNOWN
    }

    private static final Pattern NVIDIA_WITHOUT_RT = Pattern.compile(
            "\\b(GTX|GTS?|MX\\s*\\d{2,3}|NVS|QUADRO|TITAN|TESLA\\s+[KMP]\\d+|T\\d{3,4}|GEFORCE\\s+\\d)");
    private static final Pattern AMD_WITH_RT = Pattern.compile(
            "\\bRX\\s*[6-9]\\d{3}|\\bPRO\\s*W[6-9]\\d{3}|\\b[6-8][1-9]0M\\b|\\b80[4-6]0S\\b"
                    + "|\\bNAVI\\s?[2-4]\\d|\\b(REMBRANDT|PHOENIX|RAPHAEL|VANGOGH|STRIX)");
    private static final Pattern AMD_WITHOUT_RT = Pattern.compile(
            "\\bRX\\s*(5\\d{3}|\\d{3})(?!\\d)|\\bVEGA|\\bRADEON(\\s*\\(TM\\))?\\s+(VII|HD|R[5-9])\\b|\\bFIREPRO"
                    + "|\\bPRO\\s+(W[1-5]|WX|VII|DUO|[45]\\d{2})|\\bNAVI\\s?1\\d"
                    + "|\\b(POLARIS|RAVEN|PICASSO|RENOIR|LUCIENNE|CEZANNE|BARCELO)");
    private static final Pattern INTEL_WITHOUT_RT = Pattern.compile("\\b(U?HD\\s+GRAPHICS|IRIS)");
    private static final Pattern APPLE_GENERATION = Pattern.compile("\\bAPPLE\\s+M(\\d+)\\b");

    /**
     * Reads from a GPU name, as {@code GL_RENDERER} or Windows reports it, whether it has ray
     * tracing hardware. RTX 20 series, Radeon RX 6000 and Arc GPUs do, even where Remix does not
     * run. Names shared by both kinds, such as plain "AMD Radeon(TM) Graphics", are unknown.
     */
    public static RayTracing rayTracing(String name) {
        if (name == null || name.isBlank()) {
            return RayTracing.UNKNOWN;
        }
        String upper = name.toUpperCase(Locale.ROOT);
        if (isNvidia(upper)) {
            return upper.contains("RTX") ? RayTracing.HARDWARE : without(NVIDIA_WITHOUT_RT, upper);
        }
        Matcher apple = APPLE_GENERATION.matcher(upper);
        if (apple.find()) {
            // M3 brought ray tracing hardware to Macs.
            return Integer.parseInt(apple.group(1)) >= 3 ? RayTracing.HARDWARE : RayTracing.NONE;
        }
        if (upper.contains("INTEL")) {
            return upper.contains("ARC") ? RayTracing.HARDWARE : without(INTEL_WITHOUT_RT, upper);
        }
        if (upper.contains("RADEON") || upper.contains("AMD") || upper.contains("FIREPRO")) {
            return AMD_WITH_RT.matcher(upper).find() ? RayTracing.HARDWARE : without(AMD_WITHOUT_RT, upper);
        }
        return RayTracing.UNKNOWN;
    }

    private static RayTracing without(Pattern pattern, String upper) {
        return pattern.matcher(upper).find() ? RayTracing.NONE : RayTracing.UNKNOWN;
    }

    /**
     * Whether software ray tracing may be offered on a machine Remix cannot use: some GPU is known
     * to lack ray tracing hardware and none has it. Virtual display adapters do not count.
     */
    public static boolean lacksRayTracing(List<Adapter> adapters) {
        boolean lacking = false;
        for (Adapter adapter : adapters == null ? List.<Adapter>of() : adapters) {
            switch (rayTracing(adapter.name())) {
                case HARDWARE -> {
                    return false;
                }
                case NONE -> lacking = true;
                case UNKNOWN -> {
                }
            }
        }
        return lacking;
    }

    /** The tier a GPU name belongs to, ignoring the driver, or null when Remix cannot run on it. */
    public static Tier tierOf(String name) {
        if (isSupportedModel(name)) {
            return Tier.NVIDIA;
        }
        if (isExperimentalAmdModel(name)) {
            return Tier.EXPERIMENTAL_AMD;
        }
        if (isExperimentalIntelModel(name)) {
            return Tier.EXPERIMENTAL_INTEL;
        }
        return null;
    }

    /**
     * Converts a Windows display driver version such as {@code 32.0.16.1692} to the NVIDIA
     * release it encodes (616.92) in hundredths: the last five digits of the last two fields.
     */
    public static OptionalInt nvidiaDriverFromWindowsVersion(String windowsVersion) {
        if (windowsVersion == null) {
            return OptionalInt.empty();
        }
        String[] fields = windowsVersion.strip().split("\\.");
        if (fields.length != 4 || fields[2].isEmpty() || fields[3].isEmpty() || fields[3].length() > 4) {
            return OptionalInt.empty();
        }
        String digits = fields[2] + "0".repeat(4 - fields[3].length()) + fields[3];
        if (!digits.chars().allMatch(Character::isDigit) || digits.length() < 5) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Integer.parseInt(digits.substring(digits.length() - 5)));
    }

    /** Reads the driver release from an NVIDIA {@code GL_VERSION}, such as {@code 4.6.0 NVIDIA 616.92}. */
    public static OptionalInt nvidiaDriverFromGlVersion(String glVersion) {
        if (glVersion == null) {
            return OptionalInt.empty();
        }
        Matcher matcher = GL_VERSION_DRIVER.matcher(glVersion.toUpperCase(Locale.ROOT));
        if (!matcher.find()) {
            return OptionalInt.empty();
        }
        String minor = matcher.group(2).length() == 1 ? matcher.group(2) + "0" : matcher.group(2);
        return OptionalInt.of(Integer.parseInt(matcher.group(1)) * 100 + Integer.parseInt(minor));
    }

    /** Formats hundredths as a driver release, 61692 as {@code 616.92}. */
    public static String formatDriver(int hundredths) {
        return String.format(Locale.ROOT, "%d.%02d", hundredths / 100, hundredths % 100);
    }

    /**
     * Classifies the context Minecraft created from its {@code GL_VENDOR}, {@code GL_RENDERER}
     * and {@code GL_VERSION}.
     *
     * @param allowExperimental whether AMD and Intel GPUs may run Remix
     */
    public static Verdict classifyGlContext(
            String vendor, String renderer, String version, boolean allowExperimental) {
        if ((vendor == null || vendor.isBlank()) && (renderer == null || renderer.isBlank())) {
            return new Verdict(Status.UNKNOWN, "no GL vendor or renderer");
        }
        String gpu = renderer == null ? "" : renderer.strip();
        if (isNvidia(vendor) || isNvidia(gpu)) {
            if (!isSupportedModel(gpu)) {
                return new Verdict(Status.UNSUPPORTED, gpu);
            }
            OptionalInt driver = nvidiaDriverFromGlVersion(version);
            if (isDriverTooOld(driver)) {
                return new Verdict(Status.DRIVER_TOO_OLD, gpu + ", driver " + formatDriver(driver.getAsInt()));
            }
            return new Verdict(Status.SUPPORTED_NVIDIA, gpu);
        }
        Tier tier = tierOf(gpu);
        if (tier == null) {
            return new Verdict(Status.UNSUPPORTED, describe(vendor, gpu));
        }
        if (!allowExperimental) {
            return new Verdict(Status.UNSUPPORTED, gpu + ", experimental GPUs not allowed");
        }
        return new Verdict(Status.of(tier), gpu);
    }

    /**
     * The adapters to decide on when Windows did not answer every query. A missing answer may be the
     * capable GPU, so only a supported NVIDIA card already found settles it; otherwise the list is
     * empty, which leaves the decision to the GL context.
     */
    public static List<Adapter> trustedAdapters(List<Adapter> adapters, boolean complete) {
        return complete || classifyAdapters(adapters, false).status() == Status.SUPPORTED_NVIDIA
                ? adapters : List.of();
    }

    /**
     * Classifies the machine's display adapters before any window exists, picking the best
     * one: an NVIDIA RTX GPU with a current driver, then an AMD RDNA 2+ GPU, then an Intel
     * Arc. A hybrid laptop's integrated GPU never counts against its discrete one.
     *
     * @param allowExperimental whether AMD and Intel GPUs may run Remix
     */
    public static Verdict classifyAdapters(List<Adapter> adapters, boolean allowExperimental) {
        if (adapters == null || adapters.isEmpty()) {
            return new Verdict(Status.UNKNOWN, "no display adapters reported");
        }
        Adapter outdated = null;
        int outdatedDriver = 0;
        Adapter best = null;
        Tier bestTier = null;
        boolean experimentalRefused = false;
        for (Adapter adapter : adapters) {
            Tier tier = tierOf(adapter.name());
            if (tier == null) {
                continue;
            }
            if (tier == Tier.NVIDIA) {
                OptionalInt driver = nvidiaDriverFromWindowsVersion(adapter.windowsDriverVersion());
                if (isDriverTooOld(driver)) {
                    if (outdated == null) {
                        outdated = adapter;
                        outdatedDriver = driver.getAsInt();
                    }
                    continue;
                }
            } else if (!allowExperimental) {
                experimentalRefused = true;
                continue;
            }
            if (bestTier == null || tier.ordinal() < bestTier.ordinal()) {
                best = adapter;
                bestTier = tier;
            }
        }
        if (best != null) {
            return new Verdict(Status.of(bestTier), best.name());
        }
        if (outdated != null) {
            return new Verdict(Status.DRIVER_TOO_OLD,
                    outdated.name() + ", driver " + formatDriver(outdatedDriver));
        }
        List<String> names = new ArrayList<>();
        for (Adapter adapter : adapters) {
            if (!adapter.name().isEmpty()) {
                names.add(adapter.name());
            }
        }
        String detail = String.join(", ", names);
        if (experimentalRefused) {
            detail += ", experimental GPUs not allowed";
        }
        return new Verdict(Status.UNSUPPORTED, detail);
    }

    /** The {@link #REQUIRED_INTEROP_EXTENSIONS} missing from the extensions a context exposes. */
    public static List<String> missingInteropExtensions(Collection<String> present) {
        List<String> missing = new ArrayList<>();
        for (String extension : REQUIRED_INTEROP_EXTENSIONS) {
            if (present == null || !present.contains(extension)) {
                missing.add(extension);
            }
        }
        return missing;
    }

    /**
     * Whether the interop can synchronise with Remix through GL timeline semaphores, rather
     * than through the CPU fallback: every {@link #GL_SEMAPHORE_SYNC_EXTENSIONS} is present
     * and the fallback is not forced.
     */
    public static boolean glSemaphoreSync(Collection<String> present, boolean forceFallback) {
        return !forceFallback && present != null && present.containsAll(GL_SEMAPHORE_SYNC_EXTENSIONS);
    }

    /**
     * Parses {@code name|driverVersion} lines, one adapter per line, as the adapter query
     * prints them. Blank lines are skipped; a line without a separator is a name alone.
     */
    public static List<Adapter> parseAdapterLines(String output) {
        List<Adapter> adapters = new ArrayList<>();
        if (output == null) {
            return adapters;
        }
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            int separator = line.lastIndexOf('|');
            Adapter adapter = separator < 0
                    ? new Adapter(line, "")
                    : new Adapter(line.substring(0, separator), line.substring(separator + 1));
            if (!adapter.name().isEmpty()) {
                adapters.add(adapter);
            }
        }
        return adapters;
    }

    /**
     * Parses {@code reg query <display class key> /s} output: each adapter is a numbered
     * subkey ({@code \0000}, {@code \0001}, ...) with {@code DriverDesc} and
     * {@code DriverVersion} values, and usually its video memory in
     * {@code HardwareInformation.qwMemorySize} (REG_QWORD). The older 32-bit
     * {@code HardwareInformation.MemorySize} (REG_DWORD, or little-endian REG_BINARY)
     * saturates just under 4 GiB, so it is only used when the 64-bit value is absent.
     * Deeper subkeys and keys without a description are skipped.
     */
    public static List<Adapter> parseRegistryQuery(String output) {
        List<Adapter> adapters = new ArrayList<>();
        if (output == null) {
            return adapters;
        }
        boolean adapterKey = false;
        String description = null;
        String version = "";
        long qwMemory = 0L;
        long memory = 0L;
        for (String line : output.split("\\R")) {
            if (line.startsWith("HKEY_")) {
                if (adapterKey && description != null) {
                    adapters.add(new Adapter(description, version, qwMemory > 0 ? qwMemory : memory));
                }
                adapterKey = REGISTRY_ADAPTER_KEY.matcher(line.strip()).find();
                description = null;
                version = "";
                qwMemory = 0L;
                memory = 0L;
                continue;
            }
            if (!adapterKey) {
                continue;
            }
            Matcher value = REGISTRY_VALUE.matcher(line);
            if (!value.matches()) {
                continue;
            }
            String data = value.group(3) == null ? "" : value.group(3).strip();
            if (value.group(1).equalsIgnoreCase("DriverDesc")) {
                description = data;
            } else if (value.group(1).equalsIgnoreCase("DriverVersion")) {
                version = data;
            } else if (value.group(1).equalsIgnoreCase("HardwareInformation.qwMemorySize")) {
                qwMemory = parseRegistryNumber(value.group(2), data);
            } else if (value.group(1).equalsIgnoreCase("HardwareInformation.MemorySize")) {
                memory = parseRegistryNumber(value.group(2), data);
            }
        }
        if (adapterKey && description != null) {
            adapters.add(new Adapter(description, version, qwMemory > 0 ? qwMemory : memory));
        }
        adapters.removeIf(adapter -> adapter.name().isEmpty());
        return adapters;
    }

    private static final Pattern REGISTRY_ADAPTER_KEY = Pattern.compile("\\\\\\d{4}$");
    private static final Pattern REGISTRY_VALUE =
            Pattern.compile("^\\s+(\\S.*?)\\s+(REG_[A-Z_0-9]+)(?:\\s+(.*))?$");

    /**
     * Reads a numeric registry value as {@code reg query} prints it: REG_DWORD and REG_QWORD
     * as {@code 0x} hex, REG_BINARY as hex bytes in little-endian order (at most eight).
     * Returns 0 for any other type or anything unreadable.
     */
    static long parseRegistryNumber(String type, String data) {
        if (type == null || data == null || data.isEmpty()) {
            return 0L;
        }
        try {
            if (type.equals("REG_DWORD") || type.equals("REG_QWORD")) {
                String hex = data.regionMatches(true, 0, "0x", 0, 2) ? data.substring(2) : data;
                return Math.max(0L, Long.parseUnsignedLong(hex, 16));
            }
            if (type.equals("REG_BINARY") && data.length() % 2 == 0 && data.length() <= 16) {
                long result = 0L;
                for (int i = data.length() - 2; i >= 0; i -= 2) {
                    result = (result << 8) | Integer.parseInt(data.substring(i, i + 2), 16);
                }
                return Math.max(0L, result);
            }
        } catch (NumberFormatException e) {
            return 0L;
        }
        return 0L;
    }

    private static String describe(String vendor, String renderer) {
        String v = vendor == null ? "" : vendor.strip();
        if (v.isEmpty()) {
            return renderer;
        }
        return renderer.isEmpty() ? v : renderer + " (" + v + ")";
    }

    /**
     * The minimum is a Windows release. Linux drivers are numbered apart and older numbers work there, so under
     * Wine or Proton the version decides nothing.
     */
    private static boolean isDriverTooOld(OptionalInt driver) {
        return !WineHost.detected() && driver.isPresent() && driver.getAsInt() < MIN_DRIVER_HUNDREDTHS;
    }
}
