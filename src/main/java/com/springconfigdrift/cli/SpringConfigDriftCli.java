package com.springconfigdrift.cli;

import com.springconfigdrift.core.DriftReporter;
import com.springconfigdrift.core.YamlConfigLoader;
import com.springconfigdrift.core.YamlFlattener;

import java.nio.file.Path;
import java.util.Scanner;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * CLI entry point for the spring-config-drift tool.
 */
public final class SpringConfigDriftCli {

    public static void main(String[] args) {
        SpringConfigDriftCli cli = new SpringConfigDriftCli();
        int exitCode;
        if (args == null || args.length == 0) {
            exitCode = cli.runInteractive();
        } else {
            exitCode = cli.run(args);
        }
        System.exit(exitCode);
    }

    int run(String[] args) {
        List<String> profiles = parseProfiles(args);
        if (profiles.isEmpty()) {
            printUsage();
            return 1;
        }

        Path rootDir = resolveConfigRoot(args);
        YamlConfigLoader loader = new YamlConfigLoader(rootDir);
        YamlFlattener flattener = new YamlFlattener();

        Map<String, Map<String, String>> flattenedByProfile = new HashMap<>();

        // Always include base application.yml as a separate "profile" if present.
        Map<String, Object> baseRaw = loader.loadBaseApplicationConfig();
        List<String> profilesInOrder = new ArrayList<>();
        if (!baseRaw.isEmpty()) {
            Map<String, String> baseFlattened = flattener.flatten(baseRaw);
            flattenedByProfile.put("base", baseFlattened);
            profilesInOrder.add("base");
        }

        for (String profile : profiles) {
            Map<String, Object> raw = loader.loadProfileApplicationConfig(profile);
            Map<String, String> flattened = flattener.flatten(raw);
            flattenedByProfile.put(profile, flattened);
            profilesInOrder.add(profile);
        }

        if (flattenedByProfile.values().stream().allMatch(Map::isEmpty)) {
            System.out.println("No YAML configuration files found for base or profiles: "
                    + String.join(", ", profilesInOrder));
            return 0;
        }

        DriftReporter reporter = new DriftReporter(System.out);
        reporter.report(profilesInOrder, flattenedByProfile);

        return 0;
    }

    /**
     * Simple interactive text UI for selecting a config directory and profiles.
     */
    int runInteractive() {
        Scanner scanner = new Scanner(System.in);

        System.out.println("spring-config-drift interactive mode");
        System.out.println("-----------------------------------");
        System.out.println("Select configuration directory containing application*.yml:");
        System.out.println("  1) Current directory (.)");
        System.out.println("  2) src/main/resources");
        System.out.println("  3) src/test/resources");
        System.out.println("  4) samples/");
        System.out.println("  5) Custom path");
        System.out.print("Enter choice [1-5, default 1]: ");

        String choiceLine = scanner.nextLine().trim();
        if (choiceLine.isEmpty()) {
            choiceLine = "1";
        }

        String configDir = ".";
        switch (choiceLine) {
            case "1":
                configDir = ".";
                break;
            case "2":
                configDir = "src/main/resources";
                break;
            case "3":
                configDir = "src/test/resources";
                break;
            case "4":
                configDir = "samples";
                break;
            case "5":
                System.out.print("Enter custom config directory path: ");
                String custom = scanner.nextLine().trim();
                if (!custom.isEmpty()) {
                    configDir = custom;
                }
                break;
            default:
                System.out.println("Unknown choice, using current directory (.)");
                configDir = ".";
                break;
        }

        System.out.print("Enter profiles (comma-separated, default dev,prod): ");
        String profilesInput = scanner.nextLine().trim();
        if (profilesInput.isEmpty()) {
            profilesInput = "dev,prod";
        }

        List<String> argList = new ArrayList<>();
        argList.add("--profiles");
        argList.add(profilesInput);

        if (!".".equals(configDir)) {
            argList.add("--config-dir");
            argList.add(configDir);
        }

        System.out.println();
        System.out.println("Running with:");
        System.out.println("  config-dir: " + configDir);
        System.out.println("  profiles  : " + profilesInput);
        System.out.println();

        return run(argList.toArray(new String[0]));
    }

    private List<String> parseProfiles(String[] args) {
        if (args == null || args.length == 0) {
            return List.of();
        }
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--profiles".equals(arg) && i + 1 < args.length) {
                String raw = args[i + 1];
                return Arrays.stream(raw.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .collect(Collectors.toList());
            }
        }
        return List.of();
    }

    private Path resolveConfigRoot(String[] args) {
        Optional<String> configDir = parseConfigDir(args);
        Path base = Path.of("").toAbsolutePath();
        if (configDir.isEmpty()) {
            return base;
        }
        String dir = configDir.get();
        Path resolved = base.resolve(dir).normalize();
        return resolved;
    }

    private Optional<String> parseConfigDir(String[] args) {
        if (args == null || args.length == 0) {
            return Optional.empty();
        }
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--config-dir".equals(arg) && i + 1 < args.length) {
                String value = args[i + 1].trim();
                if (!value.isEmpty()) {
                    return Optional.of(value);
                }
            }
        }
        return Optional.empty();
    }

    private void printUsage() {
        System.out.println("spring-config-drift - Detect configuration drift between Spring Boot YAML profiles");
        System.out.println();
        System.out.println("Usage:");
        System.out.println("  java -jar spring-config-drift.jar --profiles dev,prod [--config-dir path]");
        System.out.println();
        System.out.println("The tool expects files named application.yml and application-{profile}.yml");
        System.out.println("in the configuration directory (current directory by default).");
        System.out.println("Examples:");
        System.out.println("  # Project with YAML files in project root");
        System.out.println("  java -jar spring-config-drift.jar --profiles dev,prod");
        System.out.println();
        System.out.println("  # Project with YAML files under src/main/resources/");
        System.out.println("  java -jar spring-config-drift.jar --profiles dev,prod --config-dir src/main/resources");
        System.out.println();
        System.out.println("  # Sample configs under samples/configs/");
        System.out.println("  java -jar spring-config-drift.jar --profiles dev,prod --config-dir samples/configs");
        System.out.println("It compares keys and values across the given profiles and reports:");
        System.out.println("  - missing keys in a profile");
        System.out.println("  - different values between profiles");
        System.out.println("  - risky DEBUG/TRACE logging levels in production profiles (prod/production)");
    }
}

