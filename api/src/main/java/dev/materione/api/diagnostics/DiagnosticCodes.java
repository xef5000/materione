package dev.materione.api.diagnostics;

import dev.materione.api.diagnostics.DiagnosticCode;
import dev.materione.api.diagnostics.Severity;
import java.util.List;

/**
 * <p>The diagnostic-code registry. Codes are API: users search them, docs
 * document them, addons emit them — never renumber, never reuse. Ranges:
 * M0 bootstrap MTR-0001..0006, M1 pipeline MTR-0007..0016, pack output
 * MTR-0017..0018, M2 world systems MTR-0019..0029, M3 web editor
 * MTR-0030...
 */
public final class DiagnosticCodes {

    /** The running server is below the Materione floor (1.21.4+). */
    public static final DiagnosticCode PLATFORM_UNSUPPORTED =
            new DiagnosticCode("MTR-0001", Severity.ERROR, "Server version below the Materione floor");

    /** A bootstrap phase threw and was degraded. */
    public static final DiagnosticCode PHASE_FAILED =
            new DiagnosticCode("MTR-0002", Severity.ERROR, "Bootstrap phase failed and was degraded");

    /** settings.yml version missing or unreadable — proceeding with assumptions. */
    public static final DiagnosticCode SETTINGS_VERSION_UNREADABLE =
            new DiagnosticCode("MTR-0003", Severity.WARN, "Settings version missing or unreadable");

    /** settings.yml failed to parse; the broken file was preserved and defaults used. */
    public static final DiagnosticCode SETTINGS_PARSE_FAILED =
            new DiagnosticCode("MTR-0004", Severity.ERROR, "Settings file failed to parse; defaults in use");

    /** Storage initialization problem (dirs/format marker). */
    public static final DiagnosticCode STORAGE_INIT_FAILED =
            new DiagnosticCode("MTR-0005", Severity.ERROR, "Storage initialization failed");

    /** Command registration problem. */
    public static final DiagnosticCode COMMAND_REGISTRATION_FAILED =
            new DiagnosticCode("MTR-0006", Severity.ERROR, "Command registration failed");

    // M1 — content pipeline (master §6, plugin architecture §4)

    /** A content file failed YAML parsing; the file is quarantined (D6). */
    public static final DiagnosticCode CONTENT_PARSE_FAILED =
            new DiagnosticCode("MTR-0007", Severity.ERROR, "Content file failed to parse; quarantined");

    /** A resource does not match its content-type schema (validation level 2). */
    public static final DiagnosticCode CONTENT_SCHEMA_INVALID =
            new DiagnosticCode("MTR-0008", Severity.ERROR, "Resource does not match its schema");

    /** A reference points at something that does not exist (validation level 3). */
    public static final DiagnosticCode UNRESOLVED_REFERENCE =
            new DiagnosticCode("MTR-0009", Severity.ERROR, "Unresolved reference");

    /** A resource was quarantined: invisible in game, visible in doctor/editor. */
    public static final DiagnosticCode CONTENT_QUARANTINED =
            new DiagnosticCode("MTR-0010", Severity.WARN, "Resource quarantined (broken, here's why)");

    /** A pipeline stage failed unexpectedly; the run aborted, live state untouched. */
    public static final DiagnosticCode PIPELINE_STAGE_FAILED =
            new DiagnosticCode("MTR-0011", Severity.ERROR, "Pipeline stage failed; run aborted cleanly");

    /** Scope resolution started/expanded a run — informational (§4.1). */
    public static final DiagnosticCode SCOPE_EXPANDED =
            new DiagnosticCode("MTR-0012", Severity.INFO, "Pipeline scope resolved");

    /** A pack manifest (pack.yml) is missing or structurally invalid. */
    public static final DiagnosticCode MANIFEST_INVALID =
            new DiagnosticCode("MTR-0013", Severity.ERROR, "Pack manifest invalid");

    /** Pack delivery failed; apply is NOT rolled back (plugin.md §4.6). */
    public static final DiagnosticCode DELIVERY_FAILED =
            new DiagnosticCode("MTR-0014", Severity.ERROR, "Pack delivery failed (apply not rolled back)");

    /** A player declined or failed the resource pack download. */
    public static final DiagnosticCode PACK_DECLINED =
            new DiagnosticCode("MTR-0015", Severity.WARN, "Player declined or failed the resource pack");

    /** The pack was published to the delivery backend. */
    public static final DiagnosticCode DELIVERY_PUBLISHED =
            new DiagnosticCode("MTR-0016", Severity.INFO, "Pack published to the delivery backend");

    // Pack output hardening

    /** A user-shipped atlas json could not be parsed, so generated atlas sources were dropped with it — affected textures render as missing in game. */
    public static final DiagnosticCode TEXTURE_NOT_IN_ATLAS =
            new DiagnosticCode("MTR-0017", Severity.WARN, "Atlas source could not be generated");

    /** The running Minecraft version is not in the known pack-format table; floor assumptions are advertised. */
    public static final DiagnosticCode PACK_FORMAT_UNKNOWN_VERSION =
            new DiagnosticCode("MTR-0018", Severity.WARN, "Server version not in the pack-format table");

    // M2 — world systems (runtime-systems §4/§5)

    /** A block definition needs a state slot but its technique's space is exhausted; the resource is skipped. */
    public static final DiagnosticCode BLOCK_STATE_EXHAUSTED =
            new DiagnosticCode("MTR-0019", Severity.ERROR, "Block-state allocation space exhausted");

    /** Two sources claim the same key of a vanilla-namespace merged file; the first wins deterministically. */
    public static final DiagnosticCode VANILLA_OVERRIDE_CONFLICT =
            new DiagnosticCode("MTR-0020", Severity.WARN, "Conflicting vanilla-file override key");

    /** A behavior rule is structurally invalid (missing event, no actions, unknown fields); the rule is skipped. */
    public static final DiagnosticCode BEHAVIOR_RULE_INVALID =
            new DiagnosticCode("MTR-0021", Severity.WARN, "Behavior rule invalid; skipped");

    /** A rule condition or interpolation could not be parsed at load; the rule is skipped (MTR-0021's expression case). */
    public static final DiagnosticCode EXPRESSION_INVALID =
            new DiagnosticCode("MTR-0022", Severity.WARN, "Expression failed to parse; rule skipped");

