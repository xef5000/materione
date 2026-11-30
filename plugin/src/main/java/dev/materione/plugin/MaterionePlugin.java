package dev.materione.plugin;

import dev.materione.api.MaterioneAPI;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.gui.GuiComponent;
import dev.materione.api.registry.RegistryKeys;
import dev.materione.api.platform.PlatformDescriptor;
import dev.materione.api.platform.ProbeResult;
import dev.materione.api.scheduling.SchedulingGateway;
import dev.materione.core.MaterioneApiImpl;
import dev.materione.core.authoring.AuthoringApiImpl;
import dev.materione.core.authoring.ReloadHook;
import dev.materione.core.assets.AssetApiImpl;
import dev.materione.core.bootstrap.BootstrapPhase;
import dev.materione.core.bootstrap.BootstrapPhaseRunner;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.core.diagnostics.DiagnosticsBusService;
import dev.materione.core.diagnostics.QuarantineTracker;
import dev.materione.core.document.AssetStore;
import dev.materione.core.document.AuditLog;
import dev.materione.core.document.DocumentStore;
import dev.materione.core.document.ModelTransactionService;
import dev.materione.core.registry.RegistryService;
import dev.materione.core.settings.SettingsService;
import dev.materione.core.settings.SettingsService.SettingsState;
import dev.materione.core.storage.StorageService;
import dev.materione.core.storage.StorageService.StorageState;
import dev.materione.core.scheduling.SchedulingGatewayImpl;
import dev.materione.platform.items.ItemMaterialPalette;
import dev.materione.platform.probe.PlatformProbe;
import dev.materione.plugin.command.MaterioneCommand;
import dev.materione.plugin.gui.GuiListener;
import dev.materione.plugin.runtime.DeliveryService;
import dev.materione.plugin.runtime.ItemAutoUpdater;
import dev.materione.plugin.runtime.PipelineService;
import dev.materione.plugin.runtime.api.AdminApiImpl;
import dev.materione.plugin.runtime.api.DeliveryApiImpl;
import dev.materione.plugin.runtime.api.GlyphMetadataComputer;
import dev.materione.plugin.runtime.api.PipelineApiImpl;
import dev.materione.plugin.runtime.api.RuntimeApiImpl;
import dev.materione.plugin.runtime.behavior.BehaviorService;
import dev.materione.plugin.runtime.behavior.ItemBehaviorListener;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.plugin.java.JavaPlugin;
import dev.materione.plugin.view.ViewRegistryPort;

/**
 * The assembly point (master §10): runs the bootstrap phase sequence
 * (plugin.md §1.1) with fail-soft semantics — no phase may crash
 * {@code onEnable} — and emits the stable log markers the integration
 * harness asserts (see harness/README.md).
 *
 * <p>M0 phase order (documented amendment to plugin.md §1.1): diagnostics
 * services come first so the probe's floor failure can be diagnosed; the
 * built-in-registration phase has no content to register at M0, and the
 * pipeline/delivery/editor phases arrive with their milestones.
 */
public final class MaterionePlugin extends JavaPlugin {

    /** bStats plugin id (bstats.org registration); see {@link #startMetrics()}. */
    private static final int BSTATS_PLUGIN_ID = 34981;

    private DiagnosticsBusService diagnostics;
    private RegistryService registries;
    private QuarantineTracker quarantine;
    private SettingsState settings;
    private StorageState storage;
    private ProbeResult probeResult;
    private SchedulingGateway scheduling;
    private PipelineService pipeline;
    private DeliveryService delivery;
    private BehaviorService behavior;
    private dev.materione.plugin.runtime.behavior.ScheduledTriggerService scheduledTriggers;
    private dev.materione.core.storage.PlacementIndex placements;
    /** The crash-safe input ledger writer (gui-input-durability.md row L); null until storage is up. */
    private dev.materione.plugin.escrow.io.EscrowLedgerStore escrowLedger;
    /** The crash-safe input runtime (row P): capability, recovery gate, death release, claim; built once. */
    private dev.materione.plugin.escrow.runtime.EscrowRuntime escrowRuntime;
    private dev.materione.plugin.runtime.blocks.CustomBlockService customBlocks;
    private dev.materione.plugin.logic.world.WorldVerbs worldVerbs;
    /** The protection port: providers, mode and the one question (protection.md); built with the logic phase. */
    private dev.materione.plugin.protection.ProtectionService protectionService;
    private dev.materione.plugin.runtime.furniture.FurnitureService furniture;
    private dev.materione.core.storage.RestartStaging restartStaging;
    private dev.materione.plugin.runtime.DatapackService datapackService;
    private dev.materione.plugin.runtime.mechanics.MechanicsService mechanics;
    private dev.materione.plugin.runtime.gui.GuiComponentsService guiComponents;
    private dev.materione.plugin.logic.LogicService logic;
    private dev.materione.plugin.logic.variable.VariableService variables;
    /** How the GUI actions reach the GUI runtime; bound when {@link #guiStack} is built. */
    private final dev.materione.plugin.gui.GuiBridge guiBridge = new dev.materione.plugin.gui.GuiBridge();
    /** The GUI runtime (sessions, opener, click routing); null before content load. */
    private dev.materione.plugin.gui.GuiStack guiStack;
    private dev.materione.integrations.Integrations integrations;
    private dev.materione.plugin.runtime.EditorTransportService editorTransport;
    /** API-first wiring (api.md §5 Phase 2); null before content load. */
    private MaterioneAPI api;
    private PipelineApiImpl pipelineApi;
    private DocumentStore documents;
    /** The packs this jar ships (master section 7.3): read-only, parsed beside the packs on disk. */
    private dev.materione.core.pipeline.BuiltinPacks builtinPacks = dev.materione.core.pipeline.BuiltinPacks.none();
    private AuditLog audit;
    private AuthoringApiImpl authoringApi;
    private dev.materione.plugin.gui.GuiRuntime guiRuntime;
    /** bStats handle; null when metrics did not start (see {@link #startMetrics()}). */
    private Metrics metrics;

    /** The API facade; null-tolerant before the content-load phase wires it. */
    public MaterioneAPI api() {
        return api;
    }

    public DiagnosticsBusService diagnostics() {
        return diagnostics;
    }

    public RegistryService registries() {
        return registries;
    }

    public QuarantineTracker quarantine() {
        return quarantine;
    }

    public SettingsState settings() {
        return settings;
    }

    public StorageState storage() {
        return storage;
    }

