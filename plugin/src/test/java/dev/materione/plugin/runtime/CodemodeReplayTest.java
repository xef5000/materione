package dev.materione.plugin.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.materione.core.document.LosslessYaml;
import dev.materione.core.storage.StorageService;
import dev.materione.testing.golden.GoldenFiles;
import dev.materione.web.protocol.Wire;
import dev.materione.web.rpc.RpcDispatcher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The SDK core's staged operation lists, replayed against the real server (codemode.md section 3.9, issue 339).
 * Each golden under {@code fixtures/golden/codemode/ops/} is what the TypeScript core staged for a corpus program;
 * this test sends its {@code operations} through the real {@code authoring.transaction} op with {@code dryRun=true}
 * over the real registries and the fixture packs (plus the assets the program's world file lists), and pins the
 * outcome: whether the list was accepted, which validation stages ran, the diagnostics and the documents. The same
 * fixtures test both sides: a change to the core that the server refuses, or to the server that refuses a list
 * the core stages, fails here. Regenerate with {@code -Dmaterione.golden.regen=true}; a list the dry run refuses stays
 * in the corpus with its diagnostic pinned, and its {@code <task>.expect.json} says why under {@code replay.note}.
 */
class CodemodeReplayTest {

    /** A 1x1 PNG: enough for an asset the server only has to find. */
    private static final String PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

    @TempDir
    Path temp;

    @AfterEach
    void close() {
        EditorDemoSnapshotTest.closeAll();
    }

    @Test
    void everyGoldenListReplaysAgainstTheRealServerWithItsPinnedOutcome() throws IOException {
        Path codemode = GoldenFiles.fixturesRoot().resolve("golden").resolve("codemode");
        Path opsDir = codemode.resolve("ops");
        Path replayDir = codemode.resolve("replay");
        Path corpus = GoldenFiles.fixturesRoot().resolve("codemode").resolve("corpus");
        List<Path> goldens;
        try (Stream<Path> list = Files.list(opsDir)) {
            goldens = list.filter(file -> file.toString().endsWith(".json")).sorted().toList();
        }
        assertThat(goldens).as("the core's goldens").isNotEmpty();
        List<String> pinned = new ArrayList<>();
        List<String> unexplained = new ArrayList<>();
        for (Path golden : goldens) {
            String stem = golden.getFileName().toString().replaceFirst("\\.json$", "");
            JsonObject recorded =
                    JsonParser.parseString(Files.readString(golden, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject report = transaction(server(recorded.get("pack").getAsString(), corpus.resolve(stem + ".world.json")),
                    recorded.get("pack").getAsString(), recorded.getAsJsonArray("operations"), true);
            String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                    .toJson(outcome(stem, report)) + "\n";
            Path target = replayDir.resolve(stem + ".json");
            if (GoldenFiles.regenEnabled()) {
                Files.createDirectories(replayDir);
                Files.writeString(target, json, StandardCharsets.UTF_8);
            }
            assertThat(target).as("missing " + target + ": regenerate with -Dmaterione.golden.regen=true").exists();
            assertThat(json).as(stem).isEqualTo(Files.readString(target, StandardCharsets.UTF_8));
            pinned.add(stem);

            // a list the server refuses, or reports a problem on, is allowed only with a note naming the work that flips it
            boolean accepted = report.get("accepted").getAsBoolean();
            boolean problem = !accepted;
            for (JsonElement entry : report.getAsJsonArray("diagnostics")) {
                problem |= !"warning".equals(entry.getAsJsonObject().get("severity").getAsString());
            }
            JsonObject expect = JsonParser.parseString(
                    Files.readString(corpus.resolve(stem + ".expect.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            if (problem && !(expect.has("replay") && expect.getAsJsonObject("replay").has("note"))) {
                unexplained.add(stem);
            }
        }
        assertThat(unexplained)
                .as("refused or problem lists need a replay.note in their expect.json naming what flips them")
                .isEmpty();
        // a replay with no golden is a stale pin
        try (Stream<Path> list = Files.list(replayDir)) {
            assertThat(list.map(file -> file.getFileName().toString().replaceFirst("\\.json$", "")).sorted().toList())
                    .isEqualTo(pinned.stream().sorted().toList());
        }
    }

    /**
     * A create holds what the program wrote and nothing else (#506): every rule document a corpus program creates holds
     * exactly the rules its list adds, without the editor's starter rule, and every command it creates runs exactly the
     * steps it set. Each list is applied for real on a fresh server and the written file is read back.
     */
    @Test
    void aRuleOrCommandAProgramCreatesHoldsOnlyWhatTheProgramWrote() throws IOException {
        Path codemode = GoldenFiles.fixturesRoot().resolve("golden").resolve("codemode");
        Path corpus = GoldenFiles.fixturesRoot().resolve("codemode").resolve("corpus");
        List<Path> goldens;
        try (Stream<Path> list = Files.list(codemode.resolve("ops"))) {
            goldens = list.filter(file -> file.toString().endsWith(".json")).sorted().toList();
        }
        int checked = 0;
        for (Path golden : goldens) {
            String stem = golden.getFileName().toString().replaceFirst("\\.json$", "");
            JsonObject recorded =
                    JsonParser.parseString(Files.readString(golden, StandardCharsets.UTF_8)).getAsJsonObject();
            String pack = recorded.get("pack").getAsString();
            JsonArray operations = recorded.getAsJsonArray("operations");
            // what each created rule or command document should hold: its path, its id, and the rule count or do steps
            Map<String, String> ids = new LinkedHashMap<>();
            Map<String, Integer> rules = new LinkedHashMap<>();
            Map<String, Integer> steps = new LinkedHashMap<>();
            for (JsonElement entry : operations) {
                JsonObject op = entry.getAsJsonObject();
                if (!"create".equals(op.get("kind").getAsString())) {
                    continue;
                }
                String type = op.get("type").getAsString();
                if (!type.equals("rules") && !type.equals("commands")) {
                    continue;
                }
                String id = op.get("id").getAsString();
                String folder = op.has("folder") && !op.get("folder").isJsonNull() ? op.get("folder").getAsString() + "/" : "";
                String path = type + "/" + folder + id + ".yml";
                ids.put(path, id);
                int set = 0;
                for (JsonElement edit : op.has("edits") ? op.getAsJsonArray("edits") : new JsonArray()) {
                    JsonArray field = edit.getAsJsonObject().getAsJsonArray("field");
                    String last = field.get(field.size() - 1).getAsString();
                    if (last.equals(type.equals("rules") ? "behavior" : "do")) {
                        set = edit.getAsJsonObject().getAsJsonArray("value").size();
                    }
                }
                (type.equals("rules") ? rules : steps).put(path, set);
            }
            if (ids.isEmpty()) {
                continue;
            }
            for (JsonElement entry : operations) {
                JsonObject op = entry.getAsJsonObject();
                if ("logicEdit".equals(op.get("kind").getAsString()) && rules.containsKey(op.get("path").getAsString())) {
                    for (JsonElement edit : op.getAsJsonArray("edits")) {
                        if ("addRule".equals(edit.getAsJsonObject().get("op").getAsString())) {
                            rules.merge(op.get("path").getAsString(), 1, Integer::sum);
                        }
                    }
                }
            }
            Server server = server(pack, corpus.resolve(stem + ".world.json"));
            JsonObject report = transaction(server, pack, operations, false);
            if (!report.get("applied").getAsBoolean()) {
                continue; // a list the server refuses writes nothing; its outcome is pinned by the replay above
            }
            for (var created : ids.entrySet()) {
                Path file = server.packs().resolve(pack).resolve(created.getKey());
                assertThat(file).as(stem + " wrote " + created.getKey()).exists();
                Object resource = LosslessYaml.parse(Files.readString(file, StandardCharsets.UTF_8)).data()
                        .get(created.getValue());
                assertThat(resource).as(stem + ": " + created.getKey()).isInstanceOf(Map.class);
                Map<?, ?> fields = (Map<?, ?>) resource;
                if (rules.containsKey(created.getKey())) {
                    Object behavior = fields.get("behavior");
                    int count = behavior instanceof List<?> list ? list.size() : 0;
                    assertThat(count).as(stem + ": the rules in " + created.getKey()).isEqualTo(rules.get(created.getKey()));
                } else {
                    Object flow = fields.get("do");
                    int count = flow instanceof List<?> list ? list.size() : 0;
                    assertThat(count).as(stem + ": the steps of " + created.getKey()).isEqualTo(steps.get(created.getKey()));
                }
                checked++;
            }
        }
        assertThat(checked).as("rule and command documents the corpus creates and applies").isPositive();
    }

    /** A fresh server's ops and its content packs directory. */
    private record Server(RpcDispatcher dispatcher, Path packs) {}

    /** A fresh server: the sample and world packs, the golden's own pack if it is not one of them, the world file's files and assets. */
    private Server server(String pack, Path worldFile) throws IOException {
        Path root = Files.createTempDirectory(temp, "server");
        StorageService.StorageState storage = new StorageService().init(root);
        for (String fixturePack : EditorDemoSnapshotTest.PACKS) {
            EditorDemoSnapshotTest.copyTree(GoldenFiles.fixturesRoot().resolve("packs").resolve(fixturePack),
                    storage.contentPacksDir().resolve(fixturePack));
        }
        JsonObject world = Files.exists(worldFile)
                ? JsonParser.parseString(Files.readString(worldFile, StandardCharsets.UTF_8)).getAsJsonObject()
                : null;
        if (world != null && world.has("files")) {
            JsonObject files = world.getAsJsonObject("files");
            for (String rel : files.keySet()) {
                Path target = storage.contentPacksDir().resolve(rel).normalize();
                if (!target.startsWith(storage.contentPacksDir())) {
                    throw new IllegalArgumentException("world file escapes content packs dir: " + rel);
                }
                Files.createDirectories(target.getParent());
                Files.writeString(target, files.get(rel).getAsString(), StandardCharsets.UTF_8);
            }
            if (!EditorDemoSnapshotTest.PACKS.contains(pack)) {
                Path packDir = storage.contentPacksDir().resolve(pack);
                Path packYml = packDir.resolve("pack.yml");
                if (Files.exists(packDir) && !Files.exists(packYml)) {
                    Files.writeString(packYml, "id: " + pack + "\n", StandardCharsets.UTF_8);
                }
            }
        }
        RpcDispatcher dispatcher = EditorDemoSnapshotTest.realOps(root, storage, true);
        if (!EditorDemoSnapshotTest.PACKS.contains(pack)
                && !Files.exists(storage.contentPacksDir().resolve(pack))) {
            call(dispatcher, "edit.createPack", object("pack", pack));
        }
        if (world != null) {
            JsonObject assets = world.has("assets") ? world.getAsJsonObject("assets") : new JsonObject();
            for (String assetPack : assets.keySet()) {
                for (JsonElement path : assets.getAsJsonArray(assetPack)) {
                    JsonObject put = object("pack", assetPack);
                    put.addProperty("path", path.getAsString());
                    put.addProperty("data", path.getAsString().endsWith(".json")
                            ? Base64.getEncoder().encodeToString("{}".getBytes(StandardCharsets.UTF_8)) : PNG);
                    call(dispatcher, "assets.put", put);
                }
            }
        }
        return new Server(dispatcher, storage.contentPacksDir());
    }

    /** The operations through the real {@code authoring.transaction} op, as a dry run or applied. */
    private static JsonObject transaction(Server server, String pack, JsonArray operations, boolean dryRun) {
        JsonObject request = object("pack", pack);
        request.addProperty("dryRun", dryRun);
        request.add("operations", operations);
        return call(server.dispatcher(), "authoring.transaction", request);
    }

    private static JsonObject call(RpcDispatcher dispatcher, String op, JsonObject payload) {
        Wire.Response response = dispatcher.dispatch(new Wire.Request(op, "replay", payload));
        assertThat(response.ok()).as(op + ": " + response.error()).isTrue();
        return response.data().getAsJsonObject();
    }

    private static JsonObject object(String key, String value) {
        JsonObject object = new JsonObject();
        object.addProperty(key, value);
        return object;
    }

    /** What is pinned: acceptance, the stages that ran, the diagnostics, and the documents the dry run would write. */
    private static JsonObject outcome(String stem, JsonObject report) {
        JsonObject out = new JsonObject();
        out.addProperty("golden", stem);
        out.addProperty("accepted", report.get("accepted").getAsBoolean());
        out.addProperty("applied", report.get("applied").getAsBoolean());
        JsonArray stages = new JsonArray();
        for (JsonElement entry : report.getAsJsonArray("stages")) {
            JsonObject stage = new JsonObject();
            stage.add("id", entry.getAsJsonObject().get("id"));
            stage.add("ran", entry.getAsJsonObject().get("ran"));
            stages.add(stage);
        }
        out.add("stages", stages);
        JsonArray diagnostics = new JsonArray();
        for (JsonElement entry : report.getAsJsonArray("diagnostics")) {
            JsonObject source = entry.getAsJsonObject();
            JsonObject found = new JsonObject();
            for (String key : List.of("operation", "code", "severity", "message")) {
                if (source.has(key)) {
                    found.add(key, source.get(key));
                }
            }
            diagnostics.add(found);
        }
        out.add("diagnostics", diagnostics);
        JsonArray documents = new JsonArray();
        for (JsonElement entry : report.getAsJsonArray("documents")) {
            JsonObject source = entry.getAsJsonObject();
            JsonObject document = new JsonObject();
            document.add("path", source.get("path"));
            document.add("kind", source.get("kind"));
            document.add("operations", source.get("operations"));
            documents.add(document);
        }
        out.add("documents", documents);
        return out;
    }
}
