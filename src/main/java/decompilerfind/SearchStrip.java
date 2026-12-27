package decompilerfind;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import docking.widgets.button.GButton;
import docking.widgets.checkbox.GCheckBox;
import docking.widgets.label.GDLabel;
import docking.widgets.label.GLabel;

/** Responsive editor. Keep the same Swing controls (and caret) across layouts. */
final class SearchStrip extends JPanel {
    private static final int GAP = 6;
    private static final String HELP = "Enter next   ·   Shift+Enter previous   ·   ↓ results   ·   Esc close";
    private static final String SHORT_HELP = "Enter next   ·   ⇧Enter previous   ·   ↓ results";
    private static final String OPTIONS_HELP = "Clear keeps options   ·   Reset turns them off   ·   Esc back";

    final JTextField query = new JTextField(20);
    final GDLabel status = new GDLabel();
    final GCheckBox matchCase = new GCheckBox("Match case");
    final GButton previous = new GButton("Previous");
    final GButton next = new GButton("Next");
    final GCheckBox wholeWord = new GCheckBox("Whole word");
    final GButton results = new GButton("Results");
    final GButton clear = new GButton("Clear");
    final GButton reset = new GButton("Reset");
    final GButton more = new GButton("More");
    private final GLabel prompt = new GLabel("Find:");
    private final GDLabel help = new GDLabel();
    private final JPanel navigation = new JPanel(new FlowLayout(FlowLayout.LEADING, 2, 0));
    private final JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEADING, 2, 0));
    private final JPanel surface = new JPanel(null) {
        @Override public void doLayout() { arrange(getWidth(), getHeight()); }
    };
    private boolean abbreviated;
    private boolean stacked;
    private boolean overflow;
    private boolean options;
    private boolean statusBelow;
    private int fullNavWidth;

    SearchStrip() {
        super(new BorderLayout());
        prompt.setLabelFor(query);
        prompt.setDisplayedMnemonic(KeyEvent.VK_F);
        status.setName("Find status");
        help.setName("Find help");
        help.setText(HELP);
        navigation.add(matchCase);
        navigation.add(previous);
        navigation.add(next);
        tools.add(wholeWord);
        tools.add(results);
        tools.add(clear);
        tools.add(reset);
        surface.add(prompt);
        surface.add(query);
        surface.add(status);
        surface.add(navigation);
        surface.add(tools);
        surface.add(more);
        surface.add(help);
        var scroll = new JScrollPane(surface);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setViewportBorder(null);
        scroll.setFocusable(false);
        add(scroll, BorderLayout.CENTER);
        // Extremely narrow views and very large fonts scroll rather than lose actions.
        var reveal = new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                JComponent c = (JComponent) e.getComponent();
                c.scrollRectToVisible(new Rectangle(c.getSize()));
            }
        };
        for (var c : new JComponent[] { query, matchCase, previous, next, wholeWord, results,
                clear, reset, more }) {
            c.addFocusListener(reveal);
        }
        more.addActionListener(e -> {
            if (options) {
                showQuery(true);
            }
            else {
                options = true;
                updateOptions();
                doLayout();
                wholeWord.requestFocusInWindow();
            }
        });
        updateOptions();
    }

    boolean inOptions() { return options; }

    void showQuery(boolean focus) {
        if (options) {
            options = false;
            updateOptions();
            doLayout();
        }
        if (focus) {
            query.requestFocusInWindow();
        }
    }

    void updateOptions() {
        String caption = options ? "Done" : wholeWord.isSelected() ? "More (1)" : "More";
        if (!caption.equals(more.getText()) || more.getName() == null) {
            more.setText(caption);
            FindBar.describe(more, options ? "Done" : "More", options ? KeyEvent.VK_D : KeyEvent.VK_M,
                options ? "Return to Find (Escape)" : "Whole word, Results, Clear and Reset. Whole word is " +
                (wholeWord.isSelected() ? "on." : "off."));
        }
        revalidate();
    }

    private int width(Component c) { return c.getPreferredSize().width; }
    private int height(Component c) { return c.getPreferredSize().height; }

    private int statusWidth() {
        // Reserve space for common counts so navigation doesn't shift the input.
        return Math.max(width(status), status.getFontMetrics(status.getFont()).stringWidth("No active program"));
    }

    private int navigationWidth() { return abbreviated ? fullNavWidth : width(navigation); }

    @Override public Dimension getPreferredSize() {
        int row = width(prompt) + width(query) + statusWidth() + navigationWidth() + 3 * GAP;
        int height = Math.max(height(query), height(navigation)) + height(tools) + 14;
        return new Dimension(Math.max(row, width(tools)), height);
    }

    @Override public void doLayout() {
        int w = getWidth();
        int minQuery = Math.max(90, query.getFontMetrics(query.getFont()).stringWidth("0000000000"));
        int primary = width(prompt) + minQuery + statusWidth() + navigationWidth() + 3 * GAP;
        int rowHeight = Math.max(height(query), Math.max(height(navigation), height(more)));
        boolean fits = w >= primary + GAP + width(tools);
        stacked = !fits && w >= width(tools) && getHeight() >= rowHeight + 3 + height(tools);
        boolean needsMore = !fits && !stacked;
        var owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (!options && !overflow && needsMore && owner != null && SwingUtilities.isDescendingFrom(owner, tools)) {
            options = true; // keep a focused secondary control visible while shrinking
            updateOptions();
        }
        overflow = needsMore;
        abbreviate(w < primary + (overflow ? GAP + width(more) : 0));
        int fixed = width(navigation) + GAP + (overflow ? width(more) + GAP : 0);
        if (!stacked && !overflow) {
            fixed += width(tools) + GAP;
        }
        int second = stacked && !options ? height(tools) + 3 : 0;
        statusBelow = options || (w < fixed + minQuery + statusWidth() + GAP &&
            getHeight() >= rowHeight + second + height(status));
        int minWidth = options ? width(tools) + GAP + width(more) :
            fixed + minQuery + (statusBelow ? 0 : statusWidth() + GAP);
        if (stacked) {
            minWidth = Math.max(minWidth, width(tools));
        }
        int minHeight = options ? Math.max(height(tools), height(more)) : rowHeight + second;
        if (statusBelow && !options) {
            minHeight += height(status);
        }
        Dimension minimum = new Dimension(minWidth, minHeight);
        if (!minimum.equals(surface.getPreferredSize())) {
            surface.setPreferredSize(minimum);
        }
        prompt.setVisible(!options && !abbreviated);
        query.setVisible(!options);
        navigation.setVisible(!options);
        tools.setVisible(options || !overflow);
        boolean moveFocus = more.isFocusOwner() && !options && !overflow;
        more.setVisible(options || overflow);
        if (moveFocus) {
            wholeWord.requestFocusInWindow();
        }
        super.doLayout();
        surface.revalidate();
    }

    private void abbreviate(boolean shortLabels) {
        if (shortLabels == abbreviated) {
            return;
        }
        if (shortLabels) {
            fullNavWidth = width(navigation);
        }
        abbreviated = shortLabels;
        matchCase.setText(shortLabels ? "Aa" : "Match case");
        previous.setText(shortLabels ? "↑" : "Previous");
        next.setText(shortLabels ? "↓" : "Next");
    }

    /** Place controls at their current theme sizes. The host controls the actual dock size. */
    private void arrange(int w, int h) {
        int first = options ? Math.max(height(tools), height(more)) :
            Math.max(height(query), Math.max(height(navigation), height(more)));
        int top = first + (stacked && !options ? height(tools) + 3 : 0);
        int footer = Math.max(height(status), height(help));
        boolean room = h >= top + footer;
        int y = Math.max(0, (h - top - (room ? footer : 0)) / 2);
        int right = w;
        if (more.isVisible()) {
            right -= width(more);
            place(more, right, y, width(more), first);
            right -= GAP;
        }
        if (tools.isVisible()) {
            if (stacked && !options) {
                tools.setBounds(0, y + first + 3, width(tools), height(tools));
            }
            else {
                right -= width(tools);
                place(tools, right, y, width(tools), first);
                right -= GAP;
            }
        }
        if (!options) {
            right -= width(navigation);
            place(navigation, right, y, width(navigation), first);
            right -= GAP;
            if (!statusBelow) {
                right -= statusWidth();
                place(status, right, y, statusWidth(), first);
                right -= GAP;
            }
            int left = prompt.isVisible() ? width(prompt) + GAP : 0;
            place(prompt, 0, y, width(prompt), first);
            place(query, left, y, Math.max(1, right - left), first);
        }
        status.setVisible(!statusBelow || room);
        if (statusBelow && room) {
            place(status, 0, y + top, statusWidth(), footer);
        }
        int start = statusBelow ? statusWidth() + GAP : 0;
        String hint = options ? OPTIONS_HELP : HELP;
        var metrics = help.getFontMetrics(help.getFont());
        if (metrics.stringWidth(hint) > w - start) {
            hint = options ? "Esc back" : SHORT_HELP;
        }
        if (metrics.stringWidth(hint) > w - start && !options) {
            hint = "Enter next  ·  ↓ results";
        }
        if (!hint.equals(help.getText())) {
            help.setText(hint);
        }
        help.setVisible(room && metrics.stringWidth(hint) <= w - start);
        place(help, start, y + top, Math.max(0, w - start), footer);
    }

    private static void place(Component c, int x, int y, int w, int rowHeight) {
        int height = c.getPreferredSize().height;
        c.setBounds(x, y + (rowHeight - height) / 2, w, height);
    }
}
