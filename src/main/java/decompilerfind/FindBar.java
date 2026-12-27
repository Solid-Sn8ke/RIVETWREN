package decompilerfind;

import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import docking.widgets.checkbox.GCheckBox;

/** Local focus and commands for two inline views of one dockable provider. */
final class FindBar extends JPanel {
    private static final String HINT = "Literal text. Enter: next. Shift+Enter: previous. " +
        "Down: results. Escape: close.";
    private static final String SEARCH = "search";
    private static final String RESULTS = "results";
    private final CardLayout pages = new CardLayout();
    private final SearchStrip strip = new SearchStrip();
    private final MatchBrowser browser;
    final JTextField query = strip.query;
    final GCheckBox matchCase = strip.matchCase;
    final GCheckBox wholeWord = strip.wholeWord;
    private record QueryRange(int anchor, int lead) {}
    private QueryRange savedRange;

    FindBar(Runnable edited, Consumer<Boolean> move, Runnable close, Runnable browse,
            BiConsumer<Matches, Integer> choose) {
        setLayout(pages);
        setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        browser = new MatchBrowser(() -> returnToQuery(true), (source, index) -> {
            returnToQuery(true);
            choose.accept(source, index);
        });
        add(strip, SEARCH);
        add(browser, RESULTS);
        query.setName("Find text");
        query.setToolTipText(HINT);
        query.getAccessibleContext().setAccessibleName("Find in the primary Decompiler");
        describe(matchCase, "Match case", KeyEvent.VK_C, "Require matching upper and lower case");
        describe(wholeWord, "Whole word", KeyEvent.VK_W,
            "Do not split words. Letters, digits, underscores and combining marks belong together.");
        describe(strip.previous, "Previous", KeyEvent.VK_P, "Previous match (Shift+Enter in Find)");
        describe(strip.next, "Next", KeyEvent.VK_N, "Next match (Enter in Find)");
        describe(strip.results, "Results", KeyEvent.VK_R, "Preview matching lines (Down in Find)");
        describe(strip.clear, "Clear", KeyEvent.VK_L, "Clear the text and keep both options");
        describe(strip.reset, "Reset", KeyEvent.VK_T, "Clear the text and turn off both options");

        query.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() {
                savedRange = null;
                edited.run();
            }
            @Override public void insertUpdate(DocumentEvent e) { changed(); }
            @Override public void removeUpdate(DocumentEvent e) { changed(); }
            @Override public void changedUpdate(DocumentEvent e) { changed(); }
        });
        query.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { restoreRange(); }
        });
        matchCase.addActionListener(e -> edited.run());
        wholeWord.addActionListener(e -> edited.run());
        strip.next.addActionListener(e -> move.accept(true));
        strip.previous.addActionListener(e -> move.accept(false));
        strip.results.addActionListener(e -> browse.run());
        strip.clear.addActionListener(e -> clear(false, edited));
        strip.reset.addActionListener(e -> clear(true, edited));
        bind(query, KeyEvent.VK_ENTER, 0, "Next match", () -> move.accept(true));
        bind(query, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK, "Previous match", () -> move.accept(false));
        bind(query, KeyEvent.VK_DOWN, 0, "Browse results", browse);
        // The host processes tool actions ahead of ancestor maps. Bind only our own controls.
        for (JComponent c : new JComponent[] { query, matchCase, strip.previous, strip.next,
                wholeWord, strip.results, strip.clear, strip.reset, strip.more }) {
            bind(c, KeyEvent.VK_ESCAPE, 0, "Leave Find", () -> {
                if (strip.inOptions()) {
                    strip.showQuery(true);
                }
                else {
                    close.run();
                }
            });
        }
        report("Type to find", false);
    }

    @Override public Dimension getPreferredSize() {
        Dimension size = strip.getPreferredSize();
        return new Dimension(size.width + getInsets().left + getInsets().right, size.height);
    }

    static void describe(AbstractButton control, String name, int mnemonic, String hint) {
        control.setName(name);
        control.setMnemonic(mnemonic);
        control.setToolTipText(hint);
        control.getAccessibleContext().setAccessibleName(name);
        control.getAccessibleContext().setAccessibleDescription(hint);
    }

    static void bind(JComponent target, int key, int mask, String name, Runnable action) {
        target.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, mask), name);
        target.getActionMap().put(name, new AbstractAction(name) {
            @Override public void actionPerformed(ActionEvent event) { action.run(); }
        });
    }

    private void clear(boolean reset, Runnable edited) {
        savedRange = null;
        if (reset) {
            matchCase.setSelected(false);
            wholeWord.setSelected(false);
        }
        if (query.getDocument().getLength() == 0) {
            // Neither setSelected nor clearing an already empty field sends an ActionEvent.
            // Refresh even then, so Reset also clears the compact filter indicator and hints.
            edited.run();
        }
        else {
            query.setText("");
        }
        strip.showQuery(true);
    }

    void browse(Matches source, int current) {
        if (isShowing() && !browser.isVisible() && source.size() > 0) {
            var caret = query.getCaret();
            savedRange = new QueryRange(caret.getMark(), caret.getDot());
            pages.show(this, RESULTS);
            browser.open(source, current);
        }
    }

    private void restoreRange() {
        QueryRange range = savedRange;
        savedRange = null;
        if (range != null && !browser.isVisible()) {
            var caret = query.getCaret();
            caret.setDot(range.anchor());
            caret.moveDot(range.lead());
        }
    }

    private void returnToQuery(boolean focus) {
        if (!focus) {
            savedRange = null;
        }
        browser.release();
        pages.show(this, SEARCH);
        strip.showQuery(focus);
        if (query.isFocusOwner()) {
            restoreRange();
        }
        else if (savedRange != null) {
            // Do not carry a failed focus request into an unrelated later click.
            QueryRange request = savedRange;
            SwingUtilities.invokeLater(() -> {
                if (savedRange == request && !browser.isVisible()) {
                    restoreRange();
                }
            });
        }
    }

    void discardResults(boolean active) {
        if (browser.isVisible()) {
            var owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            returnToQuery(active && owner != null && SwingUtilities.isDescendingFrom(owner, browser));
        }
        if (!active) {
            savedRange = null;
            strip.showQuery(false);
        }
    }

    void report(String message, boolean navigable) {
        report(message, navigable, null);
    }

    static String location(Matches.Hit hit) {
        return "Line " + (hit.line() + 1) + ", text column " + (hit.start() + 1);
    }

    void showMatch(int index, int count, Matches.Hit hit) {
        report((index + 1) + " of " + count, true, location(hit));
    }

    private void report(String message, boolean navigable, String location) {
        String description = location == null ? message : message + ". " + location;
        strip.status.setText(message);
        strip.status.setToolTipText(location);
        strip.status.getAccessibleContext().setAccessibleName("Find status: " + description);
        String filters = (matchCase.isSelected() ? " Match case on." : "") +
            (wholeWord.isSelected() ? " Whole word on." : "");
        query.getAccessibleContext().setAccessibleDescription(description + "." + filters + " " + HINT);
        strip.previous.setEnabled(navigable);
        strip.next.setEnabled(navigable);
        strip.results.setEnabled(navigable);
        strip.updateOptions();
    }
}
