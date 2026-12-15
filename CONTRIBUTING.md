# Contributing to Drifting Pulsar

Small, focused pull requests are welcome. Describe what changed and how you tested it. For rendering changes, include a screenshot or a short clip and check both mobile and desktop widths.

## Local development

With a local Docker engine running Linux containers and BuildKit, run:

```sh
docker build -t driftingpulsar:local .
```

The build runs Maven `clean verify` with Temurin JDK 27. Tests run inside the build container without publishing a host port. Maven dependencies stay in Docker's build cache. The final image includes the JDK because `run` and `watch` launch Java source files. No host toolchain is required.

To export the executable JAR without installing Java or Maven:

```sh
docker build --target artifact --output type=local,dest=dist .
```

This writes `dist/driftingpulsar.jar`. Contributors already using JDK 27 and Maven 3.9 can also run `mvn clean verify` directly with port 4173 free. The result is `target/driftingpulsar.jar`. The JAR includes the browser page and client dependencies; it does not bundle a JVM. Use the checkout launchers to play.

## Project layout

- `src/main/java/io/github/szgergo/driftingpulsar/` contains `DriftingPulsar` (CLI and watcher), `GameServer` (simulation, HTTP API and event stream) and `Pulsar` (mission API).
- `src/main/resources/index.html` draws the scene and implements the browser terminal and controls.
- `src/test/java/io/github/szgergo/driftingpulsar/SessionTest.java` exercises the server, commands, event stream and Java missions.
- `driftingpulsar` and `driftingpulsar.cmd` launch Docker and open the host browser. The Windows launcher delegates to `scripts/launch.ps1`.

Restart `./driftingpulsar connect --watch` (PowerShell: `.\driftingpulsar.cmd connect --watch`) after changing application sources or HTML. Mission edits run on save without rebuilding the image. Keep personal missions and generated build artifacts out of commits.

Contributions are distributed under the project's MIT license.
