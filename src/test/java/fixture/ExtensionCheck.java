package fixture;

import static fixture.StockCheck.*;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import docking.ComponentProvider;
import docking.DefaultActionContext;
import docking.DockingUtils;
import docking.action.DockingActionIf;
import docking.widgets.fieldpanel.support.FieldLocation;
import docking.widgets.fieldpanel.support.FieldSelection;
import ghidra.app.services.CodeViewerService;
import ghidra.framework.plugintool.Plugin;
import ghidra.util.classfinder.ClassSearcher;
import ghidra.util.extensions.ExtensionUtils;

/** Black-box checks: the packaged JAR, not a second copy of the plugin classes, is on the classpath. */
public final class ExtensionCheck {
    private static final String PLUGIN = "decompilerfind.DecompilerFindPlugin";
    private static final String NAME = "Decompiler Find";
    private final StockCheck host;
    private final boolean focusedKeys;
    private DockingActionIf show;
    private ComponentProvider bar;
    private JTextField query;
    private JLabel status;
    private JCheckBox matchCase;
    private JCheckBox wholeWord;
    private AbstractButton results;
    private AbstractButton clear;
    private AbstractButton reset;
    private AbstractButton back;
    private AbstractButton go;
    private JList<?> list;
    private AbstractButton next;
    private AbstractButton previous;

    private ExtensionCheck(StockCheck host, boolean focusedKeys) {
        this.host = host;
        this.focusedKeys = focusedKeys;
    }

    private static Stream<Component> tree(Component root) {
        Stream<Component> children = root instanceof Container container
            ? Arrays.stream(container.getComponents()).flatMap(ExtensionCheck::tree) : Stream.empty();
        return Stream.concat(Stream.of(root), children);
    }

    private <T extends Component> T control(String name, Class<T> type) {
        return tree(bar.getComponent()).filter(c -> name.equals(c.getName())).map(type::cast)
                .findFirst().orElseThrow(() -> new AssertionError("Missing control " + name));
    }

    private void expect(String message, boolean enabled) throws Exception {
        try {
            await("status = " + message, () -> message.equals(status.getText()) &&
                enabled == next.isEnabled() && enabled == previous.isEnabled() &&
                enabled == results.isEnabled());
        }
        catch (AssertionError e) {
            throw new AssertionError("Expected: " + message + "; actual: " + edt(status::getText), e);
        }
        System.out.println("PASS " + message + "; navigation " + (enabled ? "enabled" : "disabled"));
    }

    private Plugin plugin() {
        return host.tool.getManagedPlugins().stream().filter(p -> p.getClass().getName().equals(PLUGIN))
            .findFirst().orElseThrow();
    }

