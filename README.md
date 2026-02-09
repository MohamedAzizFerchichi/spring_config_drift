# spring-config-drift

A small **Java CLI tool** that detects configuration drift between Spring Boot YAML profiles. It compares `application.yml` and `application-{profile}.yml` files and reports missing keys, value differences, and risky production settings (e.g. DEBUG logging in prod).

- **No Spring runtime** — reads YAML from disk only  
- **Java 17**, Maven, SnakeYAML  
- **CLI**, **Swing UI**, or **Web UI**

---

## Requirements

- **Java 17** (JDK for building, JRE for running)
- **Maven 3.6+** (for building from source)

---

## Installation

### From source (Maven)

```bash
git clone https://github.com/YOUR_USERNAME/spring-config-drift.git
cd spring-config-drift
mvn -DskipTests package
```

The runnable JAR is produced at:

`target/spring-config-drift-0.0.1-SNAPSHOT.jar`

### Docker

**Build the image:**

```bash
docker build -t spring-config-drift:latest .
```

**Optional: tag a version**

```bash
docker tag spring-config-drift:latest spring-config-drift:0.1.0
```

**Run the CLI** (mount the directory that contains your YAML config):

```bash
docker run --rm -v /path/to/your/spring-project:/project -w /project spring-config-drift:latest --profiles dev,prod
```

If your YAML files are under `src/main/resources`:

```bash
docker run --rm -v /path/to/your/spring-project:/project -w /project spring-config-drift:latest --profiles dev,prod --config-dir src/main/resources
```

**Run the Web UI** (browser at http://localhost:8085):

```bash
docker run --rm -p 8085:8085 spring-config-drift:latest java -cp /app/spring-config-drift.jar com.springconfigdrift.ui.WebUiServer
```

**Push to a registry** (after logging in):

```bash
docker tag spring-config-drift:latest your-registry/spring-config-drift:0.1.0
docker push your-registry/spring-config-drift:0.1.0
```

---

## Git and Docker: first-time setup and push

**1. Commit and tag (if not already done):**

```bash
git add .
git commit -m "Initial commit: spring-config-drift CLI, Web UI, Docker"
git tag -a v0.1.0 -m "Release v0.1.0"
```

**2. Push to Git** (replace with your remote and branch):

```bash
git remote add origin https://github.com/YOUR_USERNAME/spring-config-drift.git
git branch -M main
git push -u origin main
git push origin v0.1.0
```

**3. Build and push Docker image** (replace with your registry):

```bash
docker build -t spring-config-drift:0.1.0 .
docker tag spring-config-drift:0.1.0 your-registry/spring-config-drift:0.1.0
docker push your-registry/spring-config-drift:0.1.0
```

Use the same tag (e.g. `v0.1.0` / `0.1.0`) for both Git and Docker when releasing.

---

## Usage

### CLI

From a directory that contains `application.yml` and `application-{profile}.yml`:

```bash
java -jar target/spring-config-drift-0.0.1-SNAPSHOT.jar --profiles dev,prod
```

**Options:**

| Option          | Description |
|-----------------|-------------|
| `--profiles`     | Comma-separated profile names (e.g. `dev,prod`) |
| `--config-dir`  | Directory containing YAML files, relative to current directory (e.g. `src/main/resources` or `.`) |

**Examples:**

```bash
# YAML in current directory
java -jar spring-config-drift.jar --profiles dev,prod

# YAML under src/main/resources
java -jar spring-config-drift.jar --profiles dev,prod --config-dir src/main/resources

# Interactive mode (prompts for config dir and profiles)
java -jar spring-config-drift.jar
```

### Web UI

Start the server:

```bash
java -cp target/spring-config-drift-0.0.1-SNAPSHOT.jar com.springconfigdrift.ui.WebUiServer
```

Open **http://localhost:8085/** in your browser. You can:

- **By path:** Enter project path and config directory, then click **Run drift check**.
- **Select folder:** Use the folder picker to choose the directory that contains `application*.yml`, then click **Run drift on selected folder**.

Profiles (e.g. `dev,prod`) are shared between both options.

### Swing UI (desktop)

Requires a display (not headless):

```bash
java -cp target/spring-config-drift-0.0.1-SNAPSHOT.jar com.springconfigdrift.ui.SwingUiLauncher
```

---

## Output

The tool prints:

- **`[WARN] key`** — same key has different values across profiles (with per-profile values).
- **`[MISSING] key`** — key is present in some profiles but missing in others.
- **`[RISK] key = value in prod`** — e.g. `logging.level.root = DEBUG` in a production profile (`prod` / `production`).

Example:

```text
[WARN] server.port
  base  : 8080
  dev   : 8081
  prod  : 80

[MISSING] spring.datasource.password
  missing in: prod

[RISK] logging.level.root = DEBUG in prod
```

---

## Project layout

Only the main tool is in this repo; the sample project `test-spring-project/` is for local testing.

```text
spring-config-drift/
├── pom.xml
├── README.md
├── Dockerfile
├── .gitignore
├── .dockerignore
└── src/
    └── main/
        └── java/
            └── com/springconfigdrift/
                ├── cli/SpringConfigDriftCli.java
                ├── core/
                │   ├── DriftReporter.java
                │   ├── YamlConfigLoader.java
                │   └── YamlFlattener.java
                └── ui/
                    ├── SwingUiLauncher.java
                    └── WebUiServer.java
```

---

## Development

- **Build:** `mvn -DskipTests package`
- **Run CLI:** `java -jar target/spring-config-drift-0.0.1-SNAPSHOT.jar --profiles dev,prod`
- **Run Web UI:** `java -cp target/spring-config-drift-0.0.1-SNAPSHOT.jar com.springconfigdrift.ui.WebUiServer`
- **Tests:** `mvn test`

Conventions: see `.cursor/rules/java-cli-standards.mdc` for code style and architecture rules.

---

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for the full text.
