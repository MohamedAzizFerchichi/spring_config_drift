package com.springconfigdrift.ui;

import com.springconfigdrift.core.DriftReporter;
import com.springconfigdrift.core.YamlConfigLoader;
import com.springconfigdrift.core.YamlFlattener;

import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Minimal Swing UI to run spring-config-drift against a selected project/config directory.
 *
 * This UI is intentionally simple and uses the same core logic as the CLI:
 * it loads YAML from a directory, compares profiles, and shows textual results.
 */
public final class SwingUiLauncher {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(SwingUiLauncher::createAndShow);
    }

    private static void createAndShow() {
        JFrame frame = new JFrame("spring-config-drift");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JTextField configDirField = new JTextField(".", 25);
        JButton browseButton = new JButton("Browse...");

        JTextField profilesField = new JTextField("dev,prod", 15);

        JTextArea outputArea = new JTextArea(20, 80);
        outputArea.setEditable(false);

        JLabel statusLabel = new JLabel("Select a project and click Run.");

        JPanel topPanel = new JPanel(new BorderLayout());

        JPanel configPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        configPanel.add(new JLabel("Config directory:"));
        configPanel.add(configDirField);
        configPanel.add(browseButton);

        JPanel profilePanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        profilePanel.add(new JLabel("Profiles:"));
        profilePanel.add(profilesField);
        profilePanel.add(new JLabel("(comma-separated)"));

        topPanel.add(configPanel, BorderLayout.NORTH);
        topPanel.add(profilePanel, BorderLayout.SOUTH);

        JButton runButton = new JButton("Run");

        JPanel bottomPanel = new JPanel(new BorderLayout());
        bottomPanel.add(runButton, BorderLayout.WEST);
        bottomPanel.add(statusLabel, BorderLayout.CENTER);

        frame.getContentPane().setLayout(new BorderLayout());
        frame.getContentPane().add(topPanel, BorderLayout.NORTH);
        frame.getContentPane().add(new JScrollPane(outputArea), BorderLayout.CENTER);
        frame.getContentPane().add(bottomPanel, BorderLayout.SOUTH);

        browseButton.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            int result = chooser.showOpenDialog(frame);
            if (result == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
                configDirField.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });

        runButton.addActionListener(e -> {
            String configDirText = configDirField.getText().trim();
            String profilesText = profilesField.getText().trim();

            if (profilesText.isEmpty()) {
                statusLabel.setText("Please enter at least one profile.");
                return;
            }

            List<String> profiles = Arrays.stream(profilesText.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());

            if (profiles.isEmpty()) {
                statusLabel.setText("No valid profiles found in input.");
                return;
            }

            Path rootDir = configDirText.isEmpty()
                    ? Path.of("").toAbsolutePath()
                    : Path.of(configDirText);

            statusLabel.setText("Running...");
            outputArea.setText("");

            try {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                PrintStream printStream = new PrintStream(buffer);

                YamlConfigLoader loader = new YamlConfigLoader(rootDir);
                YamlFlattener flattener = new YamlFlattener();

                Map<String, Map<String, String>> flattenedByProfile = new HashMap<>();
                List<String> profilesInOrder = new ArrayList<>();

                Map<String, Object> baseRaw = loader.loadBaseApplicationConfig();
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
                    printStream.println("No YAML configuration files found for base or profiles: "
                            + String.join(", ", profilesInOrder));
                } else {
                    DriftReporter reporter = new DriftReporter(printStream);
                    reporter.report(profilesInOrder, flattenedByProfile);
                }

                printStream.flush();
                String output = buffer.toString(StandardCharsets.UTF_8);
                outputArea.setText(output);
                statusLabel.setText("Done.");
            } catch (Exception ex) {
                statusLabel.setText("Error while running drift check.");
                outputArea.setText("Error:\n" + ex.getMessage());
            }
        });

        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }
}