    /** A runtime action or evaluation failed; the chain continues, logging is rate-limited (plugin.md §5). */
    public static final DiagnosticCode ACTION_FAILED =
            new DiagnosticCode("MTR-0023", Severity.WARN, "Behavior action failed; chain continues");

    /** A placed block's state decodes to one custom block but its chunk PDC records another (or nothing). */
    public static final DiagnosticCode BLOCK_DATA_MISMATCH =
            new DiagnosticCode("MTR-0024", Severity.WARN, "Placement data does not match its recorded block");

    /** Paper's block-update suppression flags are off (or unreadable); fallback listeners cover the gaps. */
    public static final DiagnosticCode PHYSICS_SUPPRESSION_INACTIVE =
            new DiagnosticCode("MTR-0025", Severity.WARN, "Paper block-update suppression inactive");

    /** A recorded placement references a definition that no longer exists (or a stale index entry). */
    public static final DiagnosticCode ORPHANED_PLACEMENT =
            new DiagnosticCode("MTR-0026", Severity.INFO, "Placement references an unknown definition");

    /** An item declares a mechanic that is unknown, or parameters the mechanic rejects; it is skipped. */
    public static final DiagnosticCode UNKNOWN_MECHANIC =
            new DiagnosticCode("MTR-0027", Severity.WARN, "Item mechanic skipped");

    /** A change cannot be applied hot; it is staged and applied at the next boot (§4.5). */
    public static final DiagnosticCode RESTART_STAGED =
            new DiagnosticCode("MTR-0028", Severity.WARN, "Change staged for restart-required application");

    /** Staged restart-required changes were applied during this boot, before content load. */
    public static final DiagnosticCode RESTART_APPLIED =
            new DiagnosticCode("MTR-0029", Severity.INFO, "Staged restart changes applied at boot");

    // M3 — web editor transport (web.md §4/§5)

    /** The embedded editor listener failed to start or bind its port. */
    public static final DiagnosticCode EDITOR_LISTENER_FAILED =
            new DiagnosticCode("MTR-0030", Severity.ERROR, "Editor listener failed to start");

    /** `/materione editor` created a session and printed its capability URL. */
    public static final DiagnosticCode EDITOR_SESSION_CREATED =
            new DiagnosticCode("MTR-0031", Severity.INFO, "Editor session created; awaiting browser");

    /** A connecting editor completed the handshake and was approved in game. */
    public static final DiagnosticCode EDITOR_PEER_TRUSTED =
            new DiagnosticCode("MTR-0032", Severity.INFO, "Editor peer approved in game; session active");

    /** A frame/envelope failed signature, sequence, or decryption checks; that session is dropped. */
    public static final DiagnosticCode EDITOR_PROTOCOL_VIOLATION =
            new DiagnosticCode("MTR-0033", Severity.WARN, "Editor protocol violation; session dropped");

    /** An editor save carried a stale revision; the document changed elsewhere meanwhile. */
    public static final DiagnosticCode EDITOR_DOCUMENT_CONFLICT =
            new DiagnosticCode("MTR-0034", Severity.WARN, "Editor save rejected: document changed elsewhere");

    /** An asset upload failed verification (bad manifest, chunk hash, or envelope). */
    public static final DiagnosticCode EDITOR_ASSET_REJECTED =
            new DiagnosticCode("MTR-0035", Severity.WARN, "Editor asset transfer rejected");

    /** The editor listener is bound beyond loopback without explicit configuration. */
    public static final DiagnosticCode EDITOR_BIND_EXPOSED =
            new DiagnosticCode("MTR-0036", Severity.WARN, "Editor listener bound beyond loopback");

    /** The persisted server identity keypair was unreadable; a new one replaced it. */
    public static final DiagnosticCode EDITOR_IDENTITY_REBUILT =
            new DiagnosticCode("MTR-0037", Severity.WARN, "Server editor identity key rebuilt");

    /** A block and a furniture share one id: both claim the same auto placement item; the furniture wins on click. */
    public static final DiagnosticCode AMBIGUOUS_PLACEMENT_ID =
            new DiagnosticCode("MTR-0038", Severity.WARN, "Block and furniture share an id");

    // M4 — glyphs, fonts, sounds, paintings (runtime-systems §6/§10)

    /** A glyph references a texture the pack does not ship. */
    public static final DiagnosticCode GLYPH_TEXTURE_MISSING =
            new DiagnosticCode("MTR-0039", Severity.ERROR, "Glyph texture asset missing");

    /** A sound definition references an .ogg file the pack does not ship. */
    public static final DiagnosticCode SOUND_SOURCE_MISSING =
            new DiagnosticCode("MTR-0040", Severity.ERROR, "Custom sound source missing");

    /** A painting texture's pixel size does not match its declared block dimensions. */
    public static final DiagnosticCode PAINTING_SIZE_MISMATCH =
            new DiagnosticCode("MTR-0041", Severity.ERROR, "Painting texture size mismatch");

    /** A jukebox song section is invalid (bounds, missing fields, or unplayable reference). */
    public static final DiagnosticCode JUKEBOX_SONG_INVALID =
            new DiagnosticCode("MTR-0042", Severity.ERROR, "Jukebox song definition invalid");

    /** The generated world datapack (paintings, jukebox songs) could not be written. */
    public static final DiagnosticCode DATAPACK_WRITE_FAILED =
            new DiagnosticCode("MTR-0043", Severity.ERROR, "World datapack artifact write failed");

    /** A text effect cannot be produced for the running client's shader format. */
    public static final DiagnosticCode TEXT_EFFECT_UNSUPPORTED =
            new DiagnosticCode("MTR-0044", Severity.ERROR, "Text effect unsupported on this version");

    /** The glyph codepoint space is used up (shift font's block reached). */
    public static final DiagnosticCode GLYPH_CODEPOINT_EXHAUSTED =
            new DiagnosticCode("MTR-0045", Severity.ERROR, "Glyph codepoint space exhausted");

    /** The deployed datapack never entered the server's pack repository. */
    public static final DiagnosticCode DATAPACK_NOT_ACCEPTED =
            new DiagnosticCode("MTR-0046", Severity.WARN, "World datapack not accepted by the server");

