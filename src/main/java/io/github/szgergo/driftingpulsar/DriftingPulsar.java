package io.github.szgergo.driftingpulsar;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.BindException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

import static java.nio.file.StandardOpenOption.CREATE_NEW;

public final class DriftingPulsar {
    private static final String VERSION = DriftingPulsar.class.getPackage().getImplementationVersion();
    private static final Path MISSION = Path.of("Carrier.java");
    private static final String STARTER = """
            package missions;

            import io.github.szgergo.driftingpulsar.Pulsar;

            // Run with driftingpulsar watch. Save this file to send another correction.
            public class Carrier {
                void main() throws Exception {
                    int carrier = 2;  // Try 3 next. Carrier 1 provides the reference clock.
                    var before = Pulsar.status();
                    int correction = -before.offsetMs(carrier);
                    var after = Pulsar.adjust(carrier, correction);
                    IO.println("Carrier " + carrier + " offset: " + after.offsetMs(carrier) + " ms");

                    // Pulsar.scan(80);
                    // Pulsar.sync(3);
                }
            }
            """;
    private static final String HELP = """
            Drifting Pulsar · Sector 07
              driftingpulsar connect             Start the simulation and open the browser
              driftingpulsar connect --watch     Create Carrier.java if missing and run it on save
              driftingpulsar connect --no-open   Start without opening a browser
              driftingpulsar init                Create the editable mission in this folder
              driftingpulsar run [file]          Run a trusted mission once
              driftingpulsar watch [file]        Run a trusted mission now and on save
              driftingpulsar status              Show carrier offsets and scan fidelity
              driftingpulsar sync [2|3]          Synchronize one or both sensor clocks
              driftingpulsar scan 80             Set scan fidelity (5 to 100 in steps of 5)
              driftingpulsar reset               Reset the active session
              driftingpulsar install             Make the command available on PATH
              driftingpulsar licenses            Print project and runtime license notices
            Only run or watch Java missions you trust. They can access the mounted folder.""";

    private static String display(Path file) {
        return System.getenv().getOrDefault("PULSAR_FOLDER", Path.of("").toAbsolutePath() + "/") + file;
    }

    private static void init() throws IOException {
        try {
            Files.writeString(MISSION, STARTER, CREATE_NEW);
            IO.println("Created " + display(MISSION));
        } catch (FileAlreadyExistsException e) {
            IO.println("Keeping existing " + display(MISSION));
        }
    }

    private static Path mission(String arg) {
        if (arg == null) return MISSION;
        if (!arg.endsWith(".java")) throw new IllegalArgumentException("Choose a .java mission.");
        return Path.of(arg);
    }

