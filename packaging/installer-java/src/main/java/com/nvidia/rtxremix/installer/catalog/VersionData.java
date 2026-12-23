package com.nvidia.rtxremix.installer.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record VersionData(
    @JsonProperty("supportTier") String supportTier,
    @JsonProperty("defaultLoader") String defaultLoader,
    @JsonProperty("minecraft") MinecraftInfo minecraft,
    @JsonProperty("loaders") Map<String, LoaderData> loaders
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record MinecraftInfo(
    @JsonProperty("version") String version,
    @JsonProperty("module") String module,
    @JsonProperty("versionRange") String versionRange,
    @JsonProperty("javaTarget") int javaTarget,
    @JsonProperty("dataVersion") int dataVersion,
    @JsonProperty("hostGraphicsBackend") String hostGraphicsBackend
) {}