    /** The text-effect signal color band (#FF00FF downward) is used up. */
    public static final DiagnosticCode EFFECT_SIGNAL_EXHAUSTED =
            new DiagnosticCode("MTR-0047", Severity.ERROR, "Text effect signal space exhausted");

    /** An item authors a vanilla `components:` block, which nothing applies yet (#103). */
    public static final DiagnosticCode ITEM_COMPONENTS_NOT_APPLIED =
            new DiagnosticCode("MTR-0048", Severity.WARN, "Item components block not applied");

    /** A relay-mode editor session ended (channel closed/expired or reader fell behind). */
    public static final DiagnosticCode EDITOR_RELAY_SESSION_ENDED =
            new DiagnosticCode("MTR-0049", Severity.INFO, "Relay editor session ended");

    /** The editor relay was unreachable or quota-limited; local mode used as fallback. */
    public static final DiagnosticCode EDITOR_RELAY_UNREACHABLE =
            new DiagnosticCode("MTR-0050", Severity.WARN, "Editor relay unreachable; no cloud editor session opened");

    /** The read-only editor resource-summary projection exceeded its bounded in-memory budget. */
    public static final DiagnosticCode AUTHORING_SUMMARY_BUDGET_EXCEEDED =
            new DiagnosticCode("MTR-0051", Severity.WARN, "Resource summary exceeds its read budget");

    /**
     * A GUI layer could not be compiled (unknown component, invalid fields, a
     * duplicate or malformed id). Only that layer is skipped; the rest of the
     * GUI still compiles. The diagnostic targets {@code layers.<index>}.
     */
    public static final DiagnosticCode GUI_LAYER_SKIPPED =
            new DiagnosticCode("MTR-0052", Severity.WARN, "GUI layer skipped");

    /**
     * The GUI background codepoint block (U+E200..U+F8FF) is used up. The GUI is not
     * compiled; the rest of the pack is unaffected.
     */
    public static final DiagnosticCode GUI_BACKGROUND_EXHAUSTED =
            new DiagnosticCode("MTR-0053", Severity.ERROR, "GUI background codepoint space exhausted");

    /**
     * A GUI slot names an item that is not live at apply time (unknown id, or a vanilla
     * material that does not exist). The slot stays empty and the rest of the GUI is shown
     * (gui.md §5); the GUI itself is not quarantined.
     */
    public static final DiagnosticCode GUI_SLOT_ITEM_UNRESOLVED =
            new DiagnosticCode("MTR-0054", Severity.WARN, "GUI slot item is not live; the slot stays empty");

    /**
     * An actor asked for a runtime operation without the permission node it needs (for example
     * {@code materione.gui.open}). Nothing happens.
     */
    public static final DiagnosticCode PERMISSION_DENIED =
            new DiagnosticCode("MTR-0055", Severity.ERROR, "Permission denied for this operation");

    /**
     * Two documents in one pack declare the same resource id for the same content type (plugin.md
     * §5). The first document in path order keeps the id and the other declaration is ignored;
     * authoring refuses to create a second declaration with this code.
     */
    public static final DiagnosticCode DUPLICATE_RESOURCE_ID =
            new DiagnosticCode("MTR-0056", Severity.WARN, "Resource id declared in more than one file");

    /**
     * A logic step was skipped at load (logic.md §10): it names an action or condition that is not
     * registered, or the registered type rejected its parameters while parsing. Only that step is
     * skipped; its siblings and the rest of the rule still load. Also reported for a {@code view.open} that names,
     * by a static id, a view kind no verb opens (a HUD shows itself; views.md section 3.6).
     */
    public static final DiagnosticCode LOGIC_STEP_REJECTED =
            new DiagnosticCode("MTR-0057", Severity.WARN, "Logic step rejected at load; skipped");

    /**
     * An optional integration (Vault, LuckPerms, the BungeeCord channel) could not install its
     * provider: its classes failed to link against the installed version, or the call failed. The
     * server runs with the default provider or none, and the actions say so (logic.md §4.5).
     */
    public static final DiagnosticCode INTEGRATION_SKIPPED =
            new DiagnosticCode("MTR-0061", Severity.WARN, "Integration provider could not be installed; skipped");

    /**
     * A currency file was quarantined (logic.md §18): it names an integration that does not accept its
     * keys, or it names no integration, or its id is in the reserved {@code materione} namespace. The
     * currency is left out of the catalog; the rest of the pack loads.
     */
    public static final DiagnosticCode CURRENCY_REJECTED =
            new DiagnosticCode("MTR-0062", Severity.WARN, "Currency definition rejected; quarantined");

    /**
     * An {@code open:} argument cannot be read as its declared type (logic.md §6.1, #215): a
     * {@code default:} that is not a whole number for an {@code int}, a {@code choice} with no
     * {@code suggest:} list, and so on. The default is dropped and the argument keeps its other
     * settings; the GUI still opens.
     */
    public static final DiagnosticCode OPEN_ARGUMENT_INVALID =
            new DiagnosticCode("MTR-0066", Severity.WARN, "Open or command argument cannot be read; default dropped");

    /**
     * An open command, or a name a command document declares (logic.md §40, #330), cannot be registered because it is already a command (vanilla, another
     * plugin, another GUI's open command, or another document's name). That alias is skipped; the owner's other names and
     * {@code /materione gui open} still work (logic.md §6.1, #215).
     */
    public static final DiagnosticCode OPEN_COMMAND_CONFLICT =
            new DiagnosticCode("MTR-0067", Severity.WARN, "Open command or command name conflicts with another command; skipped");

    /**
     * A GUI's {@code open.requirement}, or a command document's {@code requirement} (logic.md §40), does not load (logic.md §6.1, #215). The open then fails closed for
     * every player without the bypass permission, so a broken check never grants what it guards.
     */
    public static final DiagnosticCode OPEN_REQUIREMENT_INVALID =
            new DiagnosticCode("MTR-0068", Severity.ERROR, "Open or command requirement does not load; refused");

    /**
     * A reload could not change the GUI command tree as declared (logic.md §6.1, #215): a new open command
     * could not be added to the live tree, or an existing one changed its argument names or types. The
     * change takes effect on the next restart.
     */
    public static final DiagnosticCode OPEN_TREE_RESYNC =
            new DiagnosticCode("MTR-0069", Severity.WARN, "Open or command name could not be re-synced into the command tree; restart applies it");