    public ProbeResult probeResult() {
        return probeResult;
    }

    /** The GUI runtime (the one open path behind commands, the API and actions); null before content load. */
    public dev.materione.plugin.gui.GuiRuntime guiRuntime() {
        return guiRuntime;
    }

    /** The ids of the packs this jar ships (master §7.3): read-only, loaded from the jar, never on disk. */
    public java.util.Set<String> builtinPackIds() {
        return builtinPacks.ids();
    }

    public PipelineService pipeline() {
        return pipeline;
    }

    /**
     * The per-player escrow ledger store (gui-input-durability.md §5.3, row L): async, FIFO per player, on the IO
     * executor. Null when the {@code escrow-ledger} phase degraded.
     */
    public dev.materione.plugin.escrow.io.EscrowLedgerStore escrowLedger() {
        return escrowLedger;
    }

    /** The GUI runtime, or null before it is built. */
    public dev.materione.plugin.gui.GuiStack guiStack() {
        return guiStack;
    }

    /**
     * The crash-safe input runtime (gui-input-durability.md, row P of #247). Present once storage is up; when the
     * ledger did not start its capability fails, so {@code durable: required} layers are refused.
     */
    public dev.materione.plugin.escrow.runtime.EscrowRuntime escrowRuntime() {
        if (escrowRuntime == null && scheduling != null) {
            escrowRuntime = new dev.materione.plugin.escrow.runtime.EscrowRuntime(this, scheduling, escrowLedger,
                    dev.materione.plugin.escrow.runtime.EscrowMessages.from(
                            (key, fallback) -> settings == null ? fallback : settings.getString(key, fallback)),
                    diagnostics::publish, System::currentTimeMillis, org.bukkit.Bukkit::getOnlinePlayers,
                    escrowSnapshots(), barrierCooldownMillis());
            escrowRuntime.onChecked(() -> escrowRuntime.publishCapability(requiredLayerLive()));
        }
        return escrowRuntime;
    }

    /**
     * The tier-3 read-back (gui-input-durability.md §5.4, row B): the player's saved file, read on the IO executor. The
     * server keeps player files in {@code <world>/playerdata} (Paper 1.21.4) or {@code <world>/players/data} (26.x);
     * 26.x reports each dimension folder under that world root, so each ancestor is considered. The folders are asked
     * at each read, because the overworld exists only after the plugin enables. Null when the
     * ledger did not start (nothing can exit then).
     */
    private dev.materione.plugin.escrow.io.SnapshotReader escrowSnapshots() {
        if (escrowLedger == null) {
            return null;
        }
        return new dev.materione.plugin.escrow.io.EscrowReadBack(() -> {
            var worlds = org.bukkit.Bukkit.getWorlds();
            if (worlds.isEmpty()) {
                return java.util.List.of();
            }
            java.util.Set<java.nio.file.Path> folders = new java.util.LinkedHashSet<>();
            for (org.bukkit.World world : worlds) {
                java.nio.file.Path folder = world.getWorldFolder().toPath();
                for (int depth = 0; folder != null && depth < 5; depth++, folder = folder.getParent()) {
                    folders.add(folder.resolve("playerdata"));
                    folders.add(folder.resolve("players").resolve("data"));
                }
            }
            return List.copyOf(folders);
        }, task -> scheduling.executeAsync(this, task),
                new org.bukkit.NamespacedKey(this, dev.materione.plugin.escrow.runtime.EscrowRuntime.ACCOUNT_KEY)
                        .toString());
    }

    /** {@code escrow_barrier_cooldown_seconds} (default 5, between 1 and 300): one barrier save per player per period. */
    private long barrierCooldownMillis() {
        long seconds = settings == null ? 5 : settings.getInt("escrow_barrier_cooldown_seconds", 5);
        return Math.max(1, Math.min(300, seconds)) * 1000L;
    }

    /** Whether a live GUI has a {@code durable: required} input layer (it makes {@code MTR-0100} an error). */
    private boolean requiredLayerLive() {
        var live = pipeline == null || pipeline.runtime() == null ? null : pipeline.runtime().registries();
        var view = live == null ? null : live.view(dev.materione.plugin.gui.RuntimeGuis.KEY);
        return view != null && view.all().stream().anyMatch(gui -> gui.inputs().all().stream()
                .anyMatch(dev.materione.plugin.gui.input.InputSlots.Input::durable));
    }

    /** Computes the checkpoint capability (section 5.8) and publishes MTR-0100 when it fails; at enable and on reload. */
    @SuppressWarnings("removal") // Server.Spigot#getSpigotConfig: the only reading of players.disable-saving (F14)
    private void checkEscrowCapability() {
        var escrow = escrowRuntime();
        if (escrow == null) {
            return;
        }
        boolean savingDisabled = false;
        try {
            savingDisabled = org.bukkit.Bukkit.spigot().getSpigotConfig().getBoolean("players.disable-saving", false);
        } catch (RuntimeException | LinkageError unreadable) {
            getLogger().warning("could not read spigot.yml players.disable-saving: " + unreadable);
        }
        var directory = storage == null ? null
                : storage.storageDir().resolve(dev.materione.plugin.escrow.io.EscrowLedgerStore.DIRECTORY);
        escrow.check(descriptorOrNull() != null, savingDisabled, directory == null ? null
                : () -> dev.materione.plugin.escrow.io.DirectoryProbe.run(directory));
        escrow.publishCapability(requiredLayerLive());
    }

    /** The thread gateway (commands hop to the player/region that owns their target). */
    public SchedulingGateway scheduling() {
        return scheduling;
    }

    public DeliveryService delivery() {
        return delivery;
    }

    /** The placement index (disposable, generated/); null before content-load. */
    public dev.materione.core.storage.PlacementIndex placements() {
        return placements;
    }

    /** The custom-block world runtime; null before the commands phase. */
    public dev.materione.plugin.runtime.blocks.CustomBlockService customBlocks() {
        return customBlocks;
    }

    /** The protection port (protection.md, logic.md section 43); null before the logic phase. */
    public dev.materione.plugin.protection.ProtectionService protection() {
        return protectionService;
    }

    /** The furniture cluster runtime; null before the commands phase. */
    public dev.materione.plugin.runtime.furniture.FurnitureService furniture() {
        return furniture;
    }

    /** The native-mechanics runtime; null before built-in registration. */
    public dev.materione.plugin.runtime.mechanics.MechanicsService mechanics() {
        return mechanics;
    }