    private void load(File zip) throws Exception {
        var details = ExtensionUtils.getExtension(zip, true);
        check(ExtensionUtils.isExtension(zip) && details != null &&
            "GhidraDecompilerFind".equals(details.getName()) && "12.2".equals(details.getVersion()),
            "Host rejected package metadata");
        check(!details.isInstalled(), "Extension was not supposed to be installed");
        System.out.println("PASS Ghidra ExtensionUtils recognizes ZIP name and version, not installed");
        check(ClassSearcher.getClasses(Plugin.class).stream().anyMatch(p -> p.getName().equals(PLUGIN)),
            "Ghidra did not discover the packaged DecompilerFindPlugin");
        if (focusedKeys) {
            // Only ask the test window for normal focus. Never drive the desktop.
            edt(() -> {
                host.tool.getToolFrame().requestFocus();
                host.primary.requestFocus();
                return null;
            });
            await("initial fixture focus", () -> KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .getFocusOwner() != null);
            System.out.println("Keys: in-process focused KeyEvents; no system keystrokes");
        }
        else {
            System.out.println("Keys: KeyEvents through SwingUtilities.processKeyBindings; no OS focus or global keys");
        }
        edt(() -> {
            host.nativeKey = host.findKey();
            KeyStroke shortcut = KeyStroke.getKeyStroke(KeyEvent.VK_F, DockingUtils.CONTROL_KEY_MODIFIER_MASK |
                InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
            check(host.tool.getAllActions().stream().noneMatch(a -> shortcut.equals(a.getKeyBinding())),
                "Existing tool action conflict");
            host.tool.addPlugin(PLUGIN);
            bar = host.tool.getComponentProvider(NAME);
            check(bar != null && !bar.isVisible(), "Expected initially hidden provider");
            Plugin loaded = plugin();
            var candidates = host.tool.getAllActions().stream().filter(a -> NAME.equals(a.getName()) &&
                shortcut.equals(a.getKeyBinding())).toList();
            System.out.println("Registered actions: " + candidates.stream().map(a -> a.getFullName()).toList());
            show = candidates.stream().filter(a -> loaded.getName().equals(a.getOwner()))
                .findFirst().orElseThrow();
            show.actionPerformed(new DefaultActionContext(host.primary));
            query = control("Find text", JTextField.class);
            status = control("Find status", JLabel.class);
            matchCase = control("Match case", JCheckBox.class);
            wholeWord = control("Whole word", JCheckBox.class);
            results = control("Results", AbstractButton.class);
            clear = control("Clear", AbstractButton.class);
            reset = control("Reset", AbstractButton.class);
            list = control("Match list", JList.class);
            back = control("Back", AbstractButton.class);
            go = control("Go", AbstractButton.class);
            next = control("Next", AbstractButton.class);
            previous = control("Previous", AbstractButton.class);
            check(!matchCase.isSelected(), "Expected insensitive by default");
            check(!wholeWord.isSelected() && !list.isShowing(), "Expected a plain substring search");
            check(host.nativeKey.equals(host.findKey()), "Stock Find changed");
            System.out.println("PASS plugin discovered, Window action: " + shortcut + "; original: " + host.findKey());
            return null;
        });
        await("bar showing", () -> bar.getComponent().isShowing());
        expect("No active program", false);
        if (focusedKeys) {
            await("default focus in search field", query::isFocusOwner);
            System.out.println("PASS default focus in query");
        }
        checkFit();
        edt(() -> {
            query.setText("inactive");
            dispatch(query, KeyEvent.VK_ENTER, 0);
            dispatch(query, KeyEvent.VK_DOWN, 0);
            check(!list.isShowing() && !results.isEnabled(), "Unexpected list without a program");
            check("No active program".equals(status.getText()) && !next.isEnabled(),
                "A query with no open program enabled navigation");
            query.setText("");
            System.out.println("PASS typing and Return without any program");
            check(tree(bar.getComponent()).anyMatch(c -> c instanceof JLabel label &&
                    label.getLabelFor() == query), "Missing label association");
            check(query.getAccessibleContext().getAccessibleDescription().contains("Shift+Enter"),
                "Missing keyboard hint");
            check(control("Find help", JLabel.class).getText().contains("Enter"), "No inline key hints");
            for (var c : List.of(query, status, matchCase, previous, next, wholeWord, results,
                    clear, reset, list, back, go)) {
                check(!c.getAccessibleContext().getAccessibleName().isBlank(), "Missing accessible name");
                check(c == status || c.isFocusable(), "Not focusable: " + c.getName());
            }
            check(query.getForeground().equals(UIManager.getColor("TextField.foreground")),
                "Search field does not inherit theme foreground");
            check(status.getForeground().equals(UIManager.getColor("Label.foreground")),
                "Status does not inherit theme foreground");
            System.out.println("PASS labels, field hints, focusability, theme foregrounds");
            return null;
        });
    }

    private void checkFit() throws Exception {
        edt(() -> {
            var container = bar.getComponent();
            var visible = container.getVisibleRect();
            System.out.println("Bar bounds " + visible + "; preferred " + container.getPreferredSize());
            for (var c : List.of(query, status, matchCase, previous, next)) {
                var bounds = javax.swing.SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), container);
                check(visible.contains(bounds) && c.getWidth() > 0 && c.getHeight() >= c.getPreferredSize().height,
                    "Clipped " + c.getName() + ": " + bounds + "; preferred " + c.getPreferredSize());
            }
            check(query.getWidth() >= 90, "Search field collapsed: " + query.getWidth());
            var cycle = query.getFocusCycleRootAncestor();
            var order = cycle.getFocusTraversalPolicy();
            check(order.getComponentAfter(cycle, query) == matchCase, "Unexpected traversal after query");
            if (previous.isEnabled()) {
                check(order.getComponentAfter(cycle, matchCase) == previous &&
                    order.getComponentAfter(cycle, previous) == next, "Unexpected navigation tab order");
            }
            for (var c : List.of(previous, next, matchCase)) {
                check(c.getName().equals(c.getAccessibleContext().getAccessibleName()),
                    "Full name not available for " + c.getName());
            }
            System.out.println("PASS controls fit in dock and tab order is correct; field width " + query.getWidth());
            return null;
        });
    }

    private void key(int code, int modifiers) throws Exception {
        if (focusedKeys) {
            edt(() -> { query.requestFocusInWindow(); return null; });
            await("query has focus", query::isFocusOwner);
        }
        edt(() -> { dispatch(query, code, modifiers); return null; });
    }

    private void dispatch(JComponent component, int code, int modifiers) {
        check(component.isEnabled() && component.isShowing(), "Inactive test control");
        boolean handled = false;
        for (int event : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            var key = new KeyEvent(component, event, System.currentTimeMillis(), modifiers,
                code, KeyEvent.CHAR_UNDEFINED);
            if (focusedKeys) {
                check(component.isFocusOwner(), "Refusing a key outside the focused test control");
                KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(key);
                handled = true;
            }
            else {
                // Use the real WHEN_FOCUSED map when a test session has no window focus.
                var stroke = KeyStroke.getKeyStrokeForEvent(key);
                if (component.getInputMap().get(stroke) != null) {
                    handled |= SwingUtilities.processKeyBindings(key);
                }
            }
        }
        check(handled, "No enabled key binding for " + KeyStroke.getKeyStroke(code, modifiers));
    }

    private void at(String count, String text, String occurrence) throws Exception {
        expect(count, true);
        edt(() -> {
            var fields = host.panel.getFields();
            FieldLocation pos = host.panel.getCursorPosition();
            var line = fields.get(pos.getIndex().intValueExact());
            int start = line.screenLocationToTextOffset(pos.getRow(), pos.getCol());
            check(line.getText().contains(occurrence) && line.getText().startsWith(text, start),
                "Wrong location " + pos + " in " + line.getText());
            check(host.panel.getFieldPanel().isLocationVisible(pos), "Result was not scrolled into view");
            String location = "Line " + (pos.getIndex().intValueExact() + 1) + ", text column " + (start + 1);
            check(location.equals(status.getToolTipText()) &&
                query.getAccessibleContext().getAccessibleDescription().contains(location),
                "Match position missing from status tooltip or accessible description: " + location);
            var mark = host.panel.getFieldPanel().getSelection();
            check(host.panel.getFieldPanel().getHighlight().isEmpty(), "Host field highlights were used");
            check(text.equals(host.panel.getSelectedText()), "Selected text is not the current result");
            check(mark.getNumRanges() == 1 && mark.getFieldRange(0).getStart().equals(pos),
                "Precise active highlight missing: " + mark);
            var end = mark.getFieldRange(0).getEnd();
            check(line.screenLocationToTextOffset(end.getRow(), end.getCol()) == start + text.length(),
                "Wrong end of highlight");
            check(!Arrays.stream(Window.getWindows()).anyMatch(w -> w instanceof Dialog && w.isShowing()),
                "Unexpected dialog appeared");
            System.out.printf("  %s: field %s, row:col %d:%d to %d:%d (exclusive); visible, no dialog%n",
                text, pos.getIndex(), pos.getRow(), pos.getCol(), end.getRow(), end.getCol());
            return null;
        });
    }

    private void preview(int index) throws Exception {
        await("preview row " + index, () -> list.isShowing() && list.getSelectedIndex() == index &&
            (!focusedKeys || list.isFocusOwner()) && list.getFirstVisibleIndex() <= index &&
            list.getLastVisibleIndex() >= index);
    }

    private void listKey(int code) throws Exception {
        edt(() -> { dispatch(list, code, 0); return null; });
    }

    private void backInQuery() throws Exception {
        await("query restored", () -> query.isShowing() && !list.isShowing() &&
            (!focusedKeys || query.isFocusOwner()));
    }

    private void enhancements() throws Exception {
        edt(() -> { query.setText("beacon"); return null; });
        expect("4 matches", true);
        edt(() -> { wholeWord.doClick(0); return null; });
        expect("3 matches", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 3", "Beacon", "/*");
        edt(() -> { query.select(1, 4); return null; });
        var cursor = edt(() -> new FieldLocation(host.panel.getCursorPosition()));
        key(KeyEvent.VK_DOWN, 0);
        preview(0);
        edt(() -> {
            var rows = list.getModel();
            check(rows.getSize() == 3 && rows.getElementAt(0).toString().contains("‹Beacon›") &&
                rows.getElementAt(1).toString().contains("‹beacon›") &&
                rows.getElementAt(2).toString().contains("‹BEACON›"), "Wrong contexts");
            check(list.getAccessibleContext().getAccessibleDescription().contains("Enter"),
                "List needs a keyboard description");
            return null;
        });
        listKey(KeyEvent.VK_UP);
        preview(2);
        listKey(KeyEvent.VK_DOWN);
        preview(0);
        listKey(KeyEvent.VK_END);
        preview(2);
        listKey(KeyEvent.VK_HOME);
        preview(0);
        listKey(KeyEvent.VK_DOWN);
        preview(1);
        at("1 of 3", "Beacon", "/*");
        listKey(KeyEvent.VK_ESCAPE);
        backInQuery();
        edt(() -> {
            check(cursor.equals(host.panel.getCursorPosition()), "Preview moved Decompiler cursor");
            check("eac".equals(query.getSelectedText()), "Preview changed query selection");
            results.doClick(0);
            return null;
        });
        preview(0);
        listKey(KeyEvent.VK_DOWN);
        listKey(KeyEvent.VK_ENTER);
        backInQuery();
        at("2 of 3", "beacon", "/*");
        key(KeyEvent.VK_DOWN, 0);
        preview(1);
        edt(() -> { back.doClick(0); return null; });
        backInQuery();
        key(KeyEvent.VK_ENTER, 0);
        at("3 of 3", "BEACON", "/*");
        edt(() -> { matchCase.doClick(0); return null; });
        expect("1 match", true);
        edt(() -> { clear.doClick(0); return null; });
        backInQuery();
        expect("Type to find", false);
        edt(() -> {
            check(query.getText().isEmpty() && matchCase.isSelected() && wholeWord.isSelected(),
                "Clear did not retain filters");
            check(list.getModel().getSize() == 0 && host.panel.getFieldPanel().getSelection().isEmpty(),
                "Stale row or mark after Clear");
            query.setText("beacon");
            dispatch(query, KeyEvent.VK_ENTER, 0);
            reset.doClick(0);
            return null;
        });
        backInQuery();
        expect("Type to find", false);
        check(edt(() -> !wholeWord.isSelected() && !matchCase.isSelected() && query.getText().isEmpty()),
            "Reset did not restore defaults");
        System.out.println("PASS whole word, context, preview vs. commit, wrapping, focus, Clear and Reset");
    }

    private void navigation() throws Exception {
        edt(() -> {
            query.setText("beacon");
            return null;
        });
        expect("4 matches", true);
        checkFit();
        var before = edt(query::getBounds);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 4", "Beacon", "/*");
        key(KeyEvent.VK_ENTER, 0);
        at("2 of 4", "beacon", "/*");
        edt(() -> {
            check(!focusedKeys || query.isFocusOwner(), "Navigation stole focus");
            check(status.getAccessibleContext().getAccessibleName().contains("2 of 4"),
                "Count not available to accessibility clients");
            return null;
        });
        await("native cursor token highlighted", () -> host.panel.getTokenAtCursor() != null &&
            host.panel.getHighlightController().getCombinedColor(host.panel.getTokenAtCursor()) != null);
        Render.capture(bar.getComponent(), host.panel);
        check(edt(query::getBounds).equals(before), "Search field jumped on navigation");
        System.out.println("PASS stable input bounds and accessible count, logical line and text column");
        key(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
        at("1 of 4", "Beacon", "/*");
        key(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
        at("4 of 4", "Beacon", "BeaconValue");
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 4", "Beacon", "/*");
        if (focusedKeys) {
            key(KeyEvent.VK_TAB, 0);
            await("Tab to Match case", matchCase::isFocusOwner);
            System.out.println("PASS Tab to Match case");
        }
        edt(() -> { dispatch(matchCase, KeyEvent.VK_SPACE, 0); return null; });
        expect("1 match", true);
        System.out.println("PASS Space binding toggles Match case");
        edt(() -> { next.doClick(0); return null; });
        at("1 of 1", "beacon", "/*");
        edt(() -> { query.setText("missing"); return null; });
        expect("0 matches", false);
        var location = edt(() -> new FieldLocation(host.panel.getCursorPosition()));
        key(KeyEvent.VK_ENTER, 0);
        edt(() -> {
            check(location.equals(host.panel.getCursorPosition()), "No-result Return moved the cursor");
            check(status.getToolTipText() == null, "Stale position tooltip");
            check(host.panel.getFieldPanel().getSelection().isEmpty(), "Stale result");
            query.setText("");
            return null;
        });
        expect("Type to find", false);
        key(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
        check(location.equals(edt(host.panel::getCursorPosition)), "Empty-query Return moved the cursor");
        System.out.println("PASS empty and absent queries do not move the cursor");
    }

    private void literalAndLifecycle() throws Exception {
        edt(() -> {
            matchCase.doClick(0);
            query.setText("[a+b]");
            return null;
        });
        expect("1 match", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 1", "[a+b]", "Literal");
        edt(() -> {
            query.setText("return 7;");
            dispatch(query, KeyEvent.VK_ENTER, 0); // intentionally before debounce
            return null;
        });
        at("1 of 1", "return 7;", "return");
        System.out.println("PASS literal metacharacters and immediate Return across token boundaries");
        edt(() -> {
            query.setText("beacon");
            dispatch(query, KeyEvent.VK_ENTER, 0);
            dispatch(query, KeyEvent.VK_ENTER, 0);
            return null;
        });
        at("2 of 4", "beacon", "/*");
        edt(() -> {
            query.setText("BEACON");
            dispatch(query, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
            dispatch(query, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
            return null;
        });
        at("3 of 4", "BEACON", "/*");
        System.out.println("PASS repeated early Return and Shift+Return keep all navigation steps");
        edt(() -> {
            query.setText("stale query");
            dispatch(query, KeyEvent.VK_ENTER, 0);
            query.setText("not the final query");
            query.setText("beacon");
            return null;
        });
        expect("4 matches", true);
        edt(() -> { previous.doClick(0); return null; });
        at("4 of 4", "Beacon", "BeaconValue");
        key(KeyEvent.VK_DOWN, 0);
        preview(3);
        host.display("0x1040", "PebbleValue");
        expect("0 matches", false);
        edt(() -> {
            check(!list.isShowing() && list.getModel().getSize() == 0, "Browser kept an obsolete function");
            check(host.panel.getFieldPanel().getSelection().isEmpty(), "Result crossed functions");
            check(query.getText().equals("beacon"), "Query lost between functions");
            query.setText("pebble");
            return null;
        });
        expect("3 matches", true);
        key(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
        at("3 of 3", "Pebble", "PebbleValue");
        host.display("0x1000", "BeaconValue");
        expect("0 matches", false);
        System.out.println("PASS rapid edits, function switch, reverse-first and cached return");

        var protectedRange = new FieldSelection();
        protectedRange.addRange(new FieldLocation(1, 0, 0, 3), new FieldLocation(1, 0, 0, 6));
        edt(() -> {
            var fields = host.panel.getFieldPanel();
            fields.setHighlight(protectedRange);
            fields.setSelection(protectedRange);
            query.setText("return");
            return null;
        });
        expect("1 match", true);
        key(KeyEvent.VK_DOWN, 0);
        preview(0);
        edt(() -> { go.doClick(0); return null; });
        backInQuery();
        expect("1 of 1", true);
        edt(() -> {
            var fields = host.panel.getFieldPanel();
            check(protectedRange.equals(fields.getSelection()), "Selection overwritten");
            check(protectedRange.equals(fields.getHighlight()), "Another field mark was overwritten");
            fields.clearSelection();
            fields.clearHighlight();
            return null;
        });
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 1", "return", "return");
        edt(() -> {
            var fields = host.panel.getFieldPanel();
            var selected = fields.getSelection();
            fields.setSelection(selected); // Another owner claims an identical range.
            query.setText("Value");
            check(selected.equals(fields.getSelection()), "Re-selected range cleared on edit");
            fields.clearSelection();
            query.setText("return");
            dispatch(query, KeyEvent.VK_ENTER, 0);
            return null;
        });
        at("1 of 1", "return", "return");
        System.out.println("PASS user re-selection of same range takes priority");
        edt(() -> {
            KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
            for (var c : List.of(query, matchCase, previous, next, wholeWord, results, reset, clear,
                    list, back, go)) {
                Object binding = c.getInputMap().get(escape);
                System.out.println("Escape on " + c.getName() + ": " + binding);
                check(binding != null && c.getActionMap().get(binding) != null,
                    "Escape not available at focused-component priority: " + c.getName());
            }
            return null;
        });
        key(KeyEvent.VK_ESCAPE, 0);
        await("Escape hides bar", () -> !bar.isVisible());
        if (focusedKeys) {
            await("Escape restores Decompiler focus", () -> host.panel.getFieldPanel().isFocusOwner());
            System.out.println("PASS Escape returned focus to the Decompiler");
        }
        edt(() -> {
            check(host.panel.getFieldPanel().getSelection().isEmpty(), "Result left after hiding");
            if (focusedKeys) {
                dispatch(host.panel.getFieldPanel(), KeyEvent.VK_F, DockingUtils.CONTROL_KEY_MODIFIER_MASK |
                    InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
            }
            else {
                show.actionPerformed(new DefaultActionContext(host.primary));
            }
            return null;
        });
        await("reopen provider", () -> bar.getComponent().isShowing() && (!focusedKeys || query.isFocusOwner()));
        if (focusedKeys) {
            System.out.println("PASS keyboard shortcut reopened and focused Find");
        }
        expect("1 match", true);
        System.out.println("PASS preexisting selection and mark preserved; Escape and reopen");
        edt(() -> { host.primary.setVisible(false); return null; });
        expect("Open Decompiler", false);
        edt(() -> { host.primary.setVisible(true); return null; });
        expect("1 match", true);
        System.out.println("PASS Decompiler hidden and shown");
    }

    private void noFunctionAndWrap() throws Exception {
        // Location events on Data leave the last decompilation displayed in this host.
        host.go("0x10f0");
        await("listing on data", () -> host.tool.getService(CodeViewerService.class).getCurrentLocation()
            .getAddress().equals(host.builder.addr("0x10f0")));
        edt(() -> { query.setText("BeaconValue"); return null; });
        expect("1 match", true);
        System.out.println("PASS primary Decompiler still searched when Listing moves to data");
        // Explicitly clear this test's display with the documented controller API; program stays open.
        edt(() -> { host.panel.getController().clear(); return null; });
        expect("No function", false);
        edt(() -> {
            query.setText("function"); // must not match the host's placeholder message
            return null;
        });
        expect("No function", false);
        host.display("0x1080", RIBBON);
        edt(() -> { query.setText("synthetic row"); return null; });
        expect("48 matches", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 48", "synthetic row", "row 0");
        var first = edt(() -> new FieldLocation(host.panel.getCursorPosition()));
        key(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
        at("48 of 48", "synthetic row", "row 47");
        key(KeyEvent.VK_DOWN, 0);
        preview(47);
        listKey(KeyEvent.VK_DOWN);
        preview(0);
        listKey(KeyEvent.VK_UP);
        preview(47);
        listKey(KeyEvent.VK_ENTER);
        backInQuery();
        at("48 of 48", "synthetic row", "row 47");
        check(!edt(() -> host.panel.getFieldPanel().isLocationVisible(first)), "Expected real scrolling");
        System.out.println("PASS scrolled beyond the original Decompiler viewport");
        edt(() -> { query.setText("TailMarker"); return null; });
        expect("1 match", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 1", "TailMarker", "Ribbon_");
        String spanning = edt(() -> {
            var pos = host.panel.getCursorPosition();
            var field = host.panel.getFields().get(pos.getIndex().intValueExact());
            check(pos.getRow() > 0, "Long field did not wrap");
            int boundary = field.screenLocationToTextOffset(1, 0);
            return field.getText().substring(boundary - 8, boundary + 9);
        });
        edt(() -> { query.setText(spanning); return null; });
        expect("1 match", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 1", spanning, "Ribbon_");
        var range = edt(() -> host.panel.getFieldPanel().getSelection().getFieldRange(0));
        check(range.getStart().getRow() < range.getEnd().getRow(), "Expected a soft-wrap crossing");
        System.out.println("PASS wrapped-row offsets and one logical match crossing a visual wrap");
        host.display("0x10c0", "LongNote");
        edt(() -> {
            var clipped = host.panel.getFields().stream()
                .filter(field -> field.getText().contains("ClipEnd")).findFirst().orElseThrow();
            System.out.printf("Long comment: %d chars, %d display rows, clipped=%b%n",
                clipped.getText().length(), clipped.getNumRows(), clipped.isClipped());
            check(clipped.isClipped(), "Expected a non-addressable tail in the fixture");
            query.setText("ClipStart");
            return null;
        });
        expect("1 match", true);
        key(KeyEvent.VK_ENTER, 0);
        at("1 of 1", "ClipStart", "ClipStart");
        edt(() -> { query.setText("ClipEnd"); return null; });
        expect("0 matches", false);
        System.out.println("PASS unreachable clipped text not counted");
        host.display("0x1000", "BeaconValue");
        expect("0 matches", false);
    }

    private void narrowDock() throws Exception {
        edt(() -> {
            query.setText("beacon");
            host.tool.getToolFrame().setSize(475, 900);
            return null;
        });
        await("narrow dock", () -> bar.getComponent().getWidth() < 500 && bar.getComponent().getHeight() >= 60);
        expect("4 matches", true);
        checkFit();
        Render.small(bar.getComponent(), "compact");
        edt(() -> { host.tool.getToolFrame().setSize(475, 640); return null; });
        await("shallow dock", () -> bar.getComponent().getHeight() < 60);
        checkFit();
        Render.small(bar.getComponent(), "shallow");
        edt(() -> { host.tool.getToolFrame().setSize(1060, 640); return null; });
        await("normal dock", () -> bar.getComponent().getWidth() > 950);
        checkFit();
        check(edt(() -> "Previous".equals(previous.getText()) && "Next".equals(next.getText()) &&
            "Match case".equals(matchCase.getText())), "Full captions not restored");
        System.out.println("PASS full captions restored after widening the tool");
    }

    private void exercise(File zip) throws Exception {
        load(zip);
        host.openProgram();
        expect("Type to find", false);
        long before = host.program.getModificationNumber();
        var viewer = host.tool.getService(CodeViewerService.class);
        var initial = edt(viewer::getCurrentSelection);
        var location = edt(viewer::getCurrentLocation);
        enhancements();
        navigation();
        check(java.util.Objects.equals(initial, edt(viewer::getCurrentSelection)), "Listing selection changed");
        check(java.util.Objects.equals(location, edt(viewer::getCurrentLocation)), "Listing location changed");
        System.out.println("PASS no navigation or selection broadcast to Listing");
        literalAndLifecycle();
        noFunctionAndWrap();
        narrowDock();
        check(host.program.getModificationNumber() == before, "Program data changed");
        edt(() -> {
            query.setText("beacon");
            check(host.programs.closeProgram(host.program, true), "Failed to close program");
            return null;
        });
        expect("No active program", false);
        edt(() -> {
            check(query.getText().isEmpty(), "Query retained across program close");
            host.tool.removePlugins(List.of(plugin()));
            check(host.tool.getComponentProvider(NAME) == null, "Provider retained");
            check(host.nativeKey.equals(host.findKey()), "Original binding lost on removal");
            System.out.println("PASS program modification counter unchanged, close during pending scan, unload");
            return null;
        });
    }

    public static void main(String[] args) {
        StockCheck.launch(args, host -> new ExtensionCheck(host, args.length == 3).exercise(new File(args[2])));
    }
}