    /**
     * A {@code call} step cannot be linked at load (logic.md §2.4, §10): it names a flow the
     * resource does not declare, the flows call each other in a cycle, the chain of calls is deeper
     * than the call depth limit, or the callee failed to load. The rule holding the call is skipped.
     */
    public static final DiagnosticCode FLOW_CALL_INVALID =
            new DiagnosticCode("MTR-0058", Severity.ERROR, "Flow call cannot be linked; rule skipped");

    /**
     * A running flow was stopped by its run budget (logic.md §5.3): it executed more steps than a
     * run may, nested calls deeper than the limit, or the player already had too many parked runs.
     * Rate-limited per rule; the run ends and the server is unaffected.
     */
    public static final DiagnosticCode FLOW_RUN_ABORTED =
            new DiagnosticCode("MTR-0059", Severity.WARN, "Flow run aborted by its budget");

    /**
     * A {@code ${root}} in a flow names a variable root the rule's trigger does not provide
     * (logic.md §2.6). The step still loads and the value reads as empty at run time; the warning
     * catches typos such as {@code ${plyer.name}}.
     */
    public static final DiagnosticCode FLOW_UNKNOWN_CONTEXT_ROOT =
            new DiagnosticCode("MTR-0060", Severity.WARN, "Unknown variable root for this trigger");

    /**
     * A GUI item layer names an item source the server does not provide, or the source rejects its
     * parameters (logic.md §4.4, §6.3). The layer is left out of the window; the rest of the GUI still
     * shows. Optional integrations are not this case: while their plugin is absent the layer shows a
     * barrier item ({@link #GUI_ITEM_SOURCE_UNRESOLVED}).
     */
    public static final DiagnosticCode GUI_ITEM_SOURCE_INVALID =
            new DiagnosticCode("MTR-0070", Severity.WARN, "GUI item source unknown or rejected; layer left out");

    /**
     * A GUI's {@code refresh:} clock is not a whole number of ticks of at least 1 (logic.md §6.3). The
     * GUI does not refresh on a clock; {@code view.refresh} and reloads still update it.
     */
    public static final DiagnosticCode GUI_REFRESH_INVALID =
            new DiagnosticCode("MTR-0071", Severity.WARN, "GUI refresh clock invalid; the clock is off");

    /**
     * A GUI item's source could not produce an item for a viewer at render time (logic.md §4.4): an
     * unknown player's head, a missing live item, a missing optional plugin. The slot shows a barrier item
     * whose lore names the reason, so the failure is visible in the window. Rate-limited per layer.
     */
    public static final DiagnosticCode GUI_ITEM_SOURCE_UNRESOLVED =
            new DiagnosticCode("MTR-0072", Severity.WARN, "GUI item source unresolved; barrier shown");

    /**
     * A dynamic GUI layer's condition or template failed while the window was rendered (logic.md §6.3): the
     * condition counts as false (the layer is hidden) and a template renders its fallback. Rate-limited per
     * layer.
     */
    public static final DiagnosticCode GUI_DYNAMIC_LAYER_FAILED =
            new DiagnosticCode("MTR-0073", Severity.WARN, "GUI dynamic layer failed while rendering");

    /**
     * An input slot's {@code accept:} condition does not compile (logic.md §25): an unknown predicate or
     * a malformed expression. The slot accepts nothing until the condition is fixed; the rest of the GUI
     * stays live.
     */
    public static final DiagnosticCode INPUT_ACCEPT_INVALID =
            new DiagnosticCode("MTR-0074", Severity.WARN, "Input slot accept condition does not compile; the slot accepts nothing");

    /**
     * A container slot of an input layer also has a static item from an item layer (gui.md §2). The
     * player's items take the slot, so the static item is not shown and cannot be taken out (logic.md §25).
     */
    public static final DiagnosticCode INPUT_STATIC_ITEM_IGNORED =
            new DiagnosticCode("MTR-0075", Severity.WARN, "Static item in an input slot is ignored");

    /**
     * An input-slot setting cannot apply (logic.md §25): {@code accept:} on a layer that is not an input,
     * {@code input:} on a layer with no container slots, or a {@code player_inventory:} that is neither
     * {@code locked} nor {@code free}. The setting is ignored; the GUI and its other layers still work. Also
     * {@code durable: required} on a slots layer: ignored on a non-input layer, and on an input layer it does
     * nothing yet (crash-safe slots are not in this build; the layer behaves as {@code best_effort}).
     */
    public static final DiagnosticCode GUI_INPUT_SETTING_IGNORED =
            new DiagnosticCode("MTR-0076", Severity.WARN, "Input-slot setting ignored; the GUI loads without it");

    /**
     * A GUI {@code list} names a list source the server does not provide, or the source rejects its parameters
     * (logic.md §4.5, §6.7). The list is left out of the window; the rest of the GUI still shows.
     */
    public static final DiagnosticCode GUI_LIST_SOURCE_INVALID =
            new DiagnosticCode("MTR-0077", Severity.WARN, "GUI list source unknown or rejected; list left out");

    /**
     * A list's {@code filter:} failed while the window rendered (logic.md §6.7): the entry it threw on is left out of
     * the list and the others still show. Rate-limited per list. (A sort cannot fail: a missing value goes last.)
     */
    public static final DiagnosticCode GUI_LIST_ENTRY_FAILED =
            new DiagnosticCode("MTR-0078", Severity.WARN, "GUI list filter failed while rendering");

    /**
     * A list's source could not read its entries while the window rendered (logic.md §4.5): the source threw or
     * a variable it reads is not declared. The list shows no entries until the next read. Rate-limited per list.
     */
    public static final DiagnosticCode GUI_LIST_SOURCE_FAILED =
            new DiagnosticCode("MTR-0079", Severity.WARN, "GUI list source failed while rendering; no entries shown");

    /**
     * A slot of a list is also an input slot (logic.md §25): the player's items own it, so the list's entry is not
     * shown there and the click on it is the input's. The list's other slots still show their entries.
     */
    public static final DiagnosticCode GUI_LIST_SLOT_INPUT =
            new DiagnosticCode("MTR-0080", Severity.WARN, "GUI list slot is an input slot; the entry is not shown there");

