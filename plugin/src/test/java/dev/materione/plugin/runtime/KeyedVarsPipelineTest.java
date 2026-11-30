package dev.materione.plugin.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.platform.PlatformDescriptor;
import dev.materione.behavior.rule.EventTypes;
import dev.materione.core.diagnostics.DiagnosticsBusService;
import dev.materione.core.diagnostics.QuarantineTracker;
import dev.materione.core.document.LosslessYaml;
import dev.materione.core.pipeline.ContentPack;
import dev.materione.core.pipeline.ContentResource;
import dev.materione.core.pipeline.PackManifest;
import dev.materione.core.registry.RegistryService;
import dev.materione.core.runtime.RuntimeRegistries;
import dev.materione.core.runtime.RuntimeVariables;
import dev.materione.plugin.commands.RuntimeCommands;
import dev.materione.plugin.logic.LogicTestSupport;
import dev.materione.plugin.runtime.behavior.WorldRules;
import dev.materione.testing.golden.GoldenFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The {@code keyedvars} fixture pack from its files to the shadow (logic.md §38, step 2): the keyed declarations parse with
 * their key, expiry and durability, the commands that read and write them load clean, and a rule whose trigger cannot
 * render the key is told so at load (MTR-0060) rather than at run time.
 */
class KeyedVarsPipelineTest {

    private static final Path PACK = GoldenFiles.fixturesRoot().resolve("packs").resolve("keyedvars");

    private final RegistryService registries = new RegistryService();
    private final DiagnosticsBusService diagnostics = new DiagnosticsBusService(64);
    private final PipelineService pipeline = new PipelineService(null, diagnostics, new QuarantineTracker(),
            registries, null, new PlatformDescriptor("1.21.4", false, false, false, Set.of()));

    KeyedVarsPipelineTest() {
        LogicTestSupport.withBuiltIns(registries, List.of("zombie", "player"));
        pipeline.registerBuiltins();
    }

    private static ContentResource file(Path file, String type, String id) throws IOException {
        return text(Files.readString(file), file, type, id);
    }

    private static ContentResource text(String yaml, Path file, String type, String id) {
        return new ContentResource(NamespacedId.of("keyedvars", id), type, file, LosslessYaml.parse(yaml));
    }

    private RuntimeRegistries shadow(List<ContentResource> resources) {
        var manifest = new PackManifest("keyedvars", "1", 1, List.of(), LosslessYaml.parse("id: keyedvars\n"));
        return pipeline.buildShadow(List.of(new ContentPack("keyedvars", Path.of("keyedvars"), manifest, resources)));
    }

    private List<ContentResource> fixturePack() throws IOException {
        var resources = new ArrayList<ContentResource>();
        for (String variable : List.of("offer", "ready", "ledger", "wallet")) {
            resources.add(file(PACK.resolve("variables/trade.yml"), "variable", variable));
        }
        for (String command : List.of("kvoffer", "kvshow", "kvready", "kvledger")) {
            resources.add(file(PACK.resolve("commands/trade.yml"), "command", command));
        }
        for (String command : List.of("kvtrade", "kvwatch", "kvwallet", "kvpoke")) {
            resources.add(file(PACK.resolve("commands/views.yml"), "command", command));
        }
        for (String gui : List.of("trade", "wallet")) {
            resources.add(file(PACK.resolve("guis/trade.yml"), "gui", gui));
        }
        return resources;
    }

    @Test
    void theFixturePackDeclaresKeyedVariablesAndItsCommandsLoadWithNoDiagnostics() throws IOException {
        RuntimeRegistries shadow = shadow(fixturePack());

        assertThat(diagnostics.recent(64)).extracting(Diagnostic::message).isEmpty();
        RuntimeVariables declared = shadow.view(RuntimeVariables.KEY);
        VariableDeclaration offer = declared.find(NamespacedId.of("keyedvars", "offer")).orElseThrow();
        assertThat(offer.scope()).isEqualTo(VariableScope.KEYED);
        assertThat(offer.keyed()).isEqualTo(new VariableDeclaration.Keyed("${args.trade}", 60_000, false));
        assertThat(declared.find(NamespacedId.of("keyedvars", "ready")).orElseThrow().keyed().expires()).isFalse();
        assertThat(declared.find(NamespacedId.of("keyedvars", "ledger")).orElseThrow().keyed().durable()).isTrue();
        assertThat(shadow.view(RuntimeCommands.KEY).all()).hasSize(8);
        // the views over that state (views.md section 6.2): their keyed reads and the trade's click rules need none of the
        // key's roots, because a view names its keyed values by the key it is opened with
        var reads = shadow.view(dev.materione.plugin.view.ReadsIndex.KEY);
        assertThat(reads.readsKeyed(new dev.materione.plugin.view.ViewRef("gui", NamespacedId.of("keyedvars", "trade"))))
                .isTrue();
        assertThat(reads.readers(VariableScope.KEYED, NamespacedId.of("keyedvars", "wallet"))).hasSize(1);
    }

    @Test
    void aRuleWhoseTriggerCannotRenderTheKeyIsMtr0060ForEveryReadAndWrite() throws IOException {
        var broken = text("""
                welcome:
                  behavior:
                    - id: reads_offer
                      on: player.join
                      do:
                        - run_command: "say ${vars.keyed.keyedvars.offer}"
                    - id: writes_offer
                      on: player.join
                      do:
                        - if: {var: {var: keyed.ready, value: true}}
                          then:
                            - set_var: {var: keyed.offer, op: add, value: 1}
                """, Path.of("rules/welcome.yml"), "rule", "welcome");
        var resources = new ArrayList<>(fixturePack());
        resources.add(broken);

        RuntimeRegistries shadow = shadow(resources);

        var problems = diagnostics.recent(64);
        assertThat(problems).extracting(problem -> problem.code().code()).containsOnly("MTR-0060");
        assertThat(problems).hasSize(3); // the template read, the condition and the write
        assertThat(problems).allSatisfy(problem -> assertThat(problem.message()).contains("'args'"));
        assertThat(problems).extracting(Diagnostic::message).anySatisfy(message -> assertThat(message)
                .contains("set_var writes the keyed variable keyedvars:offer, whose key '${args.trade}' reads args"));
        // MTR-0060 is a warning: the rules still load, and at run time the key renders to nothing and reads the default
        assertThat(shadow.view(WorldRules.KEY).forTrigger(EventTypes.PLAYER_JOIN)).hasSize(2);
    }

    @Test
    void aKeyedDeclarationWithNoKeyOrKeyedFieldsOnAnotherScopeDeclaresNothing() {
        var noKey = text("lost: {scope: keyed, type: number}\n", Path.of("variables/bad.yml"), "variable", "lost");
        var stray = text("stray: {scope: player, type: number, ttl: 60s}\n", Path.of("variables/bad.yml"), "variable",
                "stray");

        RuntimeRegistries shadow = shadow(List.of(noKey, stray));

        RuntimeVariables declared = shadow.view(RuntimeVariables.KEY);
        assertThat(declared.find(NamespacedId.of("keyedvars", "lost"))).isEmpty();
        assertThat(declared.find(NamespacedId.of("keyedvars", "stray"))).isEmpty();
    }
}
