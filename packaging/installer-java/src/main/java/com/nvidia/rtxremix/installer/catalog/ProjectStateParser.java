package com.nvidia.rtxremix.installer.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ProjectStateParser {
    private static final Logger LOG = LoggerFactory.getLogger(ProjectStateParser.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    public static ProjectState parse(Path projectStatePath) throws IOException {
        if (!Files.exists(projectStatePath)) {
            throw new IllegalArgumentException("project-state.json not found at: " + projectStatePath);
        }
        LOG.info("Parsing project-state.json from: {}", projectStatePath);
        String content = Files.readString(projectStatePath);
        ProjectState state = MAPPER.readValue(content, ProjectState.class);
        validate(state);
        LOG.info("Parsed project state: schema={}, versions={}", state.schema(), state.versions().size());
        return state;
    }

    public static ProjectState parse(String jsonContent) throws IOException {
        ProjectState state = MAPPER.readValue(jsonContent, ProjectState.class);
        validate(state);
        return state;
    }

    private static void validate(ProjectState state) {
        if (state == null) throw new IllegalArgumentException("project-state is null");
        if (state.schema() == null || state.schema().isBlank())
            throw new IllegalArgumentException("missing 'schema'");
        if (state.versions() == null || state.versions().isEmpty())
            throw new IllegalArgumentException("missing 'versions'");
        for (var e : state.versions().entrySet()) {
            if (e.getValue() == null || e.getValue().loaders() == null)
                throw new IllegalArgumentException("version '" + e.getKey() + "' has no loaders");
        }
    }
}