    /**
     * A {@code prompt} names an input method no one registered (logic.md §6.6). The step is skipped at load; the
     * other methods are {@code chat}, {@code sign} and {@code anvil}.
     */
    public static final DiagnosticCode PROMPT_METHOD_UNKNOWN =
            new DiagnosticCode("MTR-0081", Severity.ERROR, "Prompt names an unknown input method");

    /**
     * A {@code prompt} writes its answer to a persistent variable, or to a name that is not a run-local or session
     * variable (logic.md §6.6). A prompt answers into the run or the open GUI only; the step is skipped at load.
     */
    public static final DiagnosticCode PROMPT_TARGET_INVALID =
            new DiagnosticCode("MTR-0082", Severity.ERROR, "Prompt answer must go to a run-local or session variable");

    /**
     * The GUI a prompt hid could not be shown again when the prompt ended (logic.md §6.6): the window was refused
     * or the GUI went away while the player answered. The player is told; the session ends if the GUI is gone.
     */
    public static final DiagnosticCode PROMPT_WINDOW_LOST =
            new DiagnosticCode("MTR-0083", Severity.WARN, "GUI could not be shown again after a prompt");

    /**
     * A prompt's input method could not start for the player (logic.md §6.6): the method is unavailable on this build
     * (the sign editor, until a client-only path exists, logic.md §29), an
     * anvil the server refused, or a session variable with no open GUI. The step takes its {@code else:}; the rate
     * limit keeps a broken method from flooding the log.
     */
    public static final DiagnosticCode PROMPT_METHOD_FAILED =
            new DiagnosticCode("MTR-0084", Severity.WARN, "Prompt input method could not start for the player");

    /**
     * A {@code set_var} names a persistent variable that is not declared, or a name reserved for a
     * scope (logic.md §3.2, §20). The step is skipped at load, so a typo never creates a key.
     */
    public static final DiagnosticCode VARIABLE_UNDECLARED =
            new DiagnosticCode("MTR-0063", Severity.ERROR, "Undeclared or reserved variable name");

    /**
     * A value or operation does not fit the declared type of its variable (a string into a number,
     * {@code toggle} on a number). Reported at load when the value is a literal; at run time the step
     * fails when a computed value does not fit.
     */
    public static final DiagnosticCode VARIABLE_TYPE_MISMATCH =
            new DiagnosticCode("MTR-0064", Severity.ERROR, "Value does not fit the variable's declared type");

    /**
     * A persistent variable could not be read or written at run time: the player holding it is gone,
     * or the server store could not be written. Rate-limited; the action fails and nothing else changes.
     */
    public static final DiagnosticCode VARIABLE_STORE_FAILED =
            new DiagnosticCode("MTR-0065", Severity.WARN, "Variable store could not be read or written");

    /**
     * A recipe resource does not load (logic.md §30): its YAML does not parse, its template is malformed, or the
     * registry refuses it. The recipe is left out and the rest of the logic loads.
     */
    public static final DiagnosticCode RECIPE_LOAD_FAILED =
            new DiagnosticCode("MTR-0085", Severity.WARN, "Recipe does not load; it is not available");

    /**
     * An {@code instantiate} request names a parameter the recipe does not declare, omits a required one, or gives a
     * value that does not fit its type, range or declared variable (logic.md §30). Nothing is expanded.
     */
    public static final DiagnosticCode RECIPE_PARAMETER_REFUSED =
            new DiagnosticCode("MTR-0086", Severity.ERROR, "Recipe parameter is missing, unknown or does not fit");

    /**
     * A recipe's expansion does not validate against the flow compiler, or the recipe failed while expanding
     * (logic.md §30). Nothing is returned; the problems listed after this one say what is wrong.
     */
    public static final DiagnosticCode RECIPE_EXPANSION_REFUSED =
            new DiagnosticCode("MTR-0087", Severity.ERROR, "Recipe expansion does not validate");

    /**
     * An expansion uses an action this server cannot run right now, such as a payment without an economy
     * (logic.md §30). The expansion is still returned; the warning travels with it.
     */
    public static final DiagnosticCode RECIPE_ACTION_UNAVAILABLE =
            new DiagnosticCode("MTR-0088", Severity.WARN, "Recipe uses an action this server cannot run now");

    /**
     * A live-trace subscription was refused (logic.md §32): the server already holds its maximum number of
     * concurrent trace subscriptions. Nothing is subscribed; the caller can retry after closing one.
     */
    public static final DiagnosticCode TRACE_REFUSED =
            new DiagnosticCode("MTR-0089", Severity.WARN, "Live trace subscription refused; limit reached");

    /**
     * A raster layer of a GUI paints past the art cap, the box {@code x -424..599, y -243..780} around the
     * screen (gui.md section 11.2). The part outside is clipped and the GUI still compiles; the layer is not
     * skipped.
     */
    public static final DiagnosticCode GUI_ART_CLIPPED =
            new DiagnosticCode("MTR-0090", Severity.WARN, "GUI art extends past the art cap; the excess is clipped");

    /**
     * A tile of GUI art broke an emit-time invariant (gui.md section 11.3, rule 4): {@code ascent <= height},
     * a width or height in 1..256, or a top row above -243. One such font provider makes the client drop the
     * whole GUI font of the pack, so the GUI is quarantined and nothing of it is emitted. An internal error:
     * the art cap keeps authored content inside the invariants.
     */
    public static final DiagnosticCode GUI_ART_GEOMETRY_INVALID =
            new DiagnosticCode("MTR-0091", Severity.ERROR, "GUI art tile breaks a font-provider limit; GUI quarantined");

    /**
     * A layer that is meant to be clicked (a button, or a layer a {@code gui.click} rule names) covers no
     * container slot, for instance because it was drawn outside the container. The client reports a click
     * outside the container without a position, so such a layer is decoration only (gui.md section 11.4).
     */
    public static final DiagnosticCode GUI_CLICK_OUTSIDE_CONTAINER =
            new DiagnosticCode("MTR-0092", Severity.WARN, "Clickable GUI layer is outside the container; clicks cannot reach it");

    /**
     * A GUI's {@code container:} is not a container this server supports (gui.md section 12.4): the value names no
     * profile, or it is not a string. The GUI is quarantined and the rest of the pack compiles; the file is not
     * changed, so a file written for a newer plugin costs that one GUI on an older server.
     */
    public static final DiagnosticCode GUI_CONTAINER_UNKNOWN =
            new DiagnosticCode("MTR-0097", Severity.ERROR, "GUI container is not a supported container; GUI quarantined");

