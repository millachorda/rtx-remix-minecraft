package com.nvidia.rtxremix.installer.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProjectState(
    @JsonProperty("schema") String schema,
    @JsonProperty("defaultMinecraftVersion") String defaultMinecraftVersion,
    @JsonProperty("mod") ModInfo mod,
    @JsonProperty("versions") Map<String, VersionData> versions,
    @JsonProperty("prism") PrismConfig prism,
    @JsonProperty("common") CommonConfig common
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record ModInfo(
    @JsonProperty("id") String id,
    @JsonProperty("group") String group,
    @JsonProperty("version") String version,
    @JsonProperty("displayName") String displayName
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record PrismConfig(
    @JsonProperty("uid") String uid,
    @JsonProperty("version") String version,
    @JsonProperty("javaExecutable") String javaExecutable
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record CommonConfig(
    @JsonProperty("metadataFile") String metadataFile,
    @JsonProperty("manifestFile") String manifestFile,
    @JsonProperty("stageDir") String stageDir,
    @JsonProperty("bundlesDir") String bundlesDir
) {}