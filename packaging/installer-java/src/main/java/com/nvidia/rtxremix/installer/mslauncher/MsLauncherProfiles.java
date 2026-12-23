package com.nvidia.rtxremix.installer.mslauncher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MsLauncherProfiles {
    private static final Logger LOGGER = Logger.getLogger(MsLauncherProfiles.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    @JsonProperty("profiles")
    private Map<String, MsLauncherProfile> profiles = new HashMap<>();

    @JsonProperty("selectedProfile")
    private String selectedProfile;

    @JsonProperty("clientToken")
    private String clientToken;

    @JsonProperty("authUUID")
    private String authUUID;

    @JsonProperty("user")
    private Map<String, Object> user = new HashMap<>();

    public MsLauncherProfiles() {}

    public static Optional<Path> findLauncherProfilesPath() {
        String appData = System.getenv("APPDATA");
        if (appData == null) {
            return Optional.empty();
        }

        Path classic = Paths.get(appData).resolve(".minecraft").resolve("launcher_profiles.json");
        if (Files.exists(classic)) {
            return Optional.of(classic);
        }

        Path msStore = Paths.get(appData).resolve(".minecraft").resolve("launcher_profiles_microsoft_store.json");
        if (Files.exists(msStore)) {
            return Optional.of(msStore);
        }

        return Optional.of(classic);
    }

    public static MsLauncherProfiles load(Path path) throws IOException {
        if (!Files.exists(path)) {
            return new MsLauncherProfiles();
        }
        byte[] bytes = Files.readAllBytes(path);
        String content = new String(bytes, StandardCharsets.UTF_8);
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        return MAPPER.readValue(content, MsLauncherProfiles.class);
    }

    public void save(Path path) throws IOException {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        Path temp = Files.createTempFile(parent, "launcher_profiles", ".tmp");
        try {
            byte[] jsonBytes = MAPPER.writeValueAsBytes(this);
            Files.write(temp, jsonBytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Path backup = path.resolveSibling(path.getFileName() + ".bak");
            if (Files.exists(path)) {
                Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
    }

    public Map<String, MsLauncherProfile> getProfiles() { return profiles; }
    public void setProfiles(Map<String, MsLauncherProfile> profiles) { this.profiles = profiles; }

    public String getSelectedProfile() { return selectedProfile; }
    public void setSelectedProfile(String selectedProfile) { this.selectedProfile = selectedProfile; }

    public String getClientToken() { return clientToken; }
    public void setClientToken(String clientToken) { this.clientToken = clientToken; }

    public String getAuthUUID() { return authUUID; }
    public void setAuthUUID(String authUUID) { this.authUUID = authUUID; }

    public Map<String, Object> getUser() { return user; }
    public void setUser(Map<String, Object> user) { this.user = user; }

    public Optional<MsLauncherProfile> getProfile(String name) {
        return Optional.ofNullable(profiles.get(name));
    }

    public void putProfile(String name, MsLauncherProfile profile) {
        profiles.put(name, profile);
    }

    public boolean removeProfile(String name) {
        return profiles.remove(name) != null;
    }

    public Optional<String> findProfileByVersionId(String versionId) {
        for (Map.Entry<String, MsLauncherProfile> entry : profiles.entrySet()) {
            if (versionId.equals(entry.getValue().getLastVersionId())) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }
}