    /**
     * A GUI's container profile names a window this server cannot create (gui.md section 12.6): its {@code open}
     * names an {@code InventoryType} the Paper API does not have, or one it cannot create. The open is refused
     * before the viewer's current window changes; the GUI stays live and the rest of the server is unaffected.
     */
    public static final DiagnosticCode GUI_CONTAINER_UNOPENABLE =
            new DiagnosticCode("MTR-0098", Severity.ERROR, "GUI container cannot be opened on this server; the open is refused");

    /**
     * A player's crash-safe input escrow state is unreadable (gui-input-durability.md section 5.9, #309): the
     * ledger file is corrupt (renamed aside, never deleted), a newer version than this build reads, left over from
     * an earlier quarantine, or could not be read at all, or the pre-login preload did not finish. The data is
     * preserved untouched and that player's strict input transfers are refused until an admin resolves it by hand.
     */
    public static final DiagnosticCode ESCROW_STATE_UNREADABLE =
            new DiagnosticCode("MTR-0101", Severity.WARN,
                    "A player's escrow state is unreadable; their strict input transfers are refused");

    /**
     * A strict input transfer was refused because it could not be recorded (gui-input-durability.md section 5.9,
     * #309): a ledger append failed (disk full, permissions) or an account could not be encoded or is over its cap.
     * The click did nothing; the player was told. Reported at most once per player per minute.
     */
    public static final DiagnosticCode ESCROW_TRANSFER_REFUSED =
            new DiagnosticCode("MTR-0102", Severity.WARN,
                    "A strict input transfer was refused because it could not be recorded");

    /**
     * This platform lacks checkpoint support for crash-safe input slots (gui-input-durability.md sections 5.8 and 5.9,
     * #310): player-data saving is disabled, the escrow directory is not writable, the ledger could not start, or the
     * platform is not one whose save ordering was read. The failed check is named. An error while a {@code durable:
     * required} input layer exists (it is refused: its slots accept nothing), a warning otherwise.
     */
    public static final DiagnosticCode ESCROW_UNSUPPORTED =
            new DiagnosticCode("MTR-0100", Severity.ERROR,
                    "This platform lacks checkpoint support for crash-safe input slots");

    /**
     * Recovery on join could not return every stack of a player's escrow account (gui-input-durability.md sections 5.7
     * and 5.9, #310): the inventory was full, so the stacks stay OWED in the account, are listed by count, and are
     * claimed with {@code /materione claim}. Reported once per join.
     */
    public static final DiagnosticCode ESCROW_RECOVERY_OWED =
            new DiagnosticCode("MTR-0103", Severity.WARN,
                    "Recovery left stacks owed to a player because their inventory is full");

    /**
     * A transaction cannot be reverted (codemode.md section 10, #344): its id is unknown, or its before-images are no
     * longer kept (the retention cap), or the server keeps no transaction journal. Nothing was written. A revert
     * refused because a document changed since is {@code MTR-0034} per document, not this code.
     */
    public static final DiagnosticCode TRANSACTION_REVERT_UNAVAILABLE =
            new DiagnosticCode("MTR-0104", Severity.ERROR, "Transaction cannot be reverted");

    /**
     * A rule step or condition names content by a static id that no pack declares: an item for {@code give_item},
     * a view for {@code view.open}. Found at reference resolution (master 5.4 level 3), so a transaction's dry run
     * reports it against the operation that removed the content. The step is kept and fails when it runs; this is a
     * warning because content an addon provides is not in any pack.
     */
    public static final DiagnosticCode RULE_STEP_REFERENCE_UNRESOLVED =
            new DiagnosticCode("MTR-0105", Severity.WARN, "A rule step names content no pack declares");

    /**
     * A world verb has spent its per-run budget (logic.md section 41, #329): {@code break_blocks} and {@code set_block}
     * count the blocks a run has changed, {@code particle} the particles it has spawned, {@code launch} the projectiles
     * it has launched. The step that crossed the cap fails (a {@code require} sees it) and nothing past the cap is done;
     * the work already done in the run stays. Reported at most once per rule per ten seconds, with the verb, the cap
     * and the rule, because a hot trigger would otherwise report it on every event.
     */
    public static final DiagnosticCode VERB_BUDGET_SPENT =
            new DiagnosticCode("MTR-0118", Severity.WARN, "A world verb spent its per-run budget; the step failed");

    /**
     * A world verb could not act on a location because it lies in a region the running thread does not own and the verb
     * cannot hop there (logic.md section 41, #329): a block broken or placed as the player must be touched on the
     * player's own thread, so a block across a Folia region boundary is skipped and counted. Reported at most once per
     * verb per ten seconds. On Paper every location is owned, so it never appears there.
     */
    public static final DiagnosticCode VERB_REGION_REFUSED =
            new DiagnosticCode("MTR-0119", Severity.WARN, "A world verb skipped a location in another region");

    /**
     * A {@code world_verbs_*} setting is not a whole number inside its range (logic.md section 41, #329): the default is used for
     * that key and the rest of the settings are untouched. Reported once at load, naming the key and the range.
     */
    public static final DiagnosticCode VERB_SETTING_INVALID =
            new DiagnosticCode("MTR-0121", Severity.WARN, "A world verb setting is invalid; the default is used");

    /**
     * A template value that renders outside the range its parameter takes: a money amount (not a number above 0 and at
     * most 1.0E12, logic.md section 42, #464), a potion duration or amplifier, a title timing, a sound volume or pitch, a
     * prompt timeout, a slot, a permission count, or a step's chance, delay or wait (logic.md section 42, #470). The step
     * fails, or the condition is false, and nothing is done. A literal is checked at load instead. Rate-limited per rule
     * and code, as the other run-time codes are.
     */
    public static final DiagnosticCode QUANTITY_REFUSED =
            new DiagnosticCode("MTR-0120", Severity.WARN, "A template value refused at run time; the step did nothing");

    /**
     * A protection provider threw while it was asked (protection.md section 6, #466). The call counts as a deny, so a broken
     * adapter can never let a change through, and the provider is asked again on the next call. Reported at most once per
     * provider per ten seconds, naming the provider and the failure, because a hot verb would otherwise report it on every
     * block.
     */
    public static final DiagnosticCode PROTECTION_PROVIDER_FAILED =
            new DiagnosticCode("MTR-0122", Severity.WARN, "A protection provider failed; that call was denied");

