package com.nvidia.rtxremix.installer.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LoaderData(
    @JsonProperty("displayName") String displayName,
    @JsonProperty("module") String module,
    @JsonProperty("provider") String provider,
    @JsonProperty("projectPath") String projectPath,
    @JsonProperty("supportTier") String supportTier,
    @JsonProperty("developmentArtifact") DevelopmentArtifact developmentArtifact,
    @JsonProperty("installedJar") String installedJar,
    @JsonProperty("builtinResourcePack") String builtinResourcePack,
    @JsonProperty("gradle") GradleConfig gradle,
    @JsonProperty("prism") PrismInfo prism,
    @JsonProperty("gradlePlugin") GradlePlugin gradlePlugin,
    @JsonProperty("mixinGradleVersion") String mixinGradleVersion,
    @JsonProperty("loader") LoaderRef loader,
    @JsonProperty("api") ApiRef api,
    @JsonProperty("metadataFile") String metadataFile,
    @JsonProperty("archiveBaseName") String archiveBaseName,
    @JsonProperty("packageSourceTask") String packageSourceTask,
    @JsonProperty("version") String version
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record DevelopmentArtifact(
    @JsonProperty("directory") String directory,
    @JsonProperty("pattern") String pattern
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record GradleConfig(
    @JsonProperty("build") String build,
    @JsonProperty("test") String test,
    @JsonProperty("package") String packageTask,
    @JsonProperty("prepare") List<String> prepare
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record PrismInfo(
    @JsonProperty("uid") String uid,
    @JsonProperty("name") String name,
    @JsonProperty("version") String version
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record GradlePlugin(
    @JsonProperty("id") String id,
    @JsonProperty("version") String version,
    @JsonProperty("repository") String repository
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record LoaderRef(
    @JsonProperty("coordinate") String coordinate,
    @JsonProperty("version") String version,
    @JsonProperty("versionRange") String versionRange
) {}

@JsonIgnoreProperties(ignoreUnknown = true)
record ApiRef(
    @JsonProperty("coordinate") String coordinate,
    @JsonProperty("version") String version,
    @JsonProperty("versionRange") String versionRange
) {}