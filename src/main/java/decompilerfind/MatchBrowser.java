package decompilerfind;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.BiConsumer;

import javax.swing.AbstractListModel;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;

import docking.widgets.button.GButton;
import docking.widgets.label.GDLabel;
import docking.widgets.label.GLabel;

/** A second face of the same dock. Selecting a row is not a Decompiler action. */
final class MatchBrowser extends JPanel {
    private static final String KEYS = "Up/Down: browse. Enter: go. Escape: back.";

    private static final class Rows extends AbstractListModel<String> {
        private final Matches source;

        Rows(Matches source) {
            this.source = source;
        }

        @Override public int getSize() { return source.size(); }
        @Override public String getElementAt(int index) { return source.context(index); }
    }

    private final JList<String> list = new JList<>() {
        @Override public boolean getScrollableTracksViewportWidth() { return true; }

        @Override public String getToolTipText(MouseEvent event) {
            int row = rowAt(event);
            return row < 0 ? KEYS : getModel().getElementAt(row);
        }
    };
    private final GDLabel count = new GDLabel();
    private final GButton go = new GButton("Go");
    private final GButton back = new GButton("Back");
    private final JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 3, 0));
    private final GLabel help = new GLabel("↑ ↓ browse  ·  Enter go  ·  Esc back");
    private final BiConsumer<Matches, Integer> choose;

    MatchBrowser(Runnable cancel, BiConsumer<Matches, Integer> choose) {
        super(new BorderLayout(6, 0));
        this.choose = choose;
        list.setName("Match list");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(4);
        // Use the theme's renderer and font, but don't measure every result on open.
        list.setPrototypeCellValue("L100:16  …return ‹value› + 1;…");
        list.setToolTipText(KEYS);
        list.getAccessibleContext().setAccessibleName("Matches in the displayed function");
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                describePreview();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2 &&
                        rowAt(event) == list.getSelectedIndex()) {
                    commit();
                }
            }
        });
        var scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { reveal(); }
        });
        add(scroll, BorderLayout.CENTER);

        FindBar.describe(go, "Go", KeyEvent.VK_G, "Go to this match and return to Find");
        FindBar.describe(back, "Back", KeyEvent.VK_B, "Return to Find without moving the cursor");
        go.addActionListener(e -> commit());
        back.addActionListener(e -> cancel.run());
        count.setName("Preview position");
        controls.add(count);
        controls.add(go);
        controls.add(back);
        var column = new JPanel(new BorderLayout());
        column.add(controls, BorderLayout.CENTER);
        help.setHorizontalAlignment(GLabel.CENTER);
        column.add(help, BorderLayout.SOUTH);
        var centered = new JPanel(new GridBagLayout());
        centered.add(column);
        add(centered, BorderLayout.LINE_END);

        FindBar.bind(list, KeyEvent.VK_UP, 0, "Preview previous", () -> step(false));
        FindBar.bind(list, KeyEvent.VK_DOWN, 0, "Preview next", () -> step(true));
        FindBar.bind(list, KeyEvent.VK_HOME, 0, "First result", () -> select(0));
        FindBar.bind(list, KeyEvent.VK_END, 0, "Last result", () -> select(list.getModel().getSize() - 1));
        FindBar.bind(list, KeyEvent.VK_PAGE_UP, 0, "Page up", () -> page(-1));
        FindBar.bind(list, KeyEvent.VK_PAGE_DOWN, 0, "Page down", () -> page(1));
        FindBar.bind(list, KeyEvent.VK_ENTER, 0, "Go to match", this::commit);
        for (JComponent c : new JComponent[] { list, go, back }) {
            FindBar.bind(c, KeyEvent.VK_ESCAPE, 0, "Back to Find", cancel);
        }
        describePreview();
    }

    @Override public void doLayout() {
        int space = getWidth() - list.getFontMetrics(list.getFont()).stringWidth("L100:16  …‹value›…") - 12;
        count.setVisible(space >= count.getPreferredSize().width + go.getPreferredSize().width +
            back.getPreferredSize().width + 12);
        help.setVisible(space >= help.getPreferredSize().width &&
            getHeight() >= controls.getPreferredSize().height + help.getPreferredSize().height);
        super.doLayout();
    }

    private int rowAt(MouseEvent event) {
        int row = list.locationToIndex(event.getPoint());
        var bounds = row < 0 ? null : list.getCellBounds(row, row);
        return bounds != null && bounds.contains(event.getPoint()) ? row : -1;
    }

    void open(Matches matches, int current) {
        list.setModel(new Rows(matches));
        select(Math.max(0, current));
        list.requestFocusInWindow();
        // The viewport may not have its final extent on the first card switch.
        SwingUtilities.invokeLater(this::reveal);
    }

    void release() {
        list.setModel(new DefaultListModel<>());
        describePreview();
    }

    private void describePreview() {
        int index = list.getSelectedIndex();
        boolean valid = index >= 0 && index < list.getModel().getSize();
        go.setEnabled(valid);
        String position = valid ? (index + 1) + " of " + list.getModel().getSize() : "";
        count.setText(position);
        count.getAccessibleContext().setAccessibleName("Preview: " + position);
        String where = "";
        if (valid && list.getModel() instanceof Rows rows) {
            where = position + ". " + FindBar.location(rows.source.get(index)) + ". ";
        }
        list.getAccessibleContext().setAccessibleDescription(where + KEYS);
    }

    private void step(boolean forward) {
        if (list.getModel() instanceof Rows rows) {
            select(rows.source.step(list.getSelectedIndex(), forward));
        }
    }

    private void page(int direction) {
        int distance = Math.max(1, list.getLastVisibleIndex() - list.getFirstVisibleIndex());
        int target = list.getSelectedIndex() + direction * distance;
        select(Math.max(0, Math.min(target, list.getModel().getSize() - 1)));
    }

    private void select(int index) {
        if (index >= 0 && index < list.getModel().getSize()) {
            list.setSelectedIndex(index);
            reveal();
        }
    }

    private void reveal() {
        int selected = list.getSelectedIndex();
        if (isShowing() && selected >= 0) {
            list.ensureIndexIsVisible(selected);
        }
    }

    private void commit() {
        int index = list.getSelectedIndex();
        if (isShowing() && list.getModel() instanceof Rows rows && index >= 0 && index < rows.getSize()) {
            choose.accept(rows.source, index);
        }
    }
}