    /**
     * A {@code protection_*} setting is not one of its values (protection.md section 4, #466): the default is used for that
     * key and the rest of the settings are untouched. Reported once at load, naming the key and the values it takes.
     */
    public static final DiagnosticCode PROTECTION_SETTING_INVALID =
            new DiagnosticCode("MTR-0123", Severity.WARN, "A protection setting is invalid; the default is used");

    /**
     * A protection provider was not installed because it cannot be used on this server (protection.md section 5, #466): it can
     * only be asked on the main thread and the server is Folia, or its plugin's API did not link. Reported once when the
     * provider would have registered.
     */
    public static final DiagnosticCode PROTECTION_PROVIDER_UNUSABLE =
            new DiagnosticCode("MTR-0124", Severity.WARN, "A protection provider cannot be used on this server");

    /**
     * A selector argument of a command matched more players than one typed command makes runs for (logic.md section 40, #467): a
     * {@code player} argument with {@code selector: true} runs the command once per matched player, at most 16 in all, as
     * {@code nearby} caps its limit. The matches past the cap are dropped and the command runs for the rest. Reported at most
     * once per command per ten seconds, with the command and the count it matched.
     */
    public static final DiagnosticCode COMMAND_SELECTOR_CAPPED =
            new DiagnosticCode("MTR-0125", Severity.WARN, "A command's selector matched more players than it runs for");

    /**
     * A {@code view.open} names, by a static id, a definition of a view kind no verb opens (a {@code predicate} kind, a
     * HUD, whose viewers are formed by its own condition; views.md sections 3.6 and 16). Reported by the level-3
     * reference check. The step is kept, and fails the same way when it runs.
     */
    public static final DiagnosticCode VIEW_NOT_OPENABLE =
            new DiagnosticCode("MTR-0126", Severity.WARN, "A view.open names a view kind no verb opens");

    /**
     * A view reads a variable that its reads index cannot place (a variable path with too few segments to name a
     * declared variable): the read is polled, so that value updates only on the view's clock or {@code view.refresh}
     * (views.md sections 5.2 and 10). Informational.
     */
    public static final DiagnosticCode VIEW_READ_UNPLACED =
            new DiagnosticCode("MTR-0127", Severity.INFO, "A view reads a variable the reads index cannot place");

    /** A pack declared more scheduled triggers than the global timer wheel admits per pack. */
    public static final DiagnosticCode TIMER_BUDGET_EXCEEDED =
            new DiagnosticCode("MTR-0128", Severity.WARN, "A pack exceeded its scheduled-trigger budget; excess timers are not scheduled");

    /** Scheduled each-player fan-out was overloaded and whole firing waves were refused. */
    public static final DiagnosticCode TIMER_FANOUT_OVERLOADED =
            new DiagnosticCode("MTR-0129", Severity.WARN, "Scheduled each-player fan-out exceeded its bounded queue; firing waves were refused");

    /**
     * A view opened without a key resolved more than 16 keys of keyed variables in one render (views.md sections 5.3 and
     * 10, the placeholder {@code MTR-V02}): that viewer re-renders on every write to the keyed variables it reads, not
     * only on a write to a key it shows. Informational; reported by the render, rate-limited per definition.
     */
    public static final DiagnosticCode VIEW_KEYS_OVERFLOW =
            new DiagnosticCode("MTR-0130", Severity.INFO, "A view's render resolved more keys of keyed variables than are matched one by one");

    /**
     * A {@code view.open} bound a key to a view that reads no keyed variable (views.md sections 6.2 and 10, the
     * placeholder {@code MTR-V04}): the key names no value there. The view opens bound all the same, so
     * {@code view.key} and {@code view.refresh} by key still see it. Reported when the step runs, once per view per
     * reload.
     */
    public static final DiagnosticCode VIEW_KEY_UNREAD =
            new DiagnosticCode("MTR-0131", Severity.WARN, "A view.open bound a key to a view that reads no keyed variable");

    /**
     * A console or {@code op} command inserts text a player controls (logic.md section 46): a {@code string} argument,
     * a view's arguments or key, a {@code string} variable, a dialog input. The command runs with permissions the
     * player does not have, so the player controls part of it. The step still runs; {@code trusted_text: true} on it
     * says the author checked the command and silences the warning, and {@code word(...)} inserts a single word.
     * Reported at load, at the step.
     */
    public static final DiagnosticCode PLAYER_TEXT_IN_COMMAND =
            new DiagnosticCode("MTR-0139", Severity.WARN, "A console or op command inserts text a player controls");

    /**
     * A {@code template:} chain loops back on itself: a template or an item (an item may be the template of
     * another item, plugin.md section 3.1) is reached twice while resolving. Every resource whose chain meets
     * the loop is quarantined; nothing else is affected.
     */
    public static final DiagnosticCode TEMPLATE_CYCLE =
            new DiagnosticCode("MTR-0093", Severity.ERROR, "Template chain loops; resource quarantined");

    /**
     * A {@code template:} reference names both a template and an item. The template is used (plugin.md
     * section 3.1 precedence); the item of that id cannot be the link target until one of them is renamed.
     */
    public static final DiagnosticCode TEMPLATE_AMBIGUOUS =
            new DiagnosticCode("MTR-0094", Severity.WARN,
                    "Template reference names both a template and an item; the template is used");

    /**
     * A pack in {@code content/packs} uses the id of a built-in pack (master section 7.3, plugin.md section 4.2). A
     * built-in pack ships inside the plugin jar and cannot be overridden, extended or replaced, so the folder is
     * ignored whole and the built-in pack stays as shipped. The authoring API refuses to create a pack with such an
     * id under the same code.
     */
    public static final DiagnosticCode BUILTIN_PACK_ID_RESERVED =
            new DiagnosticCode("MTR-0095", Severity.ERROR, "Pack id belongs to a built-in pack; the folder is ignored");