    /** The staged-restart queue; null before content load. */
    public dev.materione.core.storage.RestartStaging restartStaging() {
        return restartStaging;
    }

    /** The direct-mode editor transport (phase 10); null when disabled/failed. */
    public dev.materione.plugin.runtime.EditorTransportService editorTransport() {
        return editorTransport;
    }

    /** The descriptor, once the probe passed; null before/when unsupported. */
    public PlatformDescriptor descriptorOrNull() {
        return probeResult instanceof ProbeResult.Supported supported ? supported.descriptor() : null;
    }

    @Override
    public void onEnable() {
        BootstrapPhaseRunner runner = new BootstrapPhaseRunner(line -> getLogger().info(line));

        var result = runner.run(List.of(
                BootstrapPhase.degrade("core-services", this::startCoreServices),
                BootstrapPhase.disable("platform-probe", this::probePlatform),
                BootstrapPhase.degrade("storage-init", this::initStorage),
                BootstrapPhase.degrade("escrow-ledger", this::startEscrowLedger),
                BootstrapPhase.degrade("built-in-registration", this::registerBuiltins),
                BootstrapPhase.degrade("content-load", this::loadContent),
                BootstrapPhase.degrade("editor-transport", this::startEditorTransport),
                BootstrapPhase.degrade("commands", this::registerCommands)));

        if (result.disabled()) {
            getLogger().severe("Materione did not enable: " + disableReason());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        registries.freezeAll();
        for (Diagnostic diagnostic : diagnostics.recent(64)) {
            if (diagnostic.severity() == dev.materione.api.diagnostics.Severity.WARN
                    || diagnostic.severity() == dev.materione.api.diagnostics.Severity.ERROR) {
                getLogger().warning(diagnostic.code() + ": " + diagnostic.message());
            }
        }
        startMetrics();
        // Stable harness marker (harness/README.md) — logged even when degraded.
        getLogger().info("MATERIONE-BOOT-OK " + MaterioneVersion.VERSION);
    }

    @Override
    public void onDisable() {
        try {
            // reverse-order shutdown (plugin.md §1.1): transports first
            if (editorTransport != null) {
                editorTransport.stop();
            }
            if (delivery != null) {
                delivery.stop();
            }
            if (scheduledTriggers != null) {
                scheduledTriggers.close();
            }
            if (guiStack != null) {
                guiStack.openCommands().close();
            }
            if (mechanics != null) {
                mechanics.close();
            }
            if (integrations != null) {
                integrations.close();
            }
            if (escrowRuntime != null) {
                escrowRuntime.releaseAll(); // K20: every open window is released before the server saves
                escrowRuntime.stop(); // exits still waiting on the tier-3 barrier are abandoned: their effects never run
            }
            if (escrowLedger != null) {
                escrowLedger.close(); // an INTENT still in flight reaches its file before the async scheduler goes
            }
            if (variables != null) {
                variables.close(); // the server store is written once more before the registries go
            }
            if (logic != null) {
                logic.close();
            }
            if (guiComponents != null) {
                guiComponents.close();
            }
            if (placements != null) {
                placements.close();
            }
            if (diagnostics != null) {
                getLogger().info("diagnostics: " + diagnostics.count(dev.materione.api.diagnostics.Severity.ERROR)
                        + " error(s), " + diagnostics.count(dev.materione.api.diagnostics.Severity.WARN)
                        + " warning(s) this boot");
            }
            if (quarantine != null && quarantine.size() > 0) {
                getLogger().info("quarantined resources: " + quarantine.size());
            }
            if (metrics != null) {
                metrics.shutdown();
            }
            builtinPacks.close(); // the jar's file system, once nothing reads the shipped packs any more
            // Stable harness marker: reverse-order shutdown reached the end.
            getLogger().info("MATERIONE-BYE");
        } catch (Throwable t) {
            getLogger().warning("problem during disable: " + t);
        }
    }

    private void startCoreServices() {
        diagnostics = new DiagnosticsBusService(256);
        registries = new RegistryService();
        quarantine = new QuarantineTracker();
        diagnostics.subscribe(d -> {
            // every severity reaches the server log: rules that skip
            // themselves (MTR-0021/0022) and world-data mismatches
            // (MTR-0024) are WARNs an operator must see, not swallow
            var message = d.code() + ": " + d.message();
            switch (d.severity()) {
                case ERROR -> getLogger().severe(message);
                case WARN -> getLogger().warning(message);
                default -> getLogger().info(message);
            }
        });
    }

    private void probePlatform() {
        probeResult = PlatformProbe.probeServer();
        if (probeResult instanceof ProbeResult.Unsupported unsupported) {
            diagnostics.publish(new Diagnostic(
                    DiagnosticCodes.PLATFORM_UNSUPPORTED,
                    dev.materione.api.diagnostics.Severity.ERROR,
                    unsupported.reason(), null, null, unsupported.instructions()));
            throw new IllegalStateException(unsupported.reason() + " — " + unsupported.instructions());
        }
    }

    private void initStorage() {
        settings = new SettingsService().load(getDataFolder().toPath().resolve("settings"));
        List<Diagnostic> settingsDiagnostics = new ArrayList<>(settings.diagnostics());
        storage = new StorageService().init(getDataFolder().toPath());
        settingsDiagnostics.addAll(storage.diagnostics());
        settingsDiagnostics.forEach(diagnostics::publish);
        scheduling = new SchedulingGatewayImpl();
    }

    /**
     * The escrow ledger writer and its pre-login/quit listener (gui-input-durability.md §5.7). Nothing consumes the
     * ledger until row P; the preload runs for every allowed login so the join path needs no IO, and a player with
     * no ledger file costs one failed file open. Options: {@code escrow_fsync} (default true) and
     * {@code escrow_retention_days} (default 30), optional keys not written to a fresh settings file.
     */
    private void startEscrowLedger() {
        var options = new dev.materione.plugin.escrow.io.LedgerOptions(
                settings.getBoolean("escrow_fsync", true),
                java.time.Duration.ofDays(Math.max(1, settings.getInt("escrow_retention_days", 30))).toMillis());
        escrowLedger = new dev.materione.plugin.escrow.io.EscrowLedgerStore(
                storage.storageDir().resolve(dev.materione.plugin.escrow.io.EscrowLedgerStore.DIRECTORY),
                task -> scheduling.executeAsync(this, task), options, System::currentTimeMillis,
                diagnostics::publish, getLogger()::warning);
        getServer().getPluginManager().registerEvents(new dev.materione.plugin.escrow.runtime.EscrowLedgerListener(
                escrowLedger, dev.materione.plugin.escrow.io.EscrowLedgerStore.PRELOAD_TIMEOUT,
                diagnostics::publish), this);
        // the recovery gate, the death release and the respawn/quit upkeep (row P); players already online (a
        // plugin reload) are recovered on their own threads
        getServer().getPluginManager().registerEvents(
                new dev.materione.plugin.escrow.runtime.EscrowPlayerListener(escrowRuntime()), this);
        checkEscrowCapability();
        escrowRuntime().adoptOnline();
    }

    private void registerBuiltins() {
        pipeline = new PipelineService(
                this, diagnostics, quarantine, registries, scheduling, descriptorOrNull());
        pipeline.registerBuiltins(ItemMaterialPalette.supportedItemMaterials());
        // the packs this jar ships, read from the jar itself (never extracted): the pipeline parses them beside the
        // packs on disk, so they load, compile and apply like any pack (master section 7.3)
        builtinPacks = dev.materione.core.pipeline.BuiltinPacks.fromClasspath(
                getClass().getClassLoader(), diagnostics::publish);
        pipeline.runner().builtinPacks(builtinPacks);
        // native mechanics through the identical registry path (D5), before
        // content load — item definitions reference them by name
        mechanics = new dev.materione.plugin.runtime.mechanics.MechanicsService(
                this, diagnostics, scheduling, pipeline.runtime(), registries);
        mechanics.registerNatives(registries);
        // addon GUI layer kinds through the same registry path the built-ins use (gui.md §10 #7)
        guiComponents = new dev.materione.plugin.runtime.gui.GuiComponentsService(this, registries);
        // the logic vocabulary (triggers, actions) through the public API, before content load:
        // rules resolve their actions against these registries when they are parsed (logic.md §4)
        // persistent variables (logic.md §3): the player's data container and the server file, with
        // the live declarations of whichever shadow is applied
        // whether this thread may touch a player (and so the stacks that player holds): offline, owned here, or a
        // player of another region; the player store and the item store (logic.md §38) ask the same question
        java.util.function.Function<java.util.UUID, dev.materione.plugin.logic.variable.PdcVariableStore.Access>
                variableAccess = uuid -> {
                    var player = org.bukkit.Bukkit.getPlayer(uuid);
                    if (player == null) {
                        return dev.materione.plugin.logic.variable.PdcVariableStore.Access.OFFLINE;
                    }
                    return (descriptorOrNull() != null && !descriptorOrNull().folia())
                                    || org.bukkit.Bukkit.isOwnedByCurrentRegion(player)
                            ? dev.materione.plugin.logic.variable.PdcVariableStore.Access.OWNED
                            : dev.materione.plugin.logic.variable.PdcVariableStore.Access.UNOWNED;
                };
        variables = new dev.materione.plugin.logic.variable.VariableService(
                new dev.materione.plugin.logic.variable.PdcVariableStore(uuid -> java.util.Optional.ofNullable(
                        org.bukkit.Bukkit.getPlayer(uuid)).map(player -> {
                            var descriptor = descriptorOrNull();
                            if ((descriptor == null || descriptor.folia())
                                    && !org.bukkit.Bukkit.isOwnedByCurrentRegion(player)) {
                                throw new dev.materione.api.logic.ReadUnavailableException(
                                        "player variable access requires the player's region");
                            }
                            return player.getPersistentDataContainer();
                        }),
                        variableAccess, descriptorOrNull() == null || descriptorOrNull().folia()),
                new dev.materione.plugin.logic.variable.ServerVariableStore(
                        getDataFolder().toPath().resolve("storage").resolve("variables.json"), getLogger()::warning),
                new dev.materione.plugin.logic.variable.PdcStackVariableStore(variableAccess),
                uuid -> {
                    // the stack in a player's main hand, for /materione var and the API (a run is given its own)
                    if (variableAccess.apply(uuid) == dev.materione.plugin.logic.variable.PdcVariableStore.Access.OFFLINE) {
                        return java.util.Optional.empty();
                    }
                    if (variableAccess.apply(uuid) != dev.materione.plugin.logic.variable.PdcVariableStore.Access.OWNED) {
                        throw new dev.materione.api.logic.ReadUnavailableException(
                                "item variable access requires the player's region");
                    }
                    var player = org.bukkit.Bukkit.getPlayer(uuid);
                    return player == null ? java.util.Optional.<dev.materione.api.logic.variable.StackRef>empty()
                            : java.util.Optional.<dev.materione.api.logic.variable.StackRef>ofNullable(
                                    dev.materione.plugin.logic.variable.BukkitStackRef.of(
                                    player.getInventory().getItemInMainHand(), player));
                },
                this::liveDeclarations,
                diagnostics::publish);
        // keyed variables (logic.md section 38): in memory, and the durable ones in a file beside variables.json
        variables.keyedStore(new dev.materione.plugin.logic.variable.KeyedValueStore(
                getDataFolder().toPath().resolve("storage").resolve("keyed-variables.json"), getLogger()::warning,
                System::currentTimeMillis));
        logic = new dev.materione.plugin.logic.LogicService(this, registries, scheduling, diagnostics::publish,
                settings == null ? null : settings.getString("default_currency", "materione:money"),
                variables);
        // the item actions read the live registries: empty until the first apply, then the current set;
        // the GUI actions reach the GUI runtime through the bridge it binds into once it is built
        boolean folia = descriptorOrNull() == null || descriptorOrNull().folia();
        var threadProbe = dev.materione.plugin.logic.GatewayRunScheduler.ThreadProbe.SERVER;
        var currencyReads = new dev.materione.plugin.logic.currency.CurrencyReads(folia, threadProbe);
        // the world verbs act through one platform (logic.md section 41); the custom-block runtime binds into it below
        java.util.Map<String, Object> settingValues = settings == null ? java.util.Map.of() : settings.values();
        // the protection port every verb that changes the world asks (protection.md, logic.md section 43); the adapters
        // for the region and claim plugins register into it from registerProviders()
        protectionService = new dev.materione.plugin.protection.ProtectionService(
                dev.materione.plugin.protection.ProtectionSettings.read(settingValues, diagnostics::publish),
                dev.materione.plugin.logic.world.Regions.server(this, scheduling), folia, diagnostics::publish,
                System::currentTimeMillis);
        getServer().getPluginManager().registerEvents(protectionService, this);
        logic.bindProtection(protectionService);
        worldVerbs = dev.materione.plugin.logic.world.WorldVerbs.server(this, scheduling, diagnostics::publish,
                dev.materione.plugin.logic.world.WorldLimits.read(settingValues, diagnostics::publish), protectionService);
        dev.materione.plugin.logic.world.VerbScope.reportChainsTo(diagnostics::publish);
        if (worldVerbs.damageWatch() instanceof org.bukkit.event.Listener watch) {
            getServer().getPluginManager().registerEvents(watch, this); // the last word on a damage event (logic.md section 41)
        }
        dev.materione.plugin.logic.BuiltinLogic.register(logic, this,
                () -> java.util.Optional.ofNullable(pipeline.runtime()).map(runtime -> runtime.registries()),
                guiBridge, currencyReads, dev.materione.platform.entity.EntityPalette.entityTypes(), worldVerbs);
        // the prompt step and its three input methods (logic.md §6.6); the listener feeds the methods the chat,
        // sign and anvil events they wait for
        var prompts = dev.materione.plugin.gui.prompt.PromptRuntime.create(this, scheduling, guiBridge,
                diagnostics::publish);
        dev.materione.plugin.logic.BuiltinLogic.registerPrompts(logic, this, prompts);
        getServer().getPluginManager().registerEvents(prompts.listener(this, scheduling), this);
        // the v1 recipes (logic.md §7.5, §30): YAML in the jar, registered through the same logic API as addons
        dev.materione.plugin.logic.recipe.BuiltinRecipes.register(logic, this, diagnostics::publish);
        registerProviders();
        // %materione_var_…% and %materione_view_…% for PlaceholderAPI, when it is enabled (soft-depend)
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            dev.materione.plugin.logic.variable.MaterionePlaceholders.installIfPresent(
                    new dev.materione.integrations.variables.VariablePlaceholders(
                            variables.api(), variables::views,
                            new dev.materione.plugin.logic.variable.CurrencyPlaceholderReads(
                                    logic.providers(), logic.currencyIntegrations(), currencyReads, threadProbe,
                                    org.bukkit.Bukkit::getPlayer, folia),
                            diagnostics::publish),
                    "1");
        }
        // the debounced server flush: every 5 seconds, what changed since the last one is written
        variables.autoFlush(task -> scheduling.executeGlobalLater(this, 100L, task));
    }

