package fixture;

import java.awt.EventQueue;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import javax.swing.KeyStroke;

import docking.ComponentProvider;
import docking.DockingUtils;
import docking.action.DockingActionIf;
import docking.widgets.fieldpanel.field.Field;
import docking.widgets.search.SearchResults;
import generic.theme.ThemeManager;
import ghidra.GhidraApplicationLayout;
import ghidra.app.decompiler.DecompilerMarginService;
import ghidra.app.decompiler.component.DecompilerFindDialog;
import ghidra.app.decompiler.component.DecompilerPanel;
import ghidra.app.events.ProgramLocationPluginEvent;
import ghidra.app.services.ProgramManager;
import ghidra.base.project.GhidraProject;
import ghidra.framework.Application;
import ghidra.framework.GhidraApplicationConfiguration;
import ghidra.framework.project.tool.GhidraTool;
import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.IntegerDataType;
import ghidra.program.model.listing.Program;
import ghidra.program.util.ProgramLocation;

/** Exercises the stock host only. All Swing calls stay inside this JVM, on its EDT. */
public final class StockCheck {
    @FunctionalInterface
    interface Exercise {
        void test(StockCheck host) throws Exception;
    }

    private static final AtomicReference<Throwable> UNCAUGHT = new AtomicReference<>();
    static final String RIBBON = "Ribbon_" + java.util.stream.IntStream.range(0, 48)
            .mapToObj(i -> "item" + i + "_").collect(Collectors.joining()) + "TailMarker";
    GhidraTool tool;
    ProgramBuilder builder;
    Program program;
    DecompilerPanel panel;
    ComponentProvider primary;
    ProgramManager programs;
    KeyStroke nativeKey;

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    static <T> T edt(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        EventQueue.invokeLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    static void await(String condition, Callable<Boolean> ready) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(18);
        do {
            if (edt(ready)) {
                return;
            }
            Thread.sleep(40);
        } while (System.nanoTime() < limit);
        throw new AssertionError("Timed out: " + condition);
    }

    private void createProgram() throws Exception {
        // Own the program explicitly. The builder-owned GUI cleanup path requires JUnit,
        // which is neither a dependency of this fixture nor shipped with the release.
        builder = new ProgramBuilder("FindFixture", ProgramBuilder._X64, this);
        program = builder.getProgram();
        builder.createMemory("scratch", "0x1000", 0x100);
        // Four inert, never executed functions: return 7; return 42; return 3; return 11.
        builder.setBytes("0x1000", "b8 07 00 00 00 c3", true);
        builder.setBytes("0x1040", "b8 2a 00 00 00 c3", true);
        builder.setBytes("0x1080", "b8 03 00 00 00 c3", true);
        builder.setBytes("0x10c0", "b8 0b 00 00 00 c3", true);
        String abi = program.getCompilerSpec().getDefaultCallingConvention().getName();
        builder.createEmptyFunction("BeaconValue", null, abi, "0x1000", 6, IntegerDataType.dataType);
        builder.createEmptyFunction("PebbleValue", null, abi, "0x1040", 6, IntegerDataType.dataType);
        builder.createFunctionComment("0x1000", "Beacon beacon BEACON. Literal [a+b] in a harmless fixture.");
        builder.createFunctionComment("0x1040", "Pebble pebble. Second constant.");
        builder.createEmptyFunction(RIBBON, null, abi, "0x1080", 6, IntegerDataType.dataType);
        builder.createFunctionComment("0x1080", java.util.stream.IntStream.range(0, 48)
            .mapToObj(i -> "Note for synthetic row " + i).collect(Collectors.joining("\n")));
        builder.createEmptyFunction("LongNote", null, abi, "0x10c0", 6, IntegerDataType.dataType);
        builder.createFunctionComment("0x10c0", "ClipStart" + "z".repeat(4096) + "ClipEnd");
    }

    private void setup(GhidraProject holder) throws Exception {
        edt(() -> {
            tool = new GhidraTool(holder.getProject(), "Synthetic Find test");
            // Names are only for the public plugin loader, not implementation casts or calls.
            tool.addPlugins(List.of("ghidra.app.plugin.core.progmgr.ProgramManagerPlugin",
                "ghidra.app.plugin.core.codebrowser.CodeBrowserPlugin",
                "ghidra.app.plugin.core.decompile.DecompilePlugin"));
            programs = tool.getService(ProgramManager.class);
            panel = tool.getService(DecompilerMarginService.class).getDecompilerPanel();
            primary = tool.getWindowManager().getComponentProvider(panel);
            if (primary == null) {
                primary = tool.getComponentProvider("Decompiler");
            }
            check(primary != null, "No primary Decompiler");
            tool.getToolFrame().setSize(1060, 640);
            primary.setVisible(true);
            tool.setVisible(true);
            check(programs.getCurrentProgram() == null, "Unexpected program on startup");
            System.out.println("PASS primary Decompiler via service; no program at startup");
            return null;
        });
        await("visible primary", panel::isShowing);
    }

    void go(String address) throws Exception {
        edt(() -> {
            ProgramLocation where = new ProgramLocation(program, builder.addr(address));
            tool.firePluginEvent(new ProgramLocationPluginEvent("Fixture", where, program));
            return null;
        });
    }