    /**
     * A built-in pack could not be read from the plugin jar: its index entry, manifest or documents are missing or
     * unreadable (master section 7.3). The pack is left out and the server runs without it; whatever depends on it
     * (the content browser) is unavailable until the plugin is reinstalled. A damaged jar is the usual cause.
     */
    public static final DiagnosticCode BUILTIN_PACK_UNAVAILABLE =
            new DiagnosticCode("MTR-0096", Severity.ERROR, "Built-in pack could not be loaded from the plugin jar");

    private static final List<DiagnosticCode> ALL = List.of(
            PLATFORM_UNSUPPORTED,
            PHASE_FAILED,
            SETTINGS_VERSION_UNREADABLE,
            SETTINGS_PARSE_FAILED,
            STORAGE_INIT_FAILED,
            COMMAND_REGISTRATION_FAILED,
            CONTENT_PARSE_FAILED,
            CONTENT_SCHEMA_INVALID,
            UNRESOLVED_REFERENCE,
            CONTENT_QUARANTINED,
            PIPELINE_STAGE_FAILED,
            SCOPE_EXPANDED,
            MANIFEST_INVALID,
            DELIVERY_FAILED,
            PACK_DECLINED,
            DELIVERY_PUBLISHED,
            TEXTURE_NOT_IN_ATLAS,
            PACK_FORMAT_UNKNOWN_VERSION,
            BLOCK_STATE_EXHAUSTED,
            VANILLA_OVERRIDE_CONFLICT,
            BEHAVIOR_RULE_INVALID,
            EXPRESSION_INVALID,
            ACTION_FAILED,
            BLOCK_DATA_MISMATCH,
            PHYSICS_SUPPRESSION_INACTIVE,
            ORPHANED_PLACEMENT,
            UNKNOWN_MECHANIC,
            RESTART_STAGED,
            RESTART_APPLIED,
            EDITOR_LISTENER_FAILED,
            EDITOR_SESSION_CREATED,
            EDITOR_PEER_TRUSTED,
            EDITOR_PROTOCOL_VIOLATION,
            EDITOR_DOCUMENT_CONFLICT,
            EDITOR_ASSET_REJECTED,
            EDITOR_BIND_EXPOSED,
            EDITOR_IDENTITY_REBUILT,
            AMBIGUOUS_PLACEMENT_ID,
            GLYPH_TEXTURE_MISSING,
            SOUND_SOURCE_MISSING,
            PAINTING_SIZE_MISMATCH,
            JUKEBOX_SONG_INVALID,
            DATAPACK_WRITE_FAILED,
            TEXT_EFFECT_UNSUPPORTED,
            GLYPH_CODEPOINT_EXHAUSTED,
            DATAPACK_NOT_ACCEPTED,
            EFFECT_SIGNAL_EXHAUSTED,
            ITEM_COMPONENTS_NOT_APPLIED,
            EDITOR_RELAY_SESSION_ENDED,
            EDITOR_RELAY_UNREACHABLE,
            AUTHORING_SUMMARY_BUDGET_EXCEEDED,
            GUI_LAYER_SKIPPED,
            GUI_BACKGROUND_EXHAUSTED,
            GUI_SLOT_ITEM_UNRESOLVED,
            PERMISSION_DENIED,
            DUPLICATE_RESOURCE_ID,
            LOGIC_STEP_REJECTED,
            INTEGRATION_SKIPPED,
            CURRENCY_REJECTED,
            FLOW_CALL_INVALID,
            FLOW_RUN_ABORTED,
            FLOW_UNKNOWN_CONTEXT_ROOT,
            GUI_ITEM_SOURCE_INVALID,
            GUI_REFRESH_INVALID,
            GUI_ITEM_SOURCE_UNRESOLVED,
            GUI_DYNAMIC_LAYER_FAILED,
            INPUT_ACCEPT_INVALID,
            INPUT_STATIC_ITEM_IGNORED,
            GUI_INPUT_SETTING_IGNORED,
            GUI_LIST_SOURCE_INVALID,
            GUI_LIST_ENTRY_FAILED,
            GUI_LIST_SOURCE_FAILED,
            GUI_LIST_SLOT_INPUT,
            PROMPT_METHOD_UNKNOWN,
            PROMPT_TARGET_INVALID,
            PROMPT_WINDOW_LOST,
            PROMPT_METHOD_FAILED,
            VARIABLE_UNDECLARED,
            VARIABLE_TYPE_MISMATCH,
            VARIABLE_STORE_FAILED,
            OPEN_ARGUMENT_INVALID,
            OPEN_COMMAND_CONFLICT,
            OPEN_REQUIREMENT_INVALID,
            OPEN_TREE_RESYNC,
            COMMAND_SELECTOR_CAPPED,
            RECIPE_LOAD_FAILED,
            RECIPE_PARAMETER_REFUSED,
            RECIPE_EXPANSION_REFUSED,
            RECIPE_ACTION_UNAVAILABLE,
            TRACE_REFUSED,
            GUI_ART_CLIPPED,
            GUI_ART_GEOMETRY_INVALID,
            GUI_CLICK_OUTSIDE_CONTAINER,
            GUI_CONTAINER_UNKNOWN,
            GUI_CONTAINER_UNOPENABLE,
            TEMPLATE_CYCLE,
            TEMPLATE_AMBIGUOUS,
            BUILTIN_PACK_ID_RESERVED,
            BUILTIN_PACK_UNAVAILABLE,
            ESCROW_STATE_UNREADABLE,
            ESCROW_TRANSFER_REFUSED,
            ESCROW_UNSUPPORTED,
            ESCROW_RECOVERY_OWED,
            TRANSACTION_REVERT_UNAVAILABLE,
            RULE_STEP_REFERENCE_UNRESOLVED,
            VERB_BUDGET_SPENT,
            VERB_REGION_REFUSED,
            VERB_SETTING_INVALID,
            QUANTITY_REFUSED,
            PROTECTION_PROVIDER_FAILED,
            PROTECTION_SETTING_INVALID,
            PROTECTION_PROVIDER_UNUSABLE,
            VIEW_NOT_OPENABLE,
            VIEW_READ_UNPLACED,
            TIMER_BUDGET_EXCEEDED,
            TIMER_FANOUT_OVERLOADED,
            VIEW_KEYS_OVERFLOW,
            VIEW_KEY_UNREAD,
            PLAYER_TEXT_IN_COMMAND);

    private DiagnosticCodes() {}

    public static List<DiagnosticCode> all() {
        return ALL;
    }
}
