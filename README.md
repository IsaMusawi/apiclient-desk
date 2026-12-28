# APIClient Desktop

A lightweight, offline-first, cross-platform desktop **API Client & Stress Tester** with no cloud sync, user accounts, or team collaboration overhead. Built with **Java 21 LTS (Eclipse Temurin)**, **Swing + FlatLaf**, **Apache HttpClient 5**, and **Virtual Threads**.

---

## Key Features

* **HTTP Request Builder**
  * Supports `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, and `OPTIONS`.
  * Editors for Query Params, Headers, Auth, and Body (`None`, `JSON`, `XML`, `Text`, `x-www-form-urlencoded`).
  * Response Viewer with syntax highlighting (`RSyntaxTextArea`), pretty/raw toggle, header inspection, HTTP status, elapsed time (ms), and payload size metrics.
  * Non-blocking asynchronous execution with instant **Cancel** support (`Esc`).
* **Productivity & Local Workspace Management**
  * **Multi-Tab Workspace** with dirty-state indicators and save/discard prompts.
  * **Collections & Nested Folders** stored as Git-friendly JSON files with atomic writes via Jackson.
  * **Global & Custom Environments** with `{{variable}}` substitution and autocomplete popup.
  * **Local Request History** backed by **SQLite** (`history.db`, WAL mode, up to 500 recent rows) with live search filtering.
  * **Auth & Credential Security**: Separates non-secret metadata (`auth-meta.json`) from secrets (API Key, Basic Auth, Bearer Token, OAuth) stored in **OS SecretStore** (Windows Credential Manager / macOS Keychain / Linux Secret Service with memory-only fallback).
  * **Import & Export**: `cURL` commands and JSON collections (native format and Postman v2.1 subset).
  * **Dark / Light Theme** switching powered by FlatLaf, plus workspace state persistence (`workspace-state.json`) and Settings dialog (`app-settings.json` for timeouts, SSL/TLS, redirects, and proxy).
  * **Request Chaining & Automation**: Assertions, variable extractors (`BODY_JSON`, `HEADER`, `REGEX` with `SESSION_OVERRIDE` / `ENV` scopes), **Chain Runner**, and in-app **Help** guide (`help/chaining-login.html`).
* **Stress & Load Testing Dashboard**
  * High-concurrency orchestration via **Java 21 Virtual Threads**.
  * Configurable Virtual Users, duration or total requests, *Fixed* and *Ramp-Up* profiles, and RPS rate limiting.
  * Latency metrics (`min/avg/max/p50/p95/p99`) via **HdrHistogram**, live RPS, error rate, and HTTP status code distribution.
  * Safety guardrails (VU/RPS caps, explicit authorization confirmation for non-localhost targets, instant **Emergency Stop / Kill-Switch**) and **Report Sanitizer** to mask sensitive headers (`Authorization`, `Cookie`, API Key) on CSV/JSON export.

---

## Portable Distribution Layout

Builds produce a single portable `.zip` archive containing a **custom minimal JRE** built with `jlink`, so end users do not need a pre-installed Java runtime:

```text
apiclient-0.1.0-<platform>/
├── app.jar                   # Fat/Uber JAR
├── run.bat                   # Windows launcher (CRLF, no CMD window)
├── run.sh                    # Linux/macOS launcher (LF, chmod 0755)
├── LICENSE                   # Application license
├── THIRD_PARTY_NOTICES.txt   # Third-party & Temurin notices
└── jre/                      # Custom minimal JRE from jlink
    ├── bin/
    ├── conf/
    └── lib/
```

---

## Running the Application

### Windows (Portable Archive)
1. Extract `apiclient-0.1.0-win-x64.zip` to any directory.
2. Keep `run.bat`, `app.jar`, and the `jre\` folder side by side in the same directory.
3. Double-click `run.bat`.

### From Project Root (Debug / Terminal Mode)
```bat
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="
target\jre\bin\java.exe -Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8 -jar target\app.jar
```

### Linux / macOS
```sh
chmod +x run.sh
./run.sh
```

---

## Keyboard Shortcuts

| Shortcut | Action |
| :--- | :--- |
| `Ctrl+T` / `Ctrl+N` | Open a new request tab |
| `Ctrl+S` | Save active request |
| `Ctrl+Shift+S` | Save active request as |
| `Ctrl+W` | Close active tab |
| `Ctrl+Enter` | Send HTTP request |
| `Esc` | Cancel in-flight request |
| `Ctrl+I` | Import from `cURL` |
| `Ctrl+E` | Export to `cURL` |

---

## Local Data Storage

By default, workspace data is stored outside `app.jar` (so rebuilding or replacing the JAR does not wipe user collections):

* **Windows:** `%USERPROFILE%\.apiclient\`
* **Linux / macOS:** `~/.apiclient/`

Typical contents:

* `collections/` — Collections, folders, and requests (JSON)
* `environments/` — Custom environment profiles (JSON)
* `global-env.json` — Global variables
* `auth-meta.json` — Non-secret authentication metadata
* `workspace-state.json` — Window bounds, open tabs, active environment, and theme state
* `app-settings.json` — Default timeouts, SSL/TLS, redirect, and proxy settings
* `history.db` — SQLite request history database

---

## Building from Source

### Prerequisites
* **JDK 21 LTS** (Eclipse Temurin 21+ with `jlink`)
* **Apache Maven 3.9+**

### Build Command
```bat
mvn clean package
```

On Windows, run `build.bat` from the project root to isolate `JAVA_HOME`, `MAVEN_HOME`, `PATH`, and clear `JAVA_TOOL_OPTIONS` / `_JAVA_OPTIONS` for the build session.

Maven build pipeline:
1. `validate` (`maven-enforcer-plugin`) — Validates JDK 21+ and Maven 3.9+.
2. `prepare-package` (`maven-clean-plugin`) — Removes stale `target/jre` before packaging.
3. `package` #1 (`maven-shade-plugin`) — Builds `target/app.jar` (Fat JAR).
4. `package` #2 (`exec-maven-plugin` → `jlink`) — Builds custom minimal `target/jre` (including `java.base`, `java.desktop`, `java.sql`, `jdk.crypto.ec`, `jdk.net`, etc.).
5. `package` #3 (`maven-assembly-plugin`) — Packages `app.jar`, `jre/`, `scripts/run.bat`, and `scripts/run.sh` into `target/apiclient-0.1.0-<platform>.zip`.

---

## License

Eclipse Temurin 21 is distributed under the **GNU General Public License v2 with Classpath Exception (GPLv2+CPE)**. The Classpath Exception allows bundling the custom runtime via `jlink` without applying GPL copyleft obligations to the application itself. See `LICENSE` and `THIRD_PARTY_NOTICES.txt` for details.
````[cite: 1, 2, 3, 6, 7, 9]