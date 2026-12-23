package com.nvidia.rtxremix.installer.mslauncher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MsLauncherProfile {
    @JsonProperty("name")
    private String name;

    @JsonProperty("lastVersionId")
    private String lastVersionId;

    @JsonProperty("javaArgs")
    private String javaArgs;

    @JsonProperty("gameDir")
    private String gameDir;

    @JsonProperty("icon")
    private String icon;

    @JsonProperty("type")
    private String type;

    @JsonProperty("created")
    private Instant created;

    @JsonProperty("lastUsed")
    private Instant lastUsed;

    public MsLauncherProfile() {}

    public MsLauncherProfile(String name, String lastVersionId, String javaArgs, String gameDir,
                             String icon, String type, Instant created, Instant lastUsed) {
        this.name = name;
        this.lastVersionId = lastVersionId;
        this.javaArgs = javaArgs;
        this.gameDir = gameDir;
        this.icon = icon;
        this.type = type;
        this.created = created;
        this.lastUsed = lastUsed;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getLastVersionId() { return lastVersionId; }
    public void setLastVersionId(String lastVersionId) { this.lastVersionId = lastVersionId; }

    public String getJavaArgs() { return javaArgs; }
    public void setJavaArgs(String javaArgs) { this.javaArgs = javaArgs; }

    public String getGameDir() { return gameDir; }
    public void setGameDir(String gameDir) { this.gameDir = gameDir; }

    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public Instant getCreated() { return created; }
    public void setCreated(Instant created) { this.created = created; }

    public Instant getLastUsed() { return lastUsed; }
    public void setLastUsed(Instant lastUsed) { this.lastUsed = lastUsed; }
}