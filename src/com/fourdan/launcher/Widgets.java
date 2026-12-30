package com.fourdan.launcher;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPasswordFieldUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;
import javax.swing.plaf.basic.BasicTextAreaUI;
import javax.swing.plaf.basic.BasicTextFieldUI;
import javax.swing.plaf.basic.ComboPopup;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.util.function.Supplier;

final class Widgets {
    private Widgets() {}

    static class Text extends JLabel {
        Text(String text, Font font, Color color) {
            super(text);
            setFont(Theme.fit(text, font));
            setForeground(color);
            setAlignmentX(LEFT_ALIGNMENT);
        }
        /** Smoothed text can be a little wider than Swing measures it, which cut off the last letter. */
        @Override public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            var device = getGraphicsConfiguration() == null ? null : getGraphicsConfiguration().getDefaultTransform();
            var context = new java.awt.font.FontRenderContext(device, true, false);
            String value = getText() == null ? "" : getText();
            int drawn = (int) Math.ceil(getFont().getStringBounds(value, context).getWidth());
            var insets = getInsets();
            return new Dimension(Math.max(size.width, drawn + insets.left + insets.right) + 3, size.height);
        }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            super.paintComponent(g2);
            g2.dispose();
        }
    }

    static Text text(String value, Font font, Color color) { return new Text(value, font, color); }

    static JTextArea paragraph(String value, Font font, Color color, int width) {
        JTextArea area = new JTextArea() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                super.paintComponent(g2);
                g2.dispose();
            }
        };
        area.setUI(new BasicTextAreaUI());
        area.setFont(Theme.fit(value, font));
        area.setForeground(color);
        area.setOpaque(false);
        area.setEditable(false);
        area.setFocusable(false);
        area.setHighlighter(null);
        area.setCursor(Cursor.getDefaultCursor());
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder());
        ((javax.swing.text.DefaultCaret) area.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        area.setText(value);
        area.setSize(width, Short.MAX_VALUE);
        Dimension size = new Dimension(width, area.getPreferredSize().height);
        area.setPreferredSize(size);
        area.setMaximumSize(size);
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (var listener : area.getMouseListeners()) area.removeMouseListener(listener);
        for (var listener : area.getMouseMotionListeners()) area.removeMouseMotionListener(listener);
        return area;
    }

    static JPanel column() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    static JPanel row(int gap, Component... parts) {
        JPanel panel = new JPanel() {
            @Override public Dimension getMaximumSize() {
                return new Dimension(super.getMaximumSize().width, getPreferredSize().height);
            }
        };
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        boolean first = true;
        for (Component part : parts) {
            if (part == null) continue;
            if (!first && gap > 0) panel.add(Box.createHorizontalStrut(gap));
            panel.add(part);
            first = false;
        }
        return panel;
    }

    static Component space(int height) {
        Box.Filler filler = (Box.Filler) Box.createRigidArea(new Dimension(0, height));
        filler.setAlignmentX(Component.LEFT_ALIGNMENT);
        return filler;
    }

    static class Column extends JPanel implements Scrollable {
        Column() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(18, r.height - 36); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    static class Card extends JPanel {
        private final int radius;
        private final Supplier<Color> fill;
        Card(int radius) { this(radius, Theme::surface); }
        Card(int radius, Supplier<Color> fill) {
            this.radius = radius;
            this.fill = fill;
            setOpaque(false);
            setAlignmentX(LEFT_ALIGNMENT);
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            g2.setColor(fill.get());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    enum Kind { PRIMARY, DARK, GHOST, REVERSE }
    static class Button extends JButton {
        private final Icons.Type iconType;
        private final Kind kind;
        private int height = 42;
        private int iconSize = 13;
        final Anim hover = new Anim(Anim.HOVER, 0, v -> repaint());

        Button(String text, Icons.Type iconType, Kind kind) {
            super(text == null ? "" : text);
            this.iconType = iconType;
            this.kind = kind;
            setUI(new BasicButtonUI());
            setFont(Theme.fit(text, Theme.bold(11.5f)));
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setRequestFocusEnabled(false);
            setBorder(BorderFactory.createEmptyBorder());
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setAlignmentX(LEFT_ALIGNMENT);
            addChangeListener(e -> hover.to(getModel().isRollover() && isEnabled() ? 1 : 0));
        }

        Button height(int value) { height = value; return this; }
        Button iconSize(int value) { iconSize = value; return this; }

        @Override public Dimension getPreferredSize() {
            if (getText().isEmpty()) return new Dimension(height, height);
            FontMetrics fm = getFontMetrics(getFont());
            int width = fm.stringWidth(getText()) + height;
            if (iconType != null) width += iconSize + 9;
            return new Dimension(width, height);
        }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            int w = getWidth(), h = getHeight();
            double t = isEnabled() ? hover.get() : 0;
            boolean down = getModel().isPressed() && getModel().isArmed();
            Color fill;
            Color ink;
            if (kind == Kind.PRIMARY) {
                fill = Theme.accent();
                fill = Theme.mix(fill, Color.WHITE, 0.12 * t);
                if (down) fill = Theme.mix(fill, Color.BLACK, 0.16);
                ink = Color.WHITE;
            } else if (kind == Kind.DARK) {
                fill = Theme.mix(Theme.surface(), Theme.raised(), t);
                if (down) fill = Theme.mix(fill, Color.BLACK, 0.16);
                ink = Theme.text();
            } else if (kind == Kind.REVERSE) {
                fill = Theme.mix(Theme.surface(), Theme.accent(), t);
                if (down) fill = Theme.mix(fill, Color.BLACK, 0.16);
                ink = Theme.mix(Theme.muted(), Color.WHITE, t);
            } else {
                fill = t > 0 || down ? Theme.alpha(Theme.text(), down ? 34 : (int) Math.round(20 * t)) : null;
                ink = Theme.mix(Theme.muted(), Theme.text(), t);
            }
            if (!isEnabled()) {
                if (fill != null) fill = Theme.alpha(fill, 110);
                ink = Theme.alpha(ink, 150);
            }
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w, h, h, h);
            }
            if (isFocusOwner()) {
                g2.setColor(kind == Kind.PRIMARY ? Color.WHITE : Theme.accent());
                g2.setStroke(new BasicStroke(1.6f));
                g2.drawRoundRect(1, 1, w - 3, h - 3, h - 2, h - 2);
            }
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            String label = getText();
            if (label.isEmpty()) {
                if (iconType != null) Icons.draw(g2, iconType, (w - iconSize) / 2.0, (h - iconSize) / 2.0, iconSize, ink);
            } else {
                int iconSpace = iconType == null ? 0 : iconSize + 9;
                label = clip(label, fm, w - iconSpace - 16);
                int x = (w - fm.stringWidth(label) - iconSpace) / 2;
                if (iconType != null) Icons.draw(g2, iconType, x, (h - iconSize) / 2.0, iconSize, ink);
                g2.setColor(ink);
                g2.drawString(label, x + iconSpace, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    static Button button(String text, Icons.Type icon, Kind kind, Runnable action) {
        Button button = new Button(text, icon, kind);
        button.addActionListener(e -> action.run());
        return button;
    }

    static String clip(String value, FontMetrics fm, int width) {
        if (fm.stringWidth(value) <= width) return value;
        String cut = value;
        while (!cut.isEmpty() && fm.stringWidth(cut + "…") > width) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    private static void paintFieldBackground(Graphics g, JComponent c) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.smooth(g2);
        g2.setColor(Theme.raised());
        g2.fillRoundRect(0, 0, c.getWidth(), c.getHeight(), 16, 16);
        if (c.isFocusOwner()) {
            g2.setColor(Theme.accent());
            g2.setStroke(new BasicStroke(1.4f));
            g2.drawRoundRect(0, 0, c.getWidth() - 1, c.getHeight() - 1, 16, 16);
        }
        g2.dispose();
    }

    private static void styleInput(JTextField field) {
        field.setOpaque(false);
        field.setFont(Theme.fit(field.getText(), Theme.medium(12f)));
        field.setForeground(Theme.text());
        field.setCaretColor(Theme.text());
        field.setSelectionColor(Theme.accent());
        field.setSelectedTextColor(Color.WHITE);
        field.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusGained(java.awt.event.FocusEvent e) { field.repaint(); }
            @Override public void focusLost(java.awt.event.FocusEvent e) { field.repaint(); }
        });
    }

    static JTextField field(String value) {
        JTextField field = new JTextField(value) {
            @Override protected void paintComponent(Graphics g) {
                paintFieldBackground(g, this);
                super.paintComponent(g);
            }
        };
        field.setUI(new BasicTextFieldUI());
        styleInput(field);
        field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        return field;
    }

    static JPasswordField password() {
        JPasswordField field = new JPasswordField() {
            @Override protected void paintComponent(Graphics g) {
                paintFieldBackground(g, this);
                super.paintComponent(g);
            }
        };
        field.setUI(new BasicPasswordFieldUI());
        styleInput(field);
        field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        field.setEchoChar('•');
        return field;
    }

    static <T> JComboBox<T> combo(T[] items) {
        JComboBox<T> combo = new JComboBox<>(items) {
            @Override protected void paintComponent(Graphics g) {
                paintFieldBackground(g, this);
                super.paintComponent(g);
            }
        };
        combo.setUI(new BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                Button arrow = new Button(null, Icons.Type.CHEVRON, Kind.GHOST);
                arrow.setFocusable(false);
                arrow.iconSize(14);
                return arrow;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean focus) { }
            @Override public void paintCurrentValue(Graphics g, Rectangle bounds, boolean focus) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setFont(comboBox.getFont());
                g2.setColor(Theme.text());
                FontMetrics fm = g2.getFontMetrics();
                String value = String.valueOf(comboBox.getSelectedItem() == null ? "" : comboBox.getSelectedItem());
                g2.drawString(clip(value, fm, bounds.width - 16), 14, (comboBox.getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
            @Override protected ComboPopup createPopup() { return new ComboList(comboBox); }
        });
        combo.setOpaque(false);
        combo.setFont(Theme.medium(12f));
        combo.setForeground(Theme.text());
        combo.setBackground(Theme.solid());
        combo.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 4));
        combo.setMaximumRowCount(8);
        combo.setAlignmentX(Component.LEFT_ALIGNMENT);
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, false);
                setFont(Theme.fit(String.valueOf(value), Theme.medium(12f)));
                setBackground(selected ? Theme.accent() : Theme.solid());
                setForeground(selected ? Color.WHITE : Theme.text());
                setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
                return this;
            }
        });
        return combo;
    }

    static JCheckBox toggle(boolean selected, String accessibleName) {
        JCheckBox box = new JCheckBox((String) null, selected);
        Anim knob = new Anim(Anim.HOVER, selected ? 1 : 0, v -> box.repaint());
        Icon icon = new SwitchIcon(knob);
        box.setIcon(icon);
        box.setSelectedIcon(icon);
        box.addItemListener(e -> knob.to(box.isSelected() ? 1 : 0));
        box.setUI(new javax.swing.plaf.basic.BasicCheckBoxUI());
        box.setOpaque(false);
        box.setFocusPainted(false);
        box.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        box.setRequestFocusEnabled(false);
        box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        box.getAccessibleContext().setAccessibleName(accessibleName);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        return box;
    }

    private static final class SwitchIcon implements Icon {
        private final Anim knob;
        SwitchIcon(Anim knob) { this.knob = knob; }
        @Override public int getIconWidth() { return 40; }
        @Override public int getIconHeight() { return 22; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            double on = knob.get();
            g2.setColor(Theme.mix(Theme.raised(), Theme.accent(), on));
            g2.fillRoundRect(x, y, 40, 22, 22, 22);
            g2.setColor(Theme.mix(Theme.muted(), Color.WHITE, on));
            g2.fillOval(x + (int) Math.round(3 + 18 * on), y + 3, 16, 16);
            if (c.isFocusOwner()) {
                g2.setColor(Theme.text());
                g2.drawRoundRect(x, y, 39, 21, 22, 22);
            }
            g2.dispose();
        }
    }

    static void styleSlider(JSlider slider) {
        slider.setUI(new BasicSliderUI(slider) {
            @Override protected Dimension getThumbSize() { return new Dimension(18, 18); }
            @Override protected TrackListener createTrackListener(JSlider owner) {
                // Pressing anywhere on the line moves the knob there, and dragging continues from it.
                return new TrackListener() {
                    private void jump(java.awt.event.MouseEvent e) {
                        if (owner.isEnabled() && javax.swing.SwingUtilities.isLeftMouseButton(e)) owner.setValue(valueForXPosition(e.getX()));
                    }
                    @Override public void mousePressed(java.awt.event.MouseEvent e) {
                        owner.requestFocusInWindow();
                        owner.setValueIsAdjusting(true);
                        jump(e);
                    }
                    @Override public void mouseDragged(java.awt.event.MouseEvent e) { jump(e); }
                    @Override public void mouseReleased(java.awt.event.MouseEvent e) { owner.setValueIsAdjusting(false); }
                };
            }
            @Override public void paintTrack(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                int y = trackRect.y + trackRect.height / 2 - 3;
                g2.setColor(Theme.raised());
                g2.fillRoundRect(trackRect.x, y, trackRect.width, 6, 6, 6);
                g2.setColor(Theme.accent());
                g2.fillRoundRect(trackRect.x, y, thumbRect.x + 9 - trackRect.x, 6, 6, 6);
                g2.dispose();
            }
            @Override public void paintThumb(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(Theme.light() ? Theme.accent() : Color.WHITE);
                g2.fillOval(thumbRect.x + 1, thumbRect.y + 1, 16, 16);
                if (slider.isFocusOwner()) {
                    g2.setColor(Theme.accent());
                    g2.setStroke(new BasicStroke(2f));
                    g2.drawOval(thumbRect.x + 1, thumbRect.y + 1, 15, 15);
                }
                g2.dispose();
            }
            @Override public void paintFocus(Graphics g) { }
        });
        slider.setOpaque(false);
    }

    static void styleBar(JScrollBar bar) {
        bar.setUI(new BasicScrollBarUI() {
            @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { }
            @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(Theme.alpha(Theme.text(), isThumbRollover() ? 90 : 45));
                g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
                g2.dispose();
            }
            private JButton none() {
                JButton button = new JButton();
                button.setPreferredSize(new Dimension(0, 0));
                return button;
            }
            @Override protected JButton createDecreaseButton(int o) { return none(); }
            @Override protected JButton createIncreaseButton(int o) { return none(); }
        });
        bar.setOpaque(false);
        bar.setPreferredSize(new Dimension(10, 10));
        bar.setUnitIncrement(18);
    }

    static JScrollPane scroll(Component view) {
        JScrollPane scroll = new JScrollPane(view, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setViewportBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        // Translucent content smears with the default blit scrolling.
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        styleBar(scroll.getVerticalScrollBar());
        return scroll;
    }

    static JPopupMenu menu() {
        JPopupMenu menu = new JPopupMenu();
        menu.setUI(new BasicPopupMenuUI());
        menu.setOpaque(true);
        menu.setBackground(Theme.solid());
        menu.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.raised()), BorderFactory.createEmptyBorder(5, 5, 5, 5)));
        return menu;
    }

    static JMenuItem item(String text, Icons.Type icon, Runnable action) {
        JMenuItem item = new JMenuItem(text) {
            @Override public Dimension getPreferredSize() {
                return new Dimension(getFontMetrics(getFont()).stringWidth(getText()) + 58, 34);
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(isArmed() ? Theme.accent() : Theme.solid());
                g2.fillRect(0, 0, getWidth(), getHeight());
                Color ink = isArmed() ? Color.WHITE : Theme.text();
                if (icon != null) Icons.draw(g2, icon, 12, (getHeight() - 13) / 2.0, 13, ink);
                g2.setFont(getFont());
                g2.setColor(ink);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(getText(), 37, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        };
        item.setUI(new BasicMenuItemUI() {
            @Override protected void installDefaults() {
                super.installDefaults();
                selectionBackground = Theme.accent();
                selectionForeground = Color.WHITE;
            }
        });
        item.setOpaque(true);
        item.setBackground(Theme.solid());
        item.setForeground(Theme.text());
        item.setFont(Theme.fit(text, Theme.semibold(12f)));
        item.setBorderPainted(false);
        item.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 18));
        item.setMargin(new Insets(0, 0, 0, 0));
        item.addActionListener(e -> action.run());
        return item;
    }

    static void installTooltips() {
        UIManager.put("ToolTip.background", Theme.solid());
        UIManager.put("ToolTip.foreground", Theme.text());
        UIManager.put("ToolTip.font", Theme.medium(11f));
        UIManager.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.raised()), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
    }

    static final class Popup extends JComponent {
        private final Anim opacity = new Anim(Anim.SHORT, 0, v -> repaint());
        private final Anim slide = new Anim(Anim.SHORT, 0, v -> repaint());
        private final java.util.List<Entry> entries = new java.util.ArrayList<>();
        private final LauncherFrame frame;
        private boolean closing;
        private Component owner;
        private int hoveredIndex = -1;
        private java.awt.event.AWTEventListener globalListener;

        Popup(LauncherFrame frame) {
            this.frame = frame;
            setOpaque(false);
            setVisible(false);
        }

        void add(String text, Icons.Type icon, Runnable action) {
            entries.add(new Entry(text, icon, action));
        }

        void show(Component anchor, int x, int y) {
            java.awt.Point p = javax.swing.SwingUtilities.convertPoint(anchor, x, y, frame.getLayeredPane());
            int width = 0;
            java.awt.FontMetrics fm = frame.getFontMetrics(Theme.semibold(12f));
            for (Entry e : entries) width = Math.max(width, fm.stringWidth(e.text) + 58);
            int height = entries.size() * 34 + 10;
            setBounds(p.x, p.y, width, height);
            frame.getLayeredPane().add(this, javax.swing.JLayeredPane.POPUP_LAYER);
            setVisible(true);
            slide.set(-6);
            opacity.set(0);
            slide.to(0);
            opacity.to(1);
            frame.getLayeredPane().repaint();
            installGlobalListener();
        }

        public void closePopup() {
            if (closing) return;
            closing = true;
            slide.to(-4);
            opacity.to(0, () -> {
                java.awt.Container parent = getParent();
                if (parent != null) parent.remove(this);
                frame.getLayeredPane().repaint();
                closing = false;
            });
            removeGlobalListener();
        }

        private void installGlobalListener() {
            globalListener = e -> {
                if (e instanceof java.awt.event.MouseEvent me && me.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED) {
                    java.awt.Point screenPoint = new java.awt.Point(me.getXOnScreen(), me.getYOnScreen());
                    javax.swing.SwingUtilities.convertPointFromScreen(screenPoint, this);
                    if (!contains(screenPoint)) closePopup();
                }
            };
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(globalListener,
                    java.awt.AWTEvent.MOUSE_EVENT_MASK);
        }

        private void removeGlobalListener() {
            if (globalListener != null) {
                java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(globalListener);
                globalListener = null;
            }
        }

        @Override public void addNotify() {
            super.addNotify();
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                    if (hoveredIndex >= 0 && hoveredIndex < entries.size()) {
                        entries.get(hoveredIndex).action.run();
                    }
                    closePopup();
                }
            });
            addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
                @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                    int y = 5;
                    int idx = -1;
                    for (int i = 0; i < entries.size(); i++) {
                        if (e.getY() >= y && e.getY() < y + 34) { idx = i; break; }
                        y += 34;
                    }
                    if (idx != hoveredIndex) { hoveredIndex = idx; repaint(); }
                }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            g2.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) opacity.get()));
            g2.translate(0, (int) Math.round(slide.get()));

            g2.setColor(Theme.solid());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            g2.setColor(Theme.raised());
            g2.setStroke(new java.awt.BasicStroke(1f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);

            int y = 5;
            java.awt.FontMetrics fm = g2.getFontMetrics(Theme.semibold(12f));
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                boolean armed = i == hoveredIndex;
                g2.setColor(armed ? Theme.accent() : Theme.solid());
                g2.fillRect(0, y, getWidth(), 34);
                java.awt.Color ink = armed ? java.awt.Color.WHITE : Theme.text();
                if (e.icon != null) Icons.draw(g2, e.icon, 12, y + 10.5, 13, ink);
                g2.setFont(Theme.semibold(12f));
                g2.setColor(ink);
                g2.drawString(e.text, 37, y + (34 - fm.getHeight()) / 2 + fm.getAscent());
                y += 34;
            }
            g2.dispose();
        }

        private static final class Entry {
            String text; Icons.Type icon; Runnable action;
            Entry(String text, Icons.Type icon, Runnable action) {
                this.text = text; this.icon = icon; this.action = action;
            }
        }
    }

    /** Opens a button's menu, or closes it if it is that button's menu that is showing. Other menus close. */
    static void toggleMenu(LauncherFrame frame, Component button, java.util.function.Consumer<Popup> fill) {
        boolean own = false;
        for (Component c : frame.getLayeredPane().getComponentsInLayer(javax.swing.JLayeredPane.POPUP_LAYER)) {
            if (c instanceof Popup open) {
                own |= open.owner == button;
                open.closePopup();
            }
        }
        if (own) return;
        Popup popup = new Popup(frame);
        popup.owner = button;
        fill.accept(popup);
        popup.show(button, 0, button.getHeight() + 6);
    }
}