    /**
     * The provider slots behind the money, permission and connect actions (logic.md §4.5): the
     * transfer packet when settings name a host, then the soft-depend adapters, which pick Vault and
     * LuckPerms by enabled state. A bad transfer setting is reported and skipped, never fatal.
     */
    private void registerProviders() {
        boolean proxyTransfer = settings != null && "bungeecord".equalsIgnoreCase(settings.getString("transfer_mode", ""));
        String transferHost = settings == null ? "" : settings.getString("transfer_host", "");
        if (!proxyTransfer && !transferHost.isBlank()) {
            try {
                logic.providers().setTransfer(this, new dev.materione.plugin.logic.PacketServerTransfer(
                        transferHost, settings.getInt("transfer_port", 25565)));
            } catch (IllegalArgumentException e) {
                diagnostics.publish(dev.materione.api.diagnostics.Diagnostic.warn(
                        dev.materione.api.diagnostics.DiagnosticCodes.INTEGRATION_SKIPPED,
                        "transfer packet not configured: " + e.getMessage()));
            }
        }
        // every successful swap refreshes the currency catalog from the same view the rest of content reads
        pipeline.observeSwaps((previous, live) -> logic.updateCurrencies(live));
        integrations = new dev.materione.integrations.Integrations(this, logic, logic.protection(), diagnostics,
                proxyTransfer);
        integrations.start();
    }

