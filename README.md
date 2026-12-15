# Drifting Pulsar

Three carriers. Two drifting clocks. One incomplete map of Sector 07.

Program a sensor network from your editor and see the results in your browser. The simulation runs locally and streams changes to every open tab.

![The Mothership view with Carrier 02 synchronized and a partial signal](docs/mothership.png)

## Start playing

Start **Docker** in Linux container mode. That's the only runtime you need: Java 27 and Maven run inside Docker, not on your machine. Clone the repository and open a terminal in the clone.

**macOS / Linux**

```sh
./driftingpulsar connect
```

**Windows PowerShell**

```powershell
.\driftingpulsar.cmd connect
```

**Windows Command Prompt** (or any shell with the launcher on `PATH`)

```text
driftingpulsar connect
```

The [Mothership](http://driftingpulsar.localhost:4173/mothership) opens in your browser. If the name doesn't resolve, use [localhost](http://localhost:4173/mothership). Leave your terminal open.

At the **pulsar>** prompt, try:

```text
sync 2
scan 80
status
```

Carrier 02 turns violet and gains a checkmark. The signal is still partial. Use `sync 3` to stabilize it. Type `reset` to start over or `quit` to stop the server.

### First launch

The first launch needs internet access to fetch Docker images and Maven dependencies. Docker builds and caches the game locally. No Java, Maven, or Node installation is needed. Use a local Docker engine with BuildKit, not a remote Docker host.

After a successful build, set `DRIFTINGPULSAR_OFFLINE=1` to reuse the `driftingpulsar:local` image without rebuilding. Unset it after updating the checkout. If a terminal was closed without stopping the session, run `docker stop driftingpulsar-4173`.

### Use the command from any folder

A shell normally searches directories on PATH. The `./` above explicitly selects the launcher in your checkout. To make the shorter command available on macOS or Linux, run this once:

```sh
./driftingpulsar install
```

This optional command links to your checkout from `~/.local/bin` and asks before replacing an existing primary command or editing a shell profile. On Windows, add the checkout folder to your user `PATH` instead. Keep the checkout in place. Open a new terminal and run:

```sh
driftingpulsar connect
```

To undo the optional setup, remove the link `~/.local/bin/driftingpulsar` or remove the checkout from your Windows `PATH`.

## Write your first mission

Stop the previous session. From the repository root, run:

```sh
./driftingpulsar connect --watch
```

In PowerShell, use `.\driftingpulsar.cmd connect --watch`. Open `Carrier.java` in any editor. It's created only if missing and ignored by Git. Save it to correct the clock on Carrier 02. Change the carrier number to 3 and save again.

For a challenge, type `reset` at the prompt. Replace the correction line in `Carrier.java` and save:

```java
int correction = -before.offsetMs(carrier) / 2;
```

With `carrier` set to 2, the initial 120 ms offset should now be 60 ms. Can you close the gap using only relative adjustments, even for an odd or negative offset?

**Only run Java missions you trust.** `init`, `run`, `watch` and `connect --watch` mount the mission's folder at `/missions` in the container with write access. Allow Docker to share that folder if prompted. Plain `connect` never mounts your working folder or runs a mission. Old `.mjs` missions need to be rewritten in Java.

## Controls

| CLI command after `driftingpulsar` | Effect |
| --- | --- |
| `connect --no-open` | Start the server without opening a browser |
| `init` | Create the starter mission in the current folder |
| `run [file]` | Run a mission once against an active session |
| `watch [file]` | Run now and again on each save |
| `sync [2 or 3]` | Synchronize one carrier, or both when omitted |
| `scan 80` | Change fidelity, from 5 to 100 in steps of 5 |
| `status`, `reset` | Read or reset the in-memory simulation |
| `licenses` | Print project and runtime license notices |

The in-game terminal also supports `inspect 2`, `inspect unknown`, `help` and `clear`. Click a contact or drag the scan meter. The ground sweep respects reduced motion settings.

## Local API

Use any language to read `GET http://127.0.0.1:4173/api/state` or send JSON to `POST http://127.0.0.1:4173/api/command` with `Content-Type: application/json`. The current state contains offsets in milliseconds and scan fidelity.

```json
{"action":"adjust","carrier":2,"deltaMs":-120}
```

See [the Java client](src/main/java/io/github/szgergo/driftingpulsar/Pulsar.java) for every command. The browser listens at `/api/events` for server-sent events. Docker publishes the port only on host loopback. The server checks host and origin and accepts only simulation commands. Other local processes and containers on the same network can use this API. Avoid exposing it via port forwarding. Stopping the server clears the simulation.

## Development

Run `docker build -t driftingpulsar:local .` to build and test from scratch with Docker alone. See [CONTRIBUTING.md](CONTRIBUTING.md) for the Maven build and executable JAR. Project code is licensed under [MIT](LICENSE). Run `driftingpulsar licenses` for dependency and runtime notices.
