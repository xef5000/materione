package dev.materione.plugin.commands;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.diagnostics.Severity;
import dev.materione.behavior.flow.FlowCompiler;
import dev.materione.content.commands.CommandDefinition;
import dev.materione.content.commands.CommandType;
import dev.materione.plugin.gui.GuiFixture;
import dev.materione.plugin.gui.rules.GuiRuleSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Player text in a console command (logic.md section 46, #508): a console or op {@code run_command} that inserts text a
 * player controls loads with {@code MTR-0139}, naming each such value, and still loads and runs; {@code trusted_text:
 * true} silences it; a value the server computes, a number, a boolean, a choice, an online player and {@code word(...)}
 * are not reported. Compiled by the real compiler over the real actions and functions.
 */
class PlayerTextInCommandsTest {

    private GuiFixture f;

    @BeforeEach
    void setUp() {
        f = new GuiFixture("shop", dev.materione.plugin.logic.support.ItemCatalog.none());
        f.declareSession("note", "");
        f.declareSession("clicks", 0d);
    }

    /** The command's compile problems, and whether it loaded (a live command the tree can run). */
    private record Loaded(List<Diagnostic> problems, boolean live) {

        List<String> playerText() {
            return problems.stream().filter(problem -> problem.code().equals(DiagnosticCodes.PLAYER_TEXT_IN_COMMAND))
                    .map(Diagnostic::message).toList();
        }
    }

    @SuppressWarnings("unchecked")
    private Loaded command(String steps) {
        String yaml = """
                kick:
                  names: [kick]
                  args:
                    - {name: target, type: player}
                    - {name: reason, type: string}
                    - {name: amount, type: number}
                    - {name: loud, type: boolean, optional: true}
                    - {name: mode, type: choice, suggest: [soft, hard]}
                  do:
                """ + steps.indent(4);
        Map<String, Object> document = ((Map<String, Map<String, Object>>) new Yaml().load(yaml)).get("kick");
        var parsed = new CommandType().parse(NamespacedId.of("shop", "kick"), document, Map.of());
        var problems = new ArrayList<Diagnostic>();
        Optional<RuntimeCommands.Live> live =
                CommandDocuments.compile((CommandDefinition) parsed.orElseThrow(), f.logic.lookup(), problems::add);
        return new Loaded(problems, live.isPresent());
    }

    @Test
    void aConsoleCommandThatInsertsAStringArgumentLoadsWithAWarningNamingItAndStillLoads() {
        Loaded loaded = command("- run_command: \"kick ${args.target} ${args.reason}\"");

        assertThat(loaded.live()).as("the command still loads and runs").isTrue();
        assertThat(loaded.playerText()).singleElement().satisfies(message -> {
            assertThat(message).contains("the console command inserts text a player controls")
                    .contains("args.reason (a string argument)")
                    .doesNotContain("args.target");
        });
        assertThat(loaded.problems()).filteredOn(problem -> problem.code().equals(DiagnosticCodes.PLAYER_TEXT_IN_COMMAND))
                .allSatisfy(problem -> assertThat(problem.severity()).isEqualTo(Severity.WARN));
    }

    @Test
    void trustedTextSilencesTheWarningAndThePlayerAndOpSendersAreJudgedByTheirPrivilege() {
        assertThat(command("- run_command: {command: \"kick ${args.target} ${args.reason}\", trusted_text: true}")
                .playerText()).isEmpty();
        assertThat(command("- run_command: {command: \"me ${args.reason}\", as: player}").playerText()).isEmpty();
        assertThat(command("- run_command: {command: \"broadcast ${args.reason}\", as: op}").playerText())
                .singleElement().satisfies(message -> assertThat(message).contains("the op command"));
    }

    @Test
    void serverFactsNumbersBooleansChoicesPlayersAndWordAreNotPlayerText() {
        assertThat(command("""
                - run_command: "give ${args.target} diamond ${args.amount}"
                - run_command: "say ${player.name} ${args.loud} ${args.mode} ${args.amount * 2}"
                - run_command: "say ${length(args.reason)} ${args.reason == 'x'} ${is_number(args.reason)}"
                - run_command: "kick ${word(args.reason)}"
                - run_command: "say ${word(upper(args.reason) + '_x')}"
                """).playerText()).isEmpty();
    }

    @Test
    void textIsFollowedThroughConcatenationTernariesAndFunctionsThatReturnText() {
        Loaded loaded = command("""
                - run_command: "say ${'[' + args.reason + ']'}"
                - run_command: "say ${args.loud ? args.reason : 'quiet'}"
                - run_command: "say ${upper(trim(args.reason))}"
                """);
        assertThat(loaded.playerText()).hasSize(3)
                .allSatisfy(message -> assertThat(message).contains("args.reason (a string argument)"));
    }

    @Test
    void aGuisStringViewArgumentItsKeyAndAStringVariableArePlayerTextAndItsTypedArgumentsAreNot() {
        var definition = f.definition("""
                menu:
                  title: Menu
                  container: chest_3
                  open:
                    commands: [menu]
                    args:
                      - {name: page, type: int, default: "1"}
                      - {name: who, type: string, optional: true}
                  behavior:
                    - on: gui.open
                      do:
                        - run_command: "say page ${view.args.page} clicks ${vars.session.shop.clicks}"
                        - run_command: "say ${view.args.who}"
                        - run_command: "say ${view.key}"
                        - run_command: "say ${vars.session.shop.note}"
                """);
        List<String> found = GuiRuleSet.compile(GuiFixture.id("menu"), definition.rules(), f.logic.lookup()).problems()
                .stream().filter(problem -> problem.code().equals(DiagnosticCodes.PLAYER_TEXT_IN_COMMAND))
                .map(Diagnostic::message).toList();

        assertThat(found).hasSize(3);
        assertThat(String.join("\n", found))
                .contains("view.args.who (a string argument)")
                .contains("view.key (the key the view was opened with)")
                .contains("vars.session.shop.note (a string variable)")
                .doesNotContain("view.args.page")
                .doesNotContain("shop.clicks");
    }

    @Test
    void anArgumentTheResourceDoesNotDeclareIsTreatedAsPlayerText() {
        // a named flow's call arguments have no declared type: whatever the caller passed
        var parsed = FlowCompiler.compile(NamespacedId.of("shop", "rules"), new Yaml().load("""
                - on: click
                  do:
                    - call: {flow: relay, args: {anything: "${player.name}"}}
                """), new Yaml().load("""
                relay:
                  - run_command: "say ${args.anything}"
                """), f.logic.lookup());
        assertThat(parsed.problems()).filteredOn(problem -> problem.code().equals(DiagnosticCodes.PLAYER_TEXT_IN_COMMAND))
                .singleElement().satisfies(problem -> assertThat(problem.message())
                        .contains("args.anything (an argument with no declared type)"));
    }
}