    /**
     * Re-reads the optional integrations, so a Vault or LuckPerms installed since the last enable is
     * picked up, then logs the provider state. Runs at boot (through the content load) and on every
     * {@code /materione reload}.
     */
    public void refreshLogicProviders() {
        if (integrations != null) {
            integrations.refresh();
        }
        if (logic != null) {
            logLogicProviders();
            logProtection();
        }
    }

    /**
     * The protection marker (harness and QA marker): the mode and the providers present, in the order they are asked
     * (protection.md section 3).
     */
    private void logProtection() {
        var protection = logic.protection();
        String names = protection.providers().stream().map(dev.materione.api.protection.ProtectionApi.ProviderInfo::name)
                .collect(java.util.stream.Collectors.joining(","));
        getLogger().info("MATERIONE-PROTECTION-OK mode=" + protection.mode().name().toLowerCase(java.util.Locale.ROOT)
                + " providers=" + (names.isEmpty() ? "none" : names));
    }

    /**
     * The provider-state marker (harness and QA marker, plugin.md §5 / build.md §7): the default currency
     * and whether it can be used, whether a transfer answers, and which provider actions report unavailable.
     */
    private void logLogicProviders() {
        var providers = logic.providers();
        var defaultCurrency = providers.currencies().defaultCurrency();
        var reads = new dev.materione.plugin.logic.currency.CurrencyReads(
                descriptorOrNull() == null || descriptorOrNull().folia(),
                dev.materione.plugin.logic.GatewayRunScheduler.ThreadProbe.SERVER);
        boolean available = reads.availabilityResolved(providers.currencies(), defaultCurrency).available();
        String transfer = providers.transfer().filter(dev.materione.api.logic.provider.ServerTransfer::available)
                .isPresent() ? "yes" : "none";
        String unavailable = dev.materione.plugin.logic.BuiltinLogic.providerActions(providers, reads).stream()
                .filter(action -> !action.availability().available())
                .map(dev.materione.api.logic.ActionType::id)
                .collect(java.util.stream.Collectors.joining(","));
        getLogger().info("MATERIONE-LOGIC-OK currency=" + defaultCurrency.id() + " available=" + available
                + " transfer=" + transfer + " unavailable=" + (unavailable.isEmpty() ? "none" : unavailable));
    }

    /** The persistent variables (logic.md §3); null before the logic phase has run. */
    public dev.materione.plugin.logic.variable.VariableService variableService() {
        return variables;
    }

    /** The declarations of the applied shadow; empty before the first apply. */
    private dev.materione.core.runtime.RuntimeVariables liveDeclarations() {
        var live = pipeline == null ? null : pipeline.runtime().registries();
        var view = live == null ? null : live.view(dev.materione.core.runtime.RuntimeVariables.KEY);
        return view == null ? dev.materione.core.runtime.RuntimeVariables.empty() : view;
    }