    private static Process launch(Path file, boolean interactive) throws IOException {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), file.toAbsolutePath().toString()).inheritIO();
        if (!interactive) builder.redirectInput(ProcessBuilder.Redirect.PIPE);
        var child = builder.start();
        if (!interactive) child.getOutputStream().close();
        return child;
    }

    private static BasicFileAttributes attributes(Path file) throws IOException {
        try {
            return Files.readAttributes(file, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            return null; // Editors may briefly remove the original during an atomic save.
        }
    }

    private static void watch(Path file, boolean queued) throws IOException, InterruptedException {
        var previous = attributes(file);
        Process child = null;
        IO.println("Watching " + display(file) + ". Save to run your code.");
        try {
            while (!Thread.interrupted()) {
                var current = attributes(file);
                if (current != null && current.isRegularFile() && (previous == null
                        || !current.lastModifiedTime().equals(previous.lastModifiedTime())
                        || !java.util.Objects.equals(current.fileKey(), previous.fileKey())
                        || current.size() != previous.size())) {
                    queued = true;
                }
                previous = current;
                if (queued && (child == null || !child.isAlive())) {
                    IO.println("Running " + file.getFileName());
                    child = launch(file, false);
                    queued = false;
                }
                Thread.sleep(300);
            }
        } finally {
            if (child != null && child.isAlive()) child.destroy();
        }
    }

    private static void watchStarter() {
        try {
            init();
            watch(MISSION, false);
        } catch (IOException e) {
            System.err.println("Mission watcher stopped: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void show(Pulsar.State state) {
        for (int carrier : List.of(2, 3)) {
            int ms = state.offsetMs(carrier);
            IO.println("Carrier 0" + carrier + "   " + (ms == 0 ? "SYNCHRONIZED" : ms + " ms offset"));
        }
        IO.println("Scan fidelity " + state.fidelity() + "%");
    }

    private static void command(String verb, String arg) throws IOException, InterruptedException {
        switch (verb) {
            case "status" -> show(Pulsar.status());
            case "sync" -> {
                if (arg == null) show(Pulsar.sync());
                else if (arg.matches("0?[23]")) show(Pulsar.sync(Integer.parseInt(arg)));
                else throw new IllegalArgumentException("Try sync 2, sync 3 or sync.");
            }
            case "scan" -> {
                if (arg == null || !arg.matches("[0-9]{1,3}"))
                    throw new IllegalArgumentException("Fidelity must be 5 to 100 in steps of 5.");
                show(Pulsar.scan(Integer.parseInt(arg)));
            }
            case "reset" -> show(Pulsar.reset());
            case "help" -> IO.println("sync 2 · sync 3 · status · scan 80 · reset · quit");
            default -> throw new IllegalArgumentException("Unknown command. Try help.");
        }
    }

    private static void terminal() throws IOException, InterruptedException {
        IO.println("Try sync 2, status, scan 80, reset or quit. Ctrl+C stops the session.");
        var input = new BufferedReader(new InputStreamReader(System.in));
        while (true) {
            IO.print("pulsar> ");
            System.out.flush();
            String line = input.readLine();
            if (line == null) return;
            String[] words = line.strip().toLowerCase(Locale.ROOT).split("\\s+");
            if (words[0].equals("quit") || words[0].equals("exit")) return;
            if (words[0].isEmpty()) continue;
            try {
                command(words[0], words.length > 1 ? words[1] : null);
            } catch (IOException | IllegalArgumentException e) {
                System.err.println(e.getMessage());
            }
        }
    }

    private static void connect(List<String> flags) throws IOException, InterruptedException {
        if (!List.of("--watch", "--no-open").containsAll(flags))
            throw new IllegalArgumentException("Usage: driftingpulsar connect [--watch] [--no-open]");
        try (var server = new GameServer()) {
            IO.println("Drifting Pulsar · " + GameServer.MOTHERSHIP);
            IO.println("Alternative address: " + GameServer.FALLBACK);
            Thread watcher = flags.contains("--watch") ? Thread.startVirtualThread(DriftingPulsar::watchStarter) : null;
            try {
                if (System.console() != null && System.console().isTerminal()) terminal();
                else {
                    IO.println("Ctrl+C stops the session.");
                    new CountDownLatch(1).await();
                }
            } finally {
                if (watcher != null) watcher.interrupt();
            }
        } catch (BindException e) {
            throw new IOException("Port 4173 is busy. Check for an existing server.", e);
        }
    }

    private static void licenses() throws IOException {
        try (var license = DriftingPulsar.class.getResourceAsStream("/LICENSE")) {
            if (license == null) throw new IOException("Missing project license.");
            license.transferTo(System.out);
        }
        IO.println("Google Gson (Apache License 2.0): https://www.apache.org/licenses/LICENSE-2.0");
        var gsonLicense = Path.of("/app/GSON-LICENSE");
        if (Files.exists(gsonLicense)) IO.println(Files.readString(gsonLicense));
        var legal = Path.of(System.getProperty("java.home"), "legal");
        IO.println("Eclipse Temurin OpenJDK · module notices: " + legal);
        IO.println(Files.readString(legal.resolve("java.base/LICENSE")));
    }

    public static void main(String[] args) {
        String verb = args.length == 0 ? "help" : args[0];
        String arg = args.length > 1 ? args[1] : null;
        try {
            switch (verb) {
                case "help", "--help", "-h" -> IO.println(HELP);
                case "--version" -> IO.println("Drifting Pulsar " + (VERSION == null ? "dev" : VERSION)
                        + " · Java " + Runtime.version());
                case "licenses" -> licenses();
                case "connect" -> connect(Arrays.asList(args).subList(1, args.length));
                case "init" -> init();
                case "run" -> System.exit(launch(mission(arg), true).waitFor());
                case "watch" -> {
                    if (arg == null) init();
                    Pulsar.status();
                    watch(mission(arg), true);
                }
                default -> command(verb, arg);
            }
        } catch (IOException | IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.exit(1);
        }
    }
}
