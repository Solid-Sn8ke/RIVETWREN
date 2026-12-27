package decompilerfind;

import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;

import docking.DockingUtils;
import docking.WindowPosition;
import docking.action.KeyBindingData;
import docking.widgets.EventTrigger;
import docking.widgets.fieldpanel.LayoutModel;
import docking.widgets.fieldpanel.field.Field;
import docking.widgets.fieldpanel.listener.FieldSelectionListener;
import docking.widgets.fieldpanel.listener.IndexMapper;
import docking.widgets.fieldpanel.listener.LayoutModelListener;
import docking.widgets.fieldpanel.support.FieldLocation;
import docking.widgets.fieldpanel.support.FieldSelection;
import ghidra.app.decompiler.component.DecompileData;
import ghidra.app.decompiler.component.DecompilerPanel;
import ghidra.app.services.ProgramManager;
import ghidra.framework.plugintool.ComponentProviderAdapter;
import ghidra.framework.plugintool.PluginTool;
import ghidra.util.Msg;

/** Coordinates the displayed model and a separate provider. State belongs to the Swing EDT. */
final class FindProvider extends ComponentProviderAdapter implements LayoutModelListener {
    private final DecompilerPanel panel;
    private final ProgramManager programs;
    private final LayoutModel layout;
    private final FindBar bar;
    private final Timer debounce = new Timer(80, e -> scan());
    private final HierarchyListener visibility = e -> {
        if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
            refresh();
        }
    };

    private boolean shown;
    private boolean disposed;
    private SwingWorker<Matches, Void> worker;
    private DecompileData document;
    private Matches matches;
    private int current = -1;
    private FieldSelection ownedMark;
    // Any subsequent write, even an equal selection by the user, ends our ownership.
    private final FieldSelectionListener yieldSelection = (selection, trigger) -> ownedMark = null;
    // Multiple Return presses during a scan collapse to one destination, not one step.
    // 0 is the first match; -1 counts back from the end when the count becomes known.
    private Integer pendingIndex;

    FindProvider(PluginTool tool, String owner, DecompilerPanel panel, ProgramManager programs) {
        super(tool, "Decompiler Find", owner);
        this.panel = panel;
        this.programs = programs;
        layout = panel.getFieldPanel().getLayoutModel();
        bar = new FindBar(this::refresh, this::move, this::dismiss, this::browse, this::choose);
        debounce.setRepeats(false);
        setDefaultFocusComponent(bar.query);
        setDefaultWindowPosition(WindowPosition.BOTTOM);
        setKeyBinding(new KeyBindingData(KeyEvent.VK_F, DockingUtils.CONTROL_KEY_MODIFIER_MASK |
            InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
    }

    @Override public JComponent getComponent() { return bar; }

    @Override
    public void componentShown() {
        if (shown || disposed) {
            return;
        }
        shown = true;
        layout.addLayoutModelListener(this);
        panel.getFieldPanel().addFieldSelectionListener(yieldSelection);
        panel.addHierarchyListener(visibility);
        refresh();
    }

    @Override
    public void componentHidden() {
        if (!shown) {
            return;
        }
        shown = false;
        layout.removeLayoutModelListener(this);
        panel.getFieldPanel().removeFieldSelectionListener(yieldSelection);
        panel.removeHierarchyListener(visibility);
        reset();
    }

    private void dismiss() {
        closeComponent();
        if (panel.isShowing()) {
            SwingUtilities.invokeLater(() -> panel.getFieldPanel().requestFocusInWindow());
        }
    }

    void shutdown() {
        disposed = true;
        componentHidden();
        removeFromTool();
    }

    void forgetProgram() {
        bar.query.setText("");
        refresh();
    }

    @Override public void modelSizeChanged(IndexMapper mapper) { refresh(); }
    @Override public void dataChanged(BigInteger start, BigInteger end) { refresh(); }

    private void reset() {
        debounce.stop();
        if (worker != null) {
            var old = worker;
            worker = null;
            old.cancel(true);
        }
        matches = null;
        document = null;
        current = -1;
        pendingIndex = null;
        bar.discardResults(shown && !disposed);
        clearMark();
    }

    /** A layout can show an error string, or the previous program while a new one is opening. */
    private String unavailable() {
        var program = programs.getCurrentProgram();
        if (program == null || program.isClosed()) {
            return "No active program";
        }
        if (!panel.isShowing()) {
            return "Open Decompiler";
        }
        var controller = panel.getController();
        if (controller.isDecompiling()) {
            return "Decompiling…";
        }
        var data = controller.getDecompileData();
        if (data == null || data.getProgram() != program || data.getFunction() == null ||
                !data.hasDecompileResults()) {
            return "No function";
        }
        return bar.query.getText().isEmpty() ? "Type to find" : null;
    }

    void refresh() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::refresh);
            return;
        }
        if (!shown || disposed) {
            return;
        }
        reset();
        String reason = unavailable();
        bar.report(reason == null ? "Searching…" : reason, false);
        if (reason == null || panel.isShowing() && panel.getController().isDecompiling()) {
            debounce.restart();
        }
    }

    private void scan() {
        if (!shown || disposed) {
            return;
        }
        if (unavailable() != null) {
            refresh();
            return;
        }
        document = panel.getController().getDecompileData();
        // Only detached, immutable text leaves the EDT. Never re-decompile or search a listing.
        List<String> lines = panel.getFields().stream().map(FindProvider::visibleText).toList();
        String query = bar.query.getText();
        boolean sensitive = bar.matchCase.isSelected();
        boolean wholeWord = bar.wholeWord.isSelected();
        worker = new SwingWorker<>() {
            @Override protected Matches doInBackground() {
                return Matches.find(lines, query, sensitive, wholeWord);
            }

            @Override protected void done() {
                if (worker != this) {
                    return; // Superseded by a layout, query, visibility or program change.
                }
                worker = null;
                if (!stillCurrent()) {
                    refresh();
                    return;
                }
                try {
                    matches = get();
                    int count = matches.size();
                    bar.report(count + (count == 1 ? " match" : " matches"), count > 0);
                    Integer requested = pendingIndex;
                    pendingIndex = null;
                    if (requested != null && count > 0) {
                        navigate(Math.floorMod(requested, count));
                    }
                }
                catch (CancellationException ignored) {
                    // Normal when a newer request took precedence.
                }
                catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    bar.report("Search interrupted", false);
                }
                catch (ExecutionException ex) {
                    Msg.warn(FindProvider.this, "Unable to search the current display", ex.getCause());
                    bar.report("Search unavailable", false);
                }
            }
        };
        worker.execute();
    }

    private static String visibleText(Field field) {
        String text = field.getText();
        if (!field.isClipped()) {
            return text;
        }
        // Very long lines can have a non-addressable tail beyond the last rendered row.
        int row = field.getNumRows() - 1;
        if (row < 0) {
            return "";
        }
        int end = field.screenLocationToTextOffset(row, Math.max(0, field.getNumCols(row) - 1));
        return text.substring(0, Math.min(end, text.length()));
    }

    private boolean stillCurrent() {
        return shown && !disposed && unavailable() == null &&
            document == panel.getController().getDecompileData();
    }

    private void move(boolean forward) {
        if (!shown || disposed) {
            return;
        }
        if (matches == null) {
            // Enter may arrive between typing the last letter and finishing the scan.
            if (unavailable() == null && (debounce.isRunning() || worker != null)) {
                if (pendingIndex == null) {
                    pendingIndex = forward ? 0 : -1;
                }
                else {
                    pendingIndex += forward ? 1 : -1;
                }
            }
            return;
        }
        if (!stillCurrent()) {
            refresh();
            return;
        }
        int index = matches.step(current, forward);
        if (index >= 0) {
            navigate(index);
        }
    }

    private void browse() {
        if (matches == null || matches.size() == 0) {
            return;
        }
        if (!stillCurrent()) {
            refresh();
            return;
        }
        bar.browse(matches, current);
    }

    private void choose(Matches source, int index) {
        // A queued activation is meaningful only in the exact snapshot it came from.
        if (source == matches && source != null && index >= 0 && index < source.size()) {
            navigate(index);
        }
    }

    private void navigate(int index) {
        Matches source = matches;
        if (source == null || !stillCurrent()) {
            refresh();
            return;
        }
        var hit = source.get(index);
        var displayed = panel.getFields();
        if (hit.line() >= displayed.size() || !source.sameLine(hit.line(), visibleText(displayed.get(hit.line())))) {
            refresh();
            return;
        }
        Field line = displayed.get(hit.line());
        var first = line.textOffsetToScreenLocation(hit.start());
        var last = line.textOffsetToScreenLocation(hit.end() - 1);
        var start = new FieldLocation(hit.line(), 0, first.row(), first.col());
        var end = new FieldLocation(hit.line(), 0, last.row(), last.col() + 1);
        clearMark();
        if (matches != source) {
            return;
        }
        panel.setCursorPosition(start);
        if (matches != source) {
            return; // a synchronous host notification invalidated this view
        }
        var fields = panel.getFieldPanel();
        // The field highlight layer colors whole fields, not substrings. Use the native
        // text selection only when free, with no GUI selection event sent to the Listing.
        if (fields.getSelection().isEmpty()) {
            FieldSelection range = new FieldSelection();
            range.addRange(start, end);
            fields.setSelection(range, EventTrigger.API_CALL);
            ownedMark = range; // listeners run synchronously before this assignment
        }
        if (matches == source) {
            current = index;
            bar.showMatch(current, source.size(), hit);
        }
    }

    private void clearMark() {
        if (ownedMark != null) {
            var fields = panel.getFieldPanel();
            if (ownedMark.equals(fields.getSelection())) {
                fields.setSelection(new FieldSelection(), EventTrigger.API_CALL);
            }
            ownedMark = null;
        }
    }
}