    private void loadContent() {
        // staged restart-required changes apply BEFORE content load (§4.5):
        // M2 ships the machinery with no producers, so this drains a queue
        // that only tests and future classifiers fill
        restartStaging = dev.materione.core.storage.RestartStaging.open(
                storage.storageDir().resolve("staged-restart"));
        var pendingRestart = restartStaging.load();
        for (var entry : pendingRestart) {
            diagnostics.publish(Diagnostic.info(
                    DiagnosticCodes.RESTART_APPLIED,
                    "staged change applied at boot: " + entry.resource() + " (" + entry.reason() + ")"));
        }
        if (!pendingRestart.isEmpty()) {
            restartStaging.clear();
        }
        // the world-datapack applier (M4): snapshots what this boot loaded so
        // painting/jukebox deploys are honestly reported restart-required.
        // Registry mode (1.21.6+ lifecycle): the bootstrap already registered
        // paintings/songs — the applier only tracks the registered hash and
        // keeps the world folder clean. RegistryCapabilities is pure
        // reflection, safe to load on the 1.21.4 floor.
        datapackService = new dev.materione.plugin.runtime.DatapackService(
                this, diagnostics, storage.storageDir(), restartStaging,
                dev.materione.modern.RegistryCapabilities.hasFullRegistrySeam());
        delivery = new DeliveryService(this, diagnostics, scheduling, storage.storageDir());
        delivery.start(settings);
        getServer().getPluginManager().registerEvents(delivery, this);
        wireApi();
        var summary = reloadContent();
        if (summary.skipped()) {
            diagnostics.publish(Diagnostic.warn(
                    DiagnosticCodes.PIPELINE_STAGE_FAILED,
                    "initial content load skipped (pipeline unavailable or aborted)"));
            return;
        }
        getLogger().info("content loaded: " + summary.itemsLive() + " item(s) live, "
                + summary.quarantined() + " quarantined"
                + (summary.packSha256() == null ? ", pack unchanged" : ""));
        // Stable harness marker: the M1 content pipeline ran to apply.
        getLogger().info("MATERIONE-CONTENT-OK items=" + summary.itemsLive()
                + " defs=" + summary.itemDefinitions()
                + " pack=" + (summary.packSha256() == null ? "noop" : summary.packSha256().substring(0, 12)));
        if (!delivery.currentUrl().isEmpty()) {
            // Stable harness marker: the pack HTTP backend serves the new pack.
            getLogger().info("MATERIONE-DELIVERY-OK " + delivery.currentUrl());
        }
        // the datapack acceptance gate: painting/jukebox content exists only
        // if the vanilla pack repository actually took the deployed artifact.
        // A pack in the folder but absent from the manager was ignored by the
        // server (wrong location, format rejection) — never stay silent.
        // Registry mode has no artifact to accept; the bootstrap's
        // MATERIONE-REGISTRY-OK marker is the boot evidence instead.
        if (datapackService != null && !datapackService.pendingRestartRequired()) {
            boolean accepted = datapackService.isAcceptedByServer();
            if (!datapackService.isRegistryMode()) {
                getLogger().info("MATERIONE-DATAPACK-ACCEPTED " + accepted);
            }
            if (!accepted) {
                diagnostics.publish(Diagnostic.warn(
                        dev.materione.api.diagnostics.DiagnosticCodes.DATAPACK_NOT_ACCEPTED,
                        "the deployed content datapack was not accepted by the server's pack"
                                + " repository — paintings/jukebox content will not exist;"
                                + " restart once more, then check /materione doctor"));
            }
        }
    }

    /** One composed reload: pipeline → compile → apply → deliver (§4). */
    public dev.materione.api.pipeline.ReloadSummary reloadContent() {
        refreshLogicProviders();
        var summary = pipeline.reload(
                storage.contentPacksDir(), storage.generatedDir(), storage.storageDir());
        if (escrowRuntime != null) {
            checkEscrowCapability(); // re-checked on every reload (5.8): a GUI may have gained a required layer
        }
        if (!summary.skipped() && summary.packSha256() != null && summary.packZip() != null) {
            // deliver after apply — delivery failure never rolls apply back (§4.6).
            // Changed pack bytes always publish (a boot has no editor flow to
            // approve a staged candidate — serving the old pack here would
            // outlive its own content).
            delivery.publish(summary.packZip(), summary.packSha256());
        }
        if (datapackService != null) {
            datapackService.apply(summary.stagedDatapackZip(), summary.datapackSha256());
        }
        return summary;
    }

