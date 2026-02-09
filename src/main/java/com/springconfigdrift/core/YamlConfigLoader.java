package com.springconfigdrift.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

import org.yaml.snakeyaml.Yaml;

/**
 * Loads YAML configuration files from the project root.
 * <p>
 * This class does not start any Spring context or resolve environment variables.
 */
public final class YamlConfigLoader {

    private final Yaml yaml;
    private final Path rootDirectory;

    public YamlConfigLoader(Path rootDirectory) {
        if (rootDirectory == null) {
            throw new IllegalArgumentException("rootDirectory must not be null");
        }
        this.rootDirectory = rootDirectory;
        this.yaml = new Yaml();
    }

    /**
     * Loads the base {@code application.yml} file if it exists.
     *
     * @return map representation of the YAML, or empty map if file is missing or empty
     */
    public Map<String, Object> loadBaseApplicationConfig() {
        Path file = rootDirectory.resolve("application.yml");
        return loadYamlFile(file);
    }

    /**
     * Loads a profile-specific {@code application-{profile}.yml} file if it exists.
     *
     * @param profile profile name such as {@code dev} or {@code prod}
     * @return map representation of the YAML, or empty map if file is missing or empty
     */
    public Map<String, Object> loadProfileApplicationConfig(String profile) {
        if (profile == null || profile.isBlank()) {
            throw new IllegalArgumentException("profile must not be null or blank");
        }
        String fileName = "application-" + profile + ".yml";
        Path file = rootDirectory.resolve(fileName);
        return loadYamlFile(file);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadYamlFile(Path file) {
        if (!Files.exists(file)) {
            return Collections.emptyMap();
        }
        try (InputStream in = Files.newInputStream(file)) {
            Object loaded = yaml.load(in);
            if (loaded == null) {
                return Collections.emptyMap();
            }
            if (loaded instanceof Map) {
                return (Map<String, Object>) loaded;
            }
            // YAML root is not a map; treat as empty for this tool.
            return Collections.emptyMap();
        } catch (IOException e) {
            // For MVP, treat I/O errors as empty config and let the caller continue.
            // TODO: Report file read errors separately to the user.
            return Collections.emptyMap();
        }
    }
}

