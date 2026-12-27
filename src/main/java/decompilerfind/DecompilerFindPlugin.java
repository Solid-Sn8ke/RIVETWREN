package decompilerfind;

import ghidra.MiscellaneousPluginPackage;
import ghidra.app.decompiler.DecompilerMarginService;
import ghidra.app.plugin.PluginCategoryNames;
import ghidra.app.plugin.ProgramPlugin;
import ghidra.app.services.ProgramManager;
import ghidra.framework.plugintool.PluginInfo;
import ghidra.framework.plugintool.PluginTool;
import ghidra.framework.plugintool.util.PluginStatus;
import ghidra.program.model.listing.Program;

/** Entry point: one independent dockable provider per tool. */
@PluginInfo(
    status = PluginStatus.RELEASED,
    packageName = MiscellaneousPluginPackage.NAME,
    category = PluginCategoryNames.SEARCH,
    shortDescription = "RIVETWREN: Decompiler Find",
    description = "Search the displayed function in the primary Decompiler. " +
        "Window > Decompiler Find: Enter for next, Shift+Enter for previous, Down for results. " +
        "Match case and Whole word are optional.",
    servicesRequired = { DecompilerMarginService.class, ProgramManager.class }
)
public final class DecompilerFindPlugin extends ProgramPlugin {
    private FindProvider provider;

    public DecompilerFindPlugin(PluginTool tool) {
        super(tool);
    }

    @Override
    protected void init() {
        super.init();
        var primary = tool.getService(DecompilerMarginService.class).getDecompilerPanel();
        provider = new FindProvider(tool, getName(), primary, tool.getService(ProgramManager.class));
        provider.addToTool();
    }

    @Override
    protected void programActivated(Program program) {
        if (provider != null) {
            provider.refresh();
        }
    }

    @Override
    protected void programDeactivated(Program program) {
        if (provider != null) {
            provider.forgetProgram();
        }
    }

    @Override
    protected void dispose() {
        if (provider != null) {
            provider.shutdown();
            provider = null;
        }
        super.dispose();
    }
}