    /**
     * API-first wiring (api.md §5 Phase 2): assembles the four sub-APIs over
     * the services the content-load phase created, so every authoring,
     * asset, pipeline and delivery action has a typed surface. The editor
     * transport shares these instances — one document store, one audit log,
     * one reload path.
     */
    private void wireApi() {
        java.nio.file.Path packsRoot = storage.contentPacksDir();
        documents = new DocumentStore(packsRoot, storage.storageDir().resolve("revisions"));
        documents.reservePackIds(builtinPacks.ids());
        audit = new AuditLog(storage.storageDir().resolve("audit.log"));
        ModelTransactionService modelTransactions =
                new ModelTransactionService(documents, packsRoot, audit);
        AssetStore assetStore = new AssetStore(packsRoot, audit);
        GlyphMetadataComputer glyphMeta = new GlyphMetadataComputer(pipeline);
        pipelineApi = new PipelineApiImpl(
                this, scheduling, pipeline, quarantine, restartStaging, delivery,
                packsRoot, storage.generatedDir(), storage.storageDir(),
                summary -> {
                    if (datapackService != null) {
                        datapackService.apply(
                                summary.stagedDatapackZip(), summary.datapackSha256());
                    }
                });
        // The live-preview seam: document saves reload exactly the touched
        // file; pack-wide operations (assets, model transactions, folder
        // moves) reload the whole pack — preview delivery to the actor.
        ReloadHook previewReload = (actor, pack, changed) -> {
            dev.materione.api.pipeline.ReloadScope scope = Files.isDirectory(changed)
                    ? new dev.materione.api.pipeline.ReloadScope.OnePack(pack)
                    : new dev.materione.api.pipeline.ReloadScope.FileSet(Set.of(changed));
            pipelineApi.reload(actor, new dev.materione.api.pipeline.PipelineApi.ReloadRequest(
                    scope, dev.materione.api.pipeline.PipelineApi.DeliveryMode.CANDIDATE_PREVIEW));
        };
        // the GUI surface (gui.md §7, §10 #8): one implementation over this authoring API, with the
        // registry it resolves layers against and the allocation table's non-persisting preview
        var logicLookup = new dev.materione.behavior.logic.RegistryLogicLookup(registries);
        authoringApi = new AuthoringApiImpl(
                documents, audit, packsRoot, modelTransactions, glyphMeta,
                () -> pipeline.runner().lastGraph(), previewReload, assetStore,
                pipeline::contentTypes,
                base -> new dev.materione.content.gui.GuiAuthoringApiImpl(
                        base,
                        registries.registry(RegistryKeys.GUI_COMPONENTS, GuiComponent.class),
                        packsRoot,
                        () -> pipeline.allocation().preview(),
                        ItemMaterialPalette.supportedItemMaterials(),
                        pipeline.guiRuleChecker()),
                // the logic surface (logic.md §8): the same lookup the pipeline compiles rules with
                base -> new dev.materione.behavior.logic.authoring.LogicAuthoringApiImpl(base, logicLookup));
        authoringApi.builtinPackIds(builtinPacks.ids());
        // ... and finds the static references of rules the way the pipeline does (#363)
        authoringApi.staticReferences(new dev.materione.core.pipeline.validate.StaticReferenceWalker(
                new dev.materione.behavior.logic.RegistryLogicVocabulary(logicLookup),
                () -> dev.materione.api.content.ViewFacet.byType(pipeline.contentTypes())));
        // a transaction's dry run compiles each resource on the allocation table's non-persisting preview
        authoringApi.previewAllocations(() -> pipeline.allocation().preview());
        // ... and resolves references over the staged pack against the last parse of every other pack
        authoringApi.parsedContent(() -> pipeline.runner().lastParsed());
        // ... and keeps the before-images of every applied transaction (bounded), so one can be reverted by its id
        authoringApi.transactionJournal(storage.storageDir().resolve("transactions"));
        AssetApiImpl assetApi = new AssetApiImpl(assetStore, packsRoot, previewReload);
        DeliveryApiImpl deliveryApi = new DeliveryApiImpl(delivery);
        // the GUI runtime: sessions, the one open path, click routing and the live refresh (logic.md §6);
        // its services bind into the bridge the GUI actions hold
        guiStack = new dev.materione.plugin.gui.GuiStack(
                this, scheduling, () -> pipeline.runtime().registries(), logic.engine(),
                dev.materione.plugin.gui.input.LayerVisibility.RENDERED, diagnostics::publish,
                () -> pipeline.builtRegistries(), descriptorOrNull(), variables, escrowRuntime());
        guiBridge.bind(guiStack.services());
        // %materione_view_open% and %materione_view_last% read the live view registry (logic.md §3.3)
        variables.views(new dev.materione.plugin.view.ViewRegistryPort(guiStack.views()));
        // one GUI runtime serves both the api and the live refresh after every swap (gui.md §5)
        guiRuntime = new dev.materione.plugin.gui.GuiRuntime(
                this, scheduling, () -> pipeline.runtime().registries(), guiStack);
        pipeline.observeSwaps(guiRuntime::refreshAfterSwap);
        RuntimeApiImpl runtimeApi = new RuntimeApiImpl(
                this, scheduling, pipeline,
                () -> customBlocks, () -> furniture, guiRuntime);
        AdminApiImpl adminApi = new AdminApiImpl(
                () -> probeResult, registries, diagnostics, quarantine,
                () -> pipeline, () -> restartStaging, () -> delivery,
                getDataFolder().toPath().resolve("settings"), audit, () -> editorTransport,
                new SettingsService(),
                () -> settings, () -> storage, () -> datapackService);
        api = new MaterioneApiImpl(
                MaterioneVersion.VERSION, registries, diagnostics,
                this::descriptorOrNull, scheduling,
                authoringApi, assetApi, pipelineApi, deliveryApi, runtimeApi, adminApi, mechanics,
                guiComponents, logic);
        // the public surface any addon can look up (api.md §4.1)
        getServer().getServicesManager().register(
                dev.materione.api.MaterioneAPI.class, api, this,
                org.bukkit.plugin.ServicePriority.Normal);
    }

    /** The world-datapack applier; null until content load begins. */
    public dev.materione.plugin.runtime.DatapackService datapackService() {
        return datapackService;
    }

    /** Phase 10 (plugin.md §1.1): the direct-mode editor listener, if enabled. */
    private void startEditorTransport() {
        if (pipelineApi == null) {
            // content never loaded — there is no API to serve the editor through
            return;
        }
        editorTransport = new dev.materione.plugin.runtime.EditorTransportService(
                this, diagnostics, scheduling, pipeline, api, documents, audit,
                authoringApi);
        editorTransport.start(settings, storage);
    }

