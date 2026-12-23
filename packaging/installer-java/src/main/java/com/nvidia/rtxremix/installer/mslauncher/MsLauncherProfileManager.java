package com.nvidia.rtxremix.installer.mslauncher;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public class MsLauncherProfileManager {
    private static final Logger LOGGER = Logger.getLogger(MsLauncherProfileManager.class.getName());

    public static final String RECOMMENDED_JVM_ARGS =
            "-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 " +
            "-XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M " +
            "-XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump";

    private static final List<String> PREVIOUS_RECOMMENDED_JVM_ARGS = List.of(
            "-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M -XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump",
            "-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M -XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump",
            "-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M -XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump"
    );

    private final Path profilesPath;
    private final Supplier<Boolean> unattended;
    private final Supplier<Boolean> confirmOverwrite;

    public MsLauncherProfileManager(Path profilesPath, Supplier<Boolean> unattended, Supplier<Boolean> confirmOverwrite) {
        this.profilesPath = profilesPath;
        this.unattended = unattended;
        this.confirmOverwrite = confirmOverwrite;
    }

    public static MsLauncherProfileManager createDefault(Supplier<Boolean> unattended, Supplier<Boolean> confirmOverwrite) {
        Path path = MsLauncherProfiles.findLauncherProfilesPath()
                .orElseThrow(() -> new IllegalStateException("Cannot determine launcher_profiles.json path"));
        return new MsLauncherProfileManager(path, unattended, confirmOverwrite);
    }

    public void ensureProfile(MsLoaderProvider provider, Path instanceDir) throws IOException {
        MsLauncherProfiles profiles = MsLauncherProfiles.load(profilesPath);

        String profileName = provider.getMicrosoftProfileName();
        String profileKey = provider.getMicrosoftProfileKey();
        String versionId = provider.getVersionId();

        Optional<String> existingKey = profiles.findProfileByVersionId(versionId);
        MsLauncherProfile profile;

        if (existingKey.isPresent()) {
            profile = profiles.getProfile(existingKey.get()).orElseThrow();
            if (!profileKey.equals(existingKey.get())) {
                profiles.removeProfile(existingKey.get());
                profiles.putProfile(profileKey, profile);
            }
        } else {
            profile = profiles.getProfile(profileKey).orElse(null);
        }

        if (profile == null) {
            profile = new MsLauncherProfile();
            profile.setCreated(Instant.now());
            profile.setIcon("Furnace");
            profile.setType("custom");
            profiles.putProfile(profileKey, profile);
        }

        profile.setName(profileName);
        profile.setLastVersionId(versionId);
        profile.setGameDir(instanceDir.toString());
        profile.setLastUsed(Instant.now());

        reconcileJvmArgs(profile);

        profiles.save(profilesPath);
    }

    private void reconcileJvmArgs(MsLauncherProfile profile) {
        String current = profile.getJavaArgs();
        String recommended = RECOMMENDED_JVM_ARGS;

        if (current == null || current.isBlank()) {
            profile.setJavaArgs(recommended);
            LOGGER.info("javaArgs was unset, set to recommended");
            return;
        }

        if (current.equals(recommended)) {
            LOGGER.fine("javaArgs matches recommended, no change");
            return;
        }

        boolean wasInstallerWritten = PREVIOUS_RECOMMENDED_JVM_ARGS.contains(current);
        if (wasInstallerWritten) {
            profile.setJavaArgs(recommended);
            LOGGER.info("javaArgs was installer-written (previous version), updated to recommended");
            return;
        }

        if (unattended.get()) {
            LOGGER.warning("javaArgs is custom, unattended mode - keeping existing");
            return;
        }

        if (confirmOverwrite.get()) {
            profile.setJavaArgs(recommended);
            LOGGER.info("User confirmed overwrite of custom javaArgs");
        } else {
            LOGGER.info("User declined overwrite of custom javaArgs, keeping existing");
        }
    }

    public void removeOtherManagedProfiles(MsLoaderProvider provider) throws IOException {
        MsLauncherProfiles profiles = MsLauncherProfiles.load(profilesPath);
        List<String> toRemove = new ArrayList<>();

        for (Map.Entry<String, MsLauncherProfile> entry : profiles.getProfiles().entrySet()) {
            String key = entry.getKey();
            MsLauncherProfile p = entry.getValue();
            if (key.equals(provider.getMicrosoftProfileKey())) {
                continue;
            }
            String versionId = p.getLastVersionId();
            if (versionId != null && isManagedLoaderVersionId(versionId)) {
                toRemove.add(key);
            }
        }

        for (String key : toRemove) {
            profiles.removeProfile(key);
            LOGGER.info("Removed managed profile for other loader: " + key);
        }

        if (!toRemove.isEmpty()) {
            profiles.save(profilesPath);
        }
    }

    private boolean isManagedLoaderVersionId(String versionId) {
        return versionId.startsWith("fabric-loader-") ||
               versionId.endsWith("-forge-") ||
               versionId.startsWith("neoforge-");
    }

    public Optional<String> findProfileKeyByVersionId(String versionId) throws IOException {
        MsLauncherProfiles profiles = MsLauncherProfiles.load(profilesPath);
        return profiles.findProfileByVersionId(versionId);
    }

    public Optional<Path> getProfileGameDir(String profileKey) throws IOException {
        MsLauncherProfiles profiles = MsLauncherProfiles.load(profilesPath);
        return profiles.getProfile(profileKey)
                .map(MsLauncherProfile::getGameDir)
                .filter(s -> !s.isBlank())
                .map(Paths::get)
                .or(() -> {
                    String appData = System.getenv("APPDATA");
                    if (appData != null) {
                        return Optional.of(Paths.get(appData).resolve(".minecraft"));
                    }
                    return Optional.empty();
                });
    }

    public interface MsLoaderProvider {
        String getMicrosoftKind();
        String getMicrosoftProfileKey();
        String getMicrosoftProfileName();
        String getVersionId();
        String getLoaderVersion();
        String getId();
        String getVersionIdKind();
    }
}