    void display(String address, String function) throws Exception {
        go(address);
        await("Decompile " + function, () -> {
            var controller = panel.getController();
            return !controller.isDecompiling() && controller.hasDecompileResults() &&
                controller.getProgram() == program && controller.getFunction() != null &&
                controller.getFunction().getName().equals(function);
        });
    }

    String text() {
        return panel.getFields().stream().map(Field::getText).collect(Collectors.joining("\n"));
    }

    KeyStroke findKey() {
        return tool.getLocalActions(primary).stream()
                .filter(a -> a.getName().equals("Find"))
                .map(DockingActionIf::getKeyBinding).findFirst().orElseThrow();
    }

    private void stockSearch() throws Exception {
        edt(() -> {
            String fields = text();
            System.out.println("Stock rendered fields:\n" + fields);
            check(fields.contains("BeaconValue") && fields.contains("return"), "Unexpected fixture");
            check(!fields.contains("PebbleValue"), "Two functions rendered at once");
            nativeKey = findKey();
            check(nativeKey.equals(KeyStroke.getKeyStroke(KeyEvent.VK_F,
                DockingUtils.CONTROL_KEY_MODIFIER_MASK)), "Unexpected native Find key");
            DecompilerFindDialog stock = new DecompilerFindDialog(panel);
            try {
                check(!stock.isModal(), "Expected a modeless Find dialog");
                SearchResults matches = stock.getSearcher().searchAll("bEaCoN", false);
                try {
                    int count = matches.getLocations().size();
                    check(count == 4, "Expected 4 case-insensitive matches, got " + count);
                    System.out.println("PASS stock Find: " + nativeKey + ", modeless, mixed case = " + count);
                }
                finally {
                    matches.dispose();
                }
            }
            finally {
                stock.dispose();
            }
            return null;
        });
    }

    void openProgram() throws Exception {
        edt(() -> {
            programs.openProgram(program);
            return null;
        });
        display("0x1000", "BeaconValue");
    }

    private void run(Path runtime, Path profile, Exercise exercise) throws Exception {
        Path local = Path.of("").toRealPath();
        check(runtime.toRealPath().startsWith(local) && profile.toRealPath().startsWith(local),
            "Test must run in a private work tree");
        check(Path.of(System.getProperty("user.home")).toRealPath().equals(profile), "Unexpected home");
        GhidraApplicationLayout layout = new GhidraApplicationLayout(runtime.toFile());
        for (var dir : List.of(layout.getUserTempDir(), layout.getUserSettingsDir(), layout.getUserCacheDir())) {
            check(dir.toPath().toAbsolutePath().normalize().startsWith(profile), "Profile escaped: " + dir);
        }
        GhidraApplicationConfiguration config = new GhidraApplicationConfiguration();
        config.setShowSplashScreen(false); // Embedded UI test, no front end, no user preferences to migrate.
        Application.initializeApplication(layout, config);
        check(Application.getApplicationVersion().equals("12.2") &&
            Application.getApplicationReleaseName().equals("PUBLIC"), "Wrong host");
        var nativeFile = Application.getOSFile("Decompiler", "decompile").toPath().toRealPath();
        check(nativeFile.startsWith(runtime) && Files.isExecutable(nativeFile), "Unexpected native binary");
        System.out.println("HOST " + Application.getApplicationVersion() + " " + Application.getApplicationReleaseName()
            + ", Java " + System.getProperty("java.version") + ", " + ThemeManager.getInstance().getActiveTheme().getName());
        System.out.println("Native: " + nativeFile + "\nSettings: " + Application.getUserSettingsDirectory()
            + "\nCache: " + Application.getUserCacheDirectory() + "\nTemp: " + Application.getUserTempDirectory());
        Path projects = Files.createDirectory(profile.resolve("fixture-projects"));
        GhidraProject holder = GhidraProject.createProject(projects.toString(), "OnlyFixture", true);
        try {
            setup(holder);
            createProgram();
            exercise.test(this);
        }
        finally {
            edt(() -> {
                if (programs != null && program != null && programs.getCurrentProgram() != null) {
                    programs.closeProgram(program, true);
                }
                if (tool != null) {
                    tool.dispose();
                }
                return null;
            });
            if (builder != null) {
                builder.dispose();
                program.flushEvents();
                edt(() -> null);
                program.release(this);
                check(program.isClosed(), "Program still in use");
            }
            holder.close();
        }
        check(UNCAUGHT.get() == null, "Uncaught failure: " + UNCAUGHT.get());
        System.out.println("PASS fixture closed");
    }

    static void launch(String[] args, Exercise exercise) {
        Thread.setDefaultUncaughtExceptionHandler((t, failure) -> {
            failure.printStackTrace();
            UNCAUGHT.compareAndSet(null, failure);
        });
        try {
            new StockCheck().run(Path.of(args[0]), Path.of(args[1]), exercise);
            System.exit(0);
        }
        catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    public static void main(String[] args) {
        launch(args, host -> {
            host.openProgram();
            host.stockSearch();
            host.display("0x1040", "PebbleValue");
            edt(() -> {
                check(host.text().contains("PebbleValue") && !host.text().contains("Beacon"), "Stale fields");
                System.out.println("PASS second native function:\n" + host.text());
                return null;
            });
        });
    }
}