    private void registerCommands() {
        var rootCommand = new dev.materione.plugin.command.MaterioneCommandAdapter(new MaterioneCommand(this));
        // permissions were declared in plugin.yml (default: op) — declare them
        // programmatically so the §9.2 taxonomy stays exactly as documented
        // the nodes the built-in pack's browser GUI names: its open: block gates opening it, and its take rule
        // checks the second (the browser is like creative mode: operators by default, grant it to whoever may spawn items)
        var permissions = new java.util.ArrayList<>(List.of(
                "materione.editor", "materione.pipeline", "materione.dev",
                "materione.give", "materione.admin", dev.materione.plugin.gui.GuiRuntime.OPEN_PERMISSION,
                "materione.browse", "materione.browse.get"));
        // /materione claim collects the player's own owed items: everyone may (gui-input-durability.md section 5.5)
        if (getServer().getPluginManager().getPermission("materione.claim") == null) {
            getServer().getPluginManager().addPermission(new org.bukkit.permissions.Permission(
                    "materione.claim", org.bukkit.permissions.PermissionDefault.TRUE));
        }
        for (String permission : permissions) {
            if (getServer().getPluginManager().getPermission(permission) == null) {
                getServer().getPluginManager().addPermission(new org.bukkit.permissions.Permission(
                        permission, org.bukkit.permissions.PermissionDefault.OP));
            }
        }
        getServer().getPluginManager().registerEvents(
                new ItemAutoUpdater(this, pipeline.runtime(), diagnostics, scheduling), this);
        // gui click router (holder identity — no title matching): one
        // listener for every Materione menu: the built-in browser and the packs' own
        // the input-slot rules (logic.md §25) are the router's collaborator; without a GUI runtime the router
        // judges every window as one with no input slots
        getServer().getPluginManager().registerEvents(
                new GuiListener(guiStack != null ? guiStack.inputClicks() : null), this);
        if (guiStack != null) {
            // the GUI sessions' own events: a window closing and a player leaving
            guiStack.listeners().forEach(listener -> getServer().getPluginManager().registerEvents(listener, this));
        }
        // the open commands (logic.md §6.1): Paper registers commands only inside this lifecycle event, which
        // also fires again on a server reload; the handler reads the guiStack when it runs
        getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS,
                event -> {
                    event.registrar().register("materione", rootCommand.getDescription(), List.of(), rootCommand);
                    if (guiStack != null) {
                        guiStack.openCommands().onCommands(event.registrar());
                    }
                });
        // ECA bridge (runtime-systems §2): rules resolve from the live shadow
        // at event entry, so the listener registers once and never churns
        behavior = new BehaviorService(logic.engine(), pipeline.runtime(), variables);
        scheduledTriggers = new dev.materione.plugin.runtime.behavior.ScheduledTriggerService(
                this, scheduling, behavior, logic.engine(), () -> pipeline.runtime().registries(), diagnostics::publish);
        pipeline.observeSwaps(scheduledTriggers::refreshAfterSwap);
        // commands as content (logic.md section 40): the command tree and its thread hop are the open path's; the
        // gate and the flow are the command runner's. Installed here, in onEnable, so the COMMANDS lifecycle event
        // (which fires after it) registers the documents' names from the built registries.
        if (guiStack != null) {
            guiStack.commandDocuments(
                    new dev.materione.plugin.commands.CommandRuns(
                            getLogger(), () -> pipeline.runtime().registries(),
                            dev.materione.plugin.commands.CommandRuns.over(behavior), logic.engine(),
                            dev.materione.plugin.commands.PlayerNames.server()),
                    () -> dev.materione.plugin.commands.RuntimeCommands.declarations(
                            pipeline.runtime().registries()),
                    () -> dev.materione.plugin.commands.RuntimeCommands.declarations(pipeline.builtRegistries()));
        }
        getServer().getPluginManager().registerEvents(new ItemBehaviorListener(behavior, diagnostics), this);
        // the world events (logic.md section 37): entity hit and kill, player hurt, join, quit, death, respawn;
        // a trigger no rule answers costs one set lookup per event
        getServer().getPluginManager().registerEvents(new dev.materione.plugin.runtime.behavior.WorldEventListener(
                new dev.materione.plugin.runtime.behavior.WorldEvents(
                        behavior, () -> pipeline.runtime().registries(), logic.engine()),
                diagnostics), this);
        // custom-block world runtime (runtime-systems §4): placement index is
        // disposable generated state — rebuilt from chunk scans if lost
        placements = dev.materione.core.storage.PlacementIndex.load(
                storage.generatedDir().resolve("index").resolve("placements.jsonl"));
        customBlocks = new dev.materione.plugin.runtime.blocks.CustomBlockService(
                this, diagnostics, scheduling, pipeline.runtime(), behavior, placements);
        getServer().getPluginManager().registerEvents(customBlocks, this);
        customBlocks.bindProtection(protectionService); // a placement the player did not ask the event path about asks the port
        if (worldVerbs != null) {
            worldVerbs.bindCustomBlocks(customBlocks); // set_block and break_blocks reach Materione blocks through it
        }
        // spawn-area chunks loaded before this listener existed: rebuild any
        // index entries they carry now, straight from chunk-PDC truth (§4.2)
        customBlocks.reconcileLoadedChunks();
        // furniture cluster runtime (runtime-systems §5): entity-carried,
        // so no placement index — roots persist in their chunks
        furniture = new dev.materione.plugin.runtime.furniture.FurnitureService(
                this, diagnostics, scheduling, pipeline.runtime(), behavior);
        furniture.bindProtection(protectionService); // furniture placed or taken up asks the port
        getServer().getPluginManager().registerEvents(furniture, this);
        // Preserve HIGH-priority ordering: the ECA bridge precedes native mechanics.
        mechanics.start();
        // text pipeline (M4 runtime-systems §6): glyph tags in item text,
        // chat, signs, books and anvil renames; the supplier reads the live
        // shadow, so registry swaps apply without listener churn
        dev.materione.platform.text.GlyphText.register(
                () -> pipeline.runtime().registries().view(dev.materione.core.runtime.RuntimeGlyphs.KEY));
        dev.materione.platform.text.GlyphText.registerEffects(
                () -> pipeline.runtime().registries().view(dev.materione.core.runtime.RuntimeEffects.KEY));
        getServer().getPluginManager().registerEvents(
                new dev.materione.plugin.runtime.text.GlyphTextListeners(
                        () -> pipeline.runtime().registries().view(dev.materione.core.runtime.RuntimeGlyphs.KEY),
                        delivery::canRenderGlyphs),
                this);
        dev.materione.plugin.runtime.blocks.PhysicsProbe.enforceOrReport(diagnostics);
    }

    private String disableReason() {
        return probeResult instanceof ProbeResult.Unsupported unsupported
                ? unsupported.reason()
                : "bootstrap failure (see log above)";
    }

    /**
     * Anonymous usage metrics (bStats). Fail-soft: any failure is a warning,
     * never a failed enable. Server owners opt out with {@code enabled: false}
     * in {@code plugins/bStats/config.yml}; the harness and probe servers
     * always do.
     */
    private void startMetrics() {
        try {
            metrics = new Metrics(this, BSTATS_PLUGIN_ID);
            String editorTransport = editorTransportLabel();
            metrics.addCustomChart(new SimplePie("editor_transport", () -> editorTransport));
        } catch (Throwable t) {
            getLogger().warning("bStats metrics unavailable: " + t);
        }
    }

    /**
     * The editor transport this boot was configured with (the bStats chart
     * value). Mirrors {@code EditorTransportService}: anything but "local" is
     * the cloud relay.
     */
    private String editorTransportLabel() {
        if (settings == null) {
            return "unknown";
        }
        if (!settings.getBoolean("editor_enabled", true)) {
            return "disabled";
        }
        String mode = settings.getString("editor_mode", "cloud");
        return "local".equalsIgnoreCase(mode) ? "local" : "cloud";
    }
}
