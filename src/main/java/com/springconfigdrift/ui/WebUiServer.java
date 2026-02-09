package com.springconfigdrift.ui;

import com.springconfigdrift.core.DriftReporter;
import com.springconfigdrift.core.YamlConfigLoader;
import com.springconfigdrift.core.YamlFlattener;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.yaml.snakeyaml.Yaml;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Very small web UI for spring-config-drift.
 *
 * Serves a single HTML page that lets the user:
 * - Enter a local project path.
 * - Enter a relative config directory within that project.
 * - Enter profiles.
 * And then see the drift report in the browser.
 */
public final class WebUiServer {

    public static void main(String[] args) throws IOException {
        int port = 8085;
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/", new RootHandler());
        server.createContext("/run", new RunHandler());
        server.createContext("/run-upload", new RunUploadHandler());
        server.setExecutor(null);
        System.out.println("spring-config-drift web UI running at http://localhost:" + port + "/");
        server.start();
    }

    private static final class RootHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "Method Not Allowed");
                return;
            }
            String html = buildFormPage("", "", "dev,prod", "");
            sendHtml(exchange, 200, html);
        }
    }

    private static final class RunHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "Method Not Allowed");
                return;
            }
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> form = parseForm(body);

            String projectPath = form.getOrDefault("projectPath", "").trim();
            String configDir = form.getOrDefault("configDir", "").trim();
            String profilesText = form.getOrDefault("profiles", "").trim();

            StringBuilder result = new StringBuilder();

            if (profilesText.isEmpty()) {
                result.append("Please enter at least one profile.\n");
            } else {
                List<String> profiles = Arrays.stream(profilesText.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .collect(Collectors.toList());

                if (profiles.isEmpty()) {
                    result.append("No valid profiles found in input.\n");
                } else {
                    Path projectRoot = projectPath.isEmpty()
                            ? Path.of("").toAbsolutePath()
                            : Path.of(projectPath);

                    Path configRoot = configDir.isEmpty()
                            ? projectRoot
                            : projectRoot.resolve(configDir).normalize();

                    result.append("Project root: ").append(projectRoot).append('\n');
                    result.append("Config dir  : ").append(configRoot).append('\n');
                    result.append("Profiles    : ").append(String.join(", ", profiles)).append("\n\n");

                    try {
                        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                        PrintStream printStream = new PrintStream(buffer);

                        YamlConfigLoader loader = new YamlConfigLoader(configRoot);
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
                        String driftOutput = buffer.toString(StandardCharsets.UTF_8);
                        result.append(driftOutput);
                    } catch (Exception ex) {
                        result.append("Error while running drift check:\n");
                        result.append(ex.getMessage()).append('\n');
                    }
                }
            }

            String html = buildFormPage(projectPath, configDir, profilesText, result.toString());
            sendHtml(exchange, 200, html);
        }
    }

    private static final class RunUploadHandler implements HttpHandler {
        private static final Pattern BOUNDARY_PATTERN = Pattern.compile("boundary=(?:\"([^\"]+)\"|([^;\\s]+))");

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "Method Not Allowed");
                return;
            }
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType == null || !contentType.toLowerCase().startsWith("multipart/form-data")) {
                sendText(exchange, 400, "Expected multipart/form-data");
                return;
            }
            String boundary = extractBoundary(contentType);
            if (boundary == null) {
                sendText(exchange, 400, "Missing boundary");
                return;
            }
            byte[] body = exchange.getRequestBody().readAllBytes();
            Map<String, String> fileContentsByFilename = new LinkedHashMap<>();
            String profilesParam = null;

            String bodyStr = new String(body, StandardCharsets.UTF_8);
            String delimiter = "--" + boundary;
            String[] parts = bodyStr.split(Pattern.quote(delimiter));
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i].trim();
                if (part.isEmpty() || part.equals("--")) {
                    continue;
                }
                int headerEnd = part.indexOf("\r\n\r\n");
                if (headerEnd < 0) {
                    headerEnd = part.indexOf("\n\n");
                }
                if (headerEnd < 0) {
                    continue;
                }
                String headers = part.substring(0, headerEnd);
                String content = part.substring(headerEnd).replaceFirst("^[\\r\\n]+", "");
                content = content.replaceFirst("[\\r\\n]+--[\\r\\n]*$", "");
                String name = getHeaderParam(headers, "name");
                String filename = getHeaderParam(headers, "filename");
                if ("profiles".equals(name)) {
                    profilesParam = content.trim();
                } else if (filename != null && !filename.isEmpty()) {
                    String baseName = baseName(filename.trim());
                    if (!baseName.isEmpty()) {
                        fileContentsByFilename.put(baseName, content);
                    }
                }
            }

            StringBuilder result = new StringBuilder();
            if (profilesParam == null || profilesParam.isEmpty()) {
                result.append("Please enter profiles (and select a folder with application*.yml files).\n");
            } else {
                List<String> profiles = Arrays.stream(profilesParam.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .collect(Collectors.toList());
                if (profiles.isEmpty()) {
                    result.append("No valid profiles found.\n");
                } else {
                    try {
                        Yaml yaml = new Yaml();
                        YamlFlattener flattener = new YamlFlattener();
                        Map<String, Map<String, String>> flattenedByProfile = new HashMap<>();
                        List<String> profilesInOrder = new ArrayList<>();

                        String baseContent = fileContentsByFilename.get("application.yml");
                        if (baseContent != null && !baseContent.isBlank()) {
                            Object baseRaw = yaml.load(baseContent);
                            if (baseRaw instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> baseMap = (Map<String, Object>) baseRaw;
                                Map<String, String> flat = flattener.flatten(baseMap);
                                if (!flat.isEmpty()) {
                                    flattenedByProfile.put("base", flat);
                                    profilesInOrder.add("base");
                                }
                            }
                        }

                        for (String profile : profiles) {
                            String key = "application-" + profile + ".yml";
                            String content = fileContentsByFilename.get(key);
                            if (content == null) {
                                content = fileContentsByFilename.get("application-" + profile + ".yaml");
                            }
                            Map<String, String> flat = new LinkedHashMap<>();
                            if (content != null && !content.isBlank()) {
                                Object raw = yaml.load(content);
                                if (raw instanceof Map) {
                                    @SuppressWarnings("unchecked")
                                    Map<String, Object> map = (Map<String, Object>) raw;
                                    flat = flattener.flatten(map);
                                }
                            }
                            flattenedByProfile.put(profile, flat);
                            profilesInOrder.add(profile);
                        }

                        if (flattenedByProfile.values().stream().allMatch(Map::isEmpty)) {
                            result.append("No YAML configuration found in selected files. ");
                            result.append("Ensure the folder contains application.yml and/or application-{profile}.yml.\n");
                        } else {
                            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                            DriftReporter reporter = new DriftReporter(new PrintStream(buffer));
                            reporter.report(profilesInOrder, flattenedByProfile);
                            buffer.flush();
                            result.append(buffer.toString(StandardCharsets.UTF_8));
                        }
                    } catch (Exception ex) {
                        result.append("Error: ").append(ex.getMessage()).append("\n");
                    }
                }
            }

            String resultStr = result.toString();
            String json = "{\"result\": " + jsonEscape(resultStr) + "}";
            sendJson(exchange, 200, json);
        }

        private static String extractBoundary(String contentType) {
            Matcher m = BOUNDARY_PATTERN.matcher(contentType);
            return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)).trim() : null;
        }

        /** Use only the last path segment so "folder/application.yml" matches "application.yml". */
        private static String baseName(String filename) {
            if (filename == null) {
                return "";
            }
            int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
            return slash >= 0 ? filename.substring(slash + 1) : filename;
        }

        private static String getHeaderParam(String headers, String paramName) {
            String[] lines = headers.split("[\\r\\n]+");
            for (String line : lines) {
                if (line.toLowerCase().startsWith("content-disposition:")) {
                    Pattern p = Pattern.compile(paramName + "=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
                    Matcher m = p.matcher(line);
                    if (m.find()) {
                        return m.group(1);
                    }
                }
            }
            return null;
        }

        private static String jsonEscape(String s) {
            if (s == null) {
                return "\"\"";
            }
            StringBuilder sb = new StringBuilder(s.length() + 2);
            sb.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':
                        sb.append("\\\"");
                        break;
                    case '\\':
                        sb.append("\\\\");
                        break;
                    case '\n':
                        sb.append("\\n");
                        break;
                    case '\r':
                        sb.append("\\r");
                        break;
                    case '\t':
                        sb.append("\\t");
                        break;
                    default:
                        if (c < 32) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
            sb.append('"');
            return sb.toString();
        }
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> form = new LinkedHashMap<>();
        if (body == null || body.isEmpty()) {
            return form;
        }
        String[] pairs = body.split("&");
        for (String pair : pairs) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            String key = urlDecode(pair.substring(0, idx));
            String value = urlDecode(pair.substring(idx + 1));
            form.put(key, value);
        }
        return form;
    }

    private static String urlDecode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (Exception ex) {
            return value;
        }
    }

    private static String buildFormPage(String projectPath, String configDir, String profiles, String result) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n");
        html.append("<html><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>spring-config-drift</title>\n");
        html.append("<style>\n");
        html.append(":root { --bg: #0f1419; --card: #1a2332; --border: #2d3a4d; --text: #e6edf3; --muted: #8b949e; --accent: #58a6ff; --accent-hover: #79b8ff; --warn: #d29922; --missing: #f85149; --risk: #ff7b72; }\n");
        html.append("body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; margin: 0; padding: 24px; background: var(--bg); color: var(--text); min-height: 100vh; }\n");
        html.append("h1 { font-size: 1.5rem; font-weight: 600; margin: 0 0 24px 0; color: var(--text); }\n");
        html.append("h2 { font-size: 1.1rem; font-weight: 600; margin: 20px 0 12px 0; color: var(--muted); }\n");
        html.append(".card { background: var(--card); border: 1px solid var(--border); border-radius: 8px; padding: 20px; margin-bottom: 20px; }\n");
        html.append("label { display: block; margin-bottom: 6px; font-size: 0.9rem; color: var(--muted); }\n");
        html.append("input[type=text] { width: 100%; max-width: 520px; padding: 10px 12px; border: 1px solid var(--border); border-radius: 6px; background: var(--bg); color: var(--text); font-size: 0.95rem; box-sizing: border-box; }\n");
        html.append("input[type=text]:focus { outline: none; border-color: var(--accent); }\n");
        html.append("input[type=file] { font-size: 0.9rem; color: var(--muted); }\n");
        html.append(".btn { display: inline-block; padding: 10px 18px; border: none; border-radius: 6px; font-size: 0.95rem; font-weight: 500; cursor: pointer; text-decoration: none; }\n");
        html.append(".btn-primary { background: var(--accent); color: var(--bg); }\n");
        html.append(".btn-primary:hover { background: var(--accent-hover); }\n");
        html.append(".btn-secondary { background: var(--border); color: var(--text); }\n");
        html.append(".btn-secondary:hover { background: #3d4d66; }\n");
        html.append("#resultArea { width: 100%; height: 320px; margin-top: 8px; padding: 14px; border: 1px solid var(--border); border-radius: 6px; background: var(--bg); color: var(--text); font-family: ui-monospace, monospace; font-size: 0.85rem; white-space: pre; resize: vertical; box-sizing: border-box; }\n");
        html.append("#resultArea:focus { outline: none; border-color: var(--accent); }\n");
        html.append(".folder-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-top: 10px; }\n");
        html.append(".folder-label { font-size: 0.9rem; color: var(--muted); }\n");
        html.append("</style>\n");
        html.append("</head><body>\n");
        html.append("<h1>spring-config-drift</h1>\n");

        html.append("<div class=\"card\"><h2>By path (server-side)</h2>\n");
        html.append("<form method=\"post\" action=\"/run\" id=\"pathForm\">\n");
        html.append("<label>Local project path (directory containing the Spring project)</label>\n");
        html.append("<input type=\"text\" name=\"projectPath\" value=\"").append(escapeHtml(projectPath)).append("\" placeholder=\"/home/you/my-spring-app\" />\n");
        html.append("<label style=\"margin-top:14px\">Config directory (relative to project, e.g. src/main/resources or .)</label>\n");
        html.append("<input type=\"text\" name=\"configDir\" value=\"").append(escapeHtml(configDir)).append("\" placeholder=\"src/main/resources\" />\n");
        html.append("<label style=\"margin-top:14px\">Profiles (comma-separated)</label>\n");
        html.append("<input type=\"text\" name=\"profiles\" id=\"profilesInput\" value=\"").append(escapeHtml(profiles)).append("\" placeholder=\"dev,prod\" />\n");
        html.append("<p style=\"margin-top:16px\"><button type=\"submit\" class=\"btn btn-primary\">Run drift check</button></p>\n");
        html.append("</form></div>\n");

        html.append("<div class=\"card\"><h2>Select folder (browser)</h2>\n");
        html.append("<p class=\"folder-label\">Choose the folder that contains application.yml and application-{profile}.yml</p>\n");
        html.append("<div class=\"folder-row\">\n");
        html.append("<input type=\"file\" id=\"folderInput\" webkitdirectory directory multiple />\n");
        html.append("<button type=\"button\" class=\"btn btn-secondary\" id=\"runFolderBtn\">Run drift on selected folder</button>\n");
        html.append("<span class=\"folder-label\" id=\"folderStatus\"></span>\n");
        html.append("</div>\n");
        html.append("<p class=\"folder-label\" style=\"margin-top:10px\">Use the same &quot;Profiles&quot; value as above (e.g. dev,prod).</p>\n");
        html.append("</div>\n");

        html.append("<h2>Result</h2>\n");
        html.append("<textarea readonly id=\"resultArea\" placeholder=\"Run a check to see drift report…\">");
        if (result != null && !result.isEmpty()) {
            html.append(escapeHtml(result));
        }
        html.append("</textarea>\n");

        html.append("<script>\n");
        html.append("(function() {\n");
        html.append("  var folderInput = document.getElementById('folderInput');\n");
        html.append("  var runFolderBtn = document.getElementById('runFolderBtn');\n");
        html.append("  var profilesInput = document.getElementById('profilesInput');\n");
        html.append("  var resultArea = document.getElementById('resultArea');\n");
        html.append("  var folderStatus = document.getElementById('folderStatus');\n");
        html.append("  folderInput.addEventListener('change', function() {\n");
        html.append("    var n = this.files ? this.files.length : 0;\n");
        html.append("    folderStatus.textContent = n > 0 ? n + ' file(s) selected' : '';\n");
        html.append("  });\n");
        html.append("  runFolderBtn.addEventListener('click', function() {\n");
        html.append("    var files = folderInput.files;\n");
        html.append("    if (!files || files.length === 0) { resultArea.value = 'Please select a folder first.'; return; }\n");
        html.append("    var profiles = (profilesInput.value || 'dev,prod').trim();\n");
        html.append("    if (!profiles) { resultArea.value = 'Please enter profiles (e.g. dev,prod).'; return; }\n");
        html.append("    var form = new FormData();\n");
        html.append("    form.append('profiles', profiles);\n");
        html.append("    for (var i = 0; i < files.length; i++) {\n");
        html.append("      var f = files[i];\n");
        html.append("      if (/^application(\\.yml|\\.yaml|-[-a-zA-Z0-9_]+\\.(yml|yaml))$/i.test(f.name)) form.append('file', f);\n");
        html.append("    }\n");
        html.append("    resultArea.value = 'Running…';\n");
        html.append("    fetch('/run-upload', { method: 'POST', body: form })\n");
        html.append("      .then(function(r) { return r.json(); })\n");
        html.append("      .then(function(d) { resultArea.value = d.result != null ? d.result : 'No result'; })\n");
        html.append("      .catch(function(e) { resultArea.value = 'Error: ' + e.message; });\n");
        html.append("  });\n");
        html.append("})();\n");
        html.append("</script>\n");
        html.append("</body></html>\n");
        return html.toString();
    }

    private static String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (char c : input.toCharArray()) {
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&#39;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void sendText(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendHtml(HttpExchange exchange, int status, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}

