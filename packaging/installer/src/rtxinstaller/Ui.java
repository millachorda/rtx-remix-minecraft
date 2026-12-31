package rtxinstaller;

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
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;

/** The window's colours, type and hand-drawn controls. */
final class Ui {
    static final Color BACK = new Color(0x14171F);
    static final Color SIDE = new Color(Scene.BACK);
    static final Color CARD = new Color(0x1C202B);
    static final Color RAISED = new Color(0x272C3A);
    static final Color LINE = new Color(0x343B4D);
    static final Color INK = new Color(0xF3F0E8);
    static final Color DIM = new Color(0xA3AABB);
    static final Color FAINT = new Color(0x737B8F);
    static final Color LAMP = new Color(0xFFB84D);
    static final Color LAMP_HOT = new Color(0xFFCB78);
    static final Color ON_LAMP = new Color(0x2A1800);
    static final Color GOOD = new Color(0x7BD69A);
    static final Color BAD = new Color(0xFF8577);

    private static final String TEXT = family("Segoe UI", "Helvetica Neue", "Noto Sans", Font.SANS_SERIF);
    private static final String STRONG = family("Segoe UI Semibold", TEXT);
    /** Figures and headings: Windows' road-sign face, plain bold elsewhere. */
    private static final String SIGN = family("Bahnschrift", STRONG);

    private static final FontRenderContext SMOOTH = new FontRenderContext(null, true, false);
    private static final FontRenderContext SCALED = new FontRenderContext(null, true, true);

    private Ui() {
    }

    private static String family(String... names) {
        for (String name : names) if (new Font(name, Font.PLAIN, 12).getFamily().equalsIgnoreCase(name)) return name;
        return names[names.length - 1];
    }

    static Font text(float size) {
        return new Font(TEXT, Font.PLAIN, 1).deriveFont(size);
    }

    static Font strong(float size) {
        return new Font(STRONG, STRONG.equals(TEXT) ? Font.BOLD : Font.PLAIN, 1).deriveFont(size);
    }

    static Font sign(float size) {
        return new Font(SIGN, SIGN.equals(TEXT) ? Font.BOLD : Font.PLAIN, 1).deriveFont(size);
    }

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        // On a scaled screen, letters placed on whole points are unevenly spaced; there they get their exact place.
        if (g2.getTransform().getScaleX() != 1) {
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
        return g2;
    }

    static void round(Graphics2D g, Color fill, Color line, double x, double y, double w, double h, double arc) {
        if (fill != null) {
            g.setColor(fill);
            g.fill(new RoundRectangle2D.Double(x, y, w, h, arc, arc));
        }
        if (line != null) {
            g.setColor(line);
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Double(x + .5, y + .5, w - 1, h - 1, arc, arc));
        }
    }

    private static void focusRing(Graphics2D g, Component c, double arc) {
        if (!c.isFocusOwner()) return;
        g.setColor(INK);
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Double(1, 1, c.getWidth() - 2, c.getHeight() - 2, arc, arc));
    }

    private static void center(Graphics2D g, String text, double x, double y, double w, double h) {
        FontMetrics m = g.getFontMetrics();
        g.drawString(text, (float) (x + (w - m.stringWidth(text)) / 2), (float) (y + (h - m.getHeight()) / 2 + m.getAscent()));
    }

    // ---- Text ----

    static JLabel label(String text, Font font, Color color) {
        JLabel label = new JLabel(text) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                Insets in = getInsets();
                // Measured as it is painted: Swing's own width is for unsmoothed text and cuts the end off.
                size.width = (int) Math.ceil(Math.max(getFont().getStringBounds(getText(), SMOOTH).getWidth(),
                        getFont().getStringBounds(getText(), SCALED).getWidth())) + in.left + in.right + 2;
                return size;
            }

            @Override
            public Dimension getMaximumSize() {
                return getPreferredSize();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                g2.setFont(getFont());
                g2.setColor(getForeground());
                Insets in = getInsets();
                g2.drawString(getText(), in.left, in.top + g2.getFontMetrics().getAscent() + (getFont().getFamily().equals(SIGN) ? getFont().getSize2D() * .1f : 0));
                g2.dispose();
            }
        };
        label.setFont(font);
        label.setForeground(color);
        return label;
    }

    /** Read-only text that wraps to whatever width it is given. */
    static JTextArea paragraph(String text, Font font, Color color) {
        JTextArea area = new JTextArea(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                super.paintComponent(g2);
                g2.dispose();
            }
        };
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(font);
        area.setForeground(color);
        area.setBorder(null);
        return area;
    }

    static JTextField field(String text, String name) {
        JTextField field = new JTextField(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                round(g2, BACK, isFocusOwner() ? LAMP : LINE, 0, 0, getWidth(), getHeight(), 12);
                super.paintComponent(g2);
                g2.dispose();
            }
        };
        field.setOpaque(false);
        field.setFont(Ui.text(13));
        field.setForeground(INK);
        field.setCaretColor(LAMP);
        field.setSelectionColor(LAMP);
        field.setSelectedTextColor(ON_LAMP);
        field.setCaretPosition(0);
        field.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        field.getAccessibleContext().setAccessibleName(name);
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                field.repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                field.repaint();
            }
        });
        return field;
    }

    // ---- Layout ----

    static JPanel column(Component... children) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        for (Component child : children) {
            if (child instanceof JComponent) ((JComponent) child).setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.add(child);
        }
        return panel;
    }

    /** One line of controls that keeps its height; {@link Box#createHorizontalGlue()} pushes them apart. */
    static JPanel row(Component... children) {
        JPanel panel = new JPanel() {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        panel.setOpaque(false);
        for (Component child : children) panel.add(child);
        return panel;
    }

    static Component gap(int size) {
        return Box.createRigidArea(new Dimension(size, size));
    }

    static final class Card extends JPanel {
        Card(Component content) {
            super(new java.awt.BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
            add(content);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            round(g2, CARD, null, 0, 0, getWidth(), getHeight(), 20);
            g2.dispose();
        }
    }

    static JScrollPane scroll(JComponent view) {
        JScrollPane scroll = new JScrollPane(view, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        JScrollBar bar = scroll.getVerticalScrollBar();
        bar.setUnitIncrement(22);
        bar.setOpaque(false);
        bar.setPreferredSize(new Dimension(12, 0));
        bar.setUI(new BasicScrollBarUI() {
            @Override
            protected JButton createDecreaseButton(int orientation) {
                return none();
            }

            @Override
            protected JButton createIncreaseButton(int orientation) {
                return none();
            }

            private JButton none() {
                JButton button = new JButton();
                button.setPreferredSize(new Dimension());
                return button;
            }

            @Override
            protected void paintTrack(Graphics g, JComponent c, Rectangle bounds) {
            }

            @Override
            protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                Graphics2D g2 = smooth(g);
                round(g2, isDragging || isThumbRollover() ? FAINT : LINE, null, r.x + 4, r.y + 2, 6, r.height - 4, 6);
                g2.dispose();
            }
        });
        return scroll;
    }

    // ---- Controls ----

    /** The loader switch of one version: on is lit, unavailable is only its text. */
    static final class Pill extends JToggleButton {
        private boolean installed;

        /** Marks a version that is already on this PC with a dot. */
        void setInstalled(boolean value) {
            installed = value;
            setToolTipText(value ? Tr.t("Ya instalada. Si la marcas, puedes actualizarla o desinstalarla",
                    "Already installed. Tick it to update or uninstall it") : null);
            repaint();
        }

        Pill(String text, boolean available, String why) {
            super(text);
            setEnabled(available);
            setFont(available ? strong(13) : Ui.text(12));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            if (why != null) setToolTipText(why);
            if (available) setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            Dimension size = new Dimension(164, 34);
            setPreferredSize(size);
            setMinimumSize(size);
            setMaximumSize(size);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setFont(getFont());
            boolean hover = getModel().isRollover();
            if (!isEnabled()) {
                // Chosen ones keep their outline while the installer works.
                if (isSelected()) round(g2, null, LAMP, 0, 0, getWidth(), getHeight(), 17);
                g2.setColor(isSelected() ? LAMP : FAINT);
                center(g2, getText(), 0, 0, getWidth(), getHeight());
            } else {
                if (isSelected()) round(g2, hover ? LAMP_HOT : LAMP, null, 0, 0, getWidth(), getHeight(), 17);
                else round(g2, hover ? LINE : RAISED, null, 0, 0, getWidth(), getHeight(), 17);
                g2.setColor(isSelected() ? ON_LAMP : INK);
                center(g2, getText(), isSelected() ? 9 : 0, 0, getWidth(), getHeight());
                if (isSelected()) {
                    double x = (getWidth() - g2.getFontMetrics().stringWidth(getText())) / 2.0 - 9;
                    Path2D tick = new Path2D.Double();
                    tick.moveTo(x, 17.5);
                    tick.lineTo(x + 4, 21.5);
                    tick.lineTo(x + 11, 13.5);
                    g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(tick);
                }
            }
            if (installed) round(g2, isSelected() && isEnabled() ? ON_LAMP : GOOD, null, getWidth() - 15, 8, 6, 6, 6);
            focusRing(g2, this, 16);
            g2.dispose();
        }
    }

    /** {@code main} buttons are the lit one; the rest are quiet. */
    static final class Button extends JButton {
        private final boolean main;

        Button(String text, boolean main) {
            super(text);
            this.main = main;
            setFont(main ? strong(15) : strong(13));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(main ? BorderFactory.createEmptyBorder(14, 40, 14, 40) : BorderFactory.createEmptyBorder(8, 14, 8, 14));
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setFont(getFont());
            boolean hover = getModel().isRollover();
            Color fill = !isEnabled() ? RAISED : main ? hover ? LAMP_HOT : LAMP : hover ? LINE : RAISED;
            round(g2, fill, null, 0, 0, getWidth(), getHeight(), main ? 18 : 14);
            g2.setColor(!isEnabled() ? DIM : main ? ON_LAMP : INK);
            center(g2, getText(), 0, 0, getWidth(), getHeight());
            focusRing(g2, this, main ? 17 : 13);
            g2.dispose();
        }
    }

    /** A text line with a chevron that shows or hides {@code target}. */
    static final class Fold extends JToggleButton {
        Fold(String text, Component target, Runnable changed) {
            super(text);
            setFont(strong(13));
            setForeground(DIM);
            setHorizontalAlignment(SwingConstants.LEFT);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(4, 20, 4, 8));
            target.setVisible(false);
            addActionListener(e -> {
                target.setVisible(isSelected());
                changed.run();
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setFont(getFont());
            g2.setColor(getModel().isRollover() ? INK : DIM);
            FontMetrics m = g2.getFontMetrics();
            g2.drawString(getText(), 20, (getHeight() - m.getHeight()) / 2 + m.getAscent());
            double y = getHeight() / 2.0;
            Path2D chevron = new Path2D.Double();
            if (isSelected()) {
                chevron.moveTo(4, y - 2);
                chevron.lineTo(8, y + 2);
                chevron.lineTo(12, y - 2);
            } else {
                chevron.moveTo(6, y - 4);
                chevron.lineTo(10, y);
                chevron.lineTo(6, y + 4);
            }
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(chevron);
            focusRing(g2, this, 10);
            g2.dispose();
        }
    }

    /** A slider whose track is lit up to the thumb, with a mark at {@code recommended}. */
    static JSlider slider(int min, int max, int value, int recommended) {
        JSlider slider = new JSlider(min, max, value);
        slider.setOpaque(false);
        slider.setSnapToTicks(true);
        slider.setMajorTickSpacing(1);
        slider.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        slider.setUI(new BasicSliderUI(slider) {
            @Override
            protected Dimension getThumbSize() {
                return new Dimension(22, 22);
            }

            @Override
            public void paintTrack(Graphics g) {
                Graphics2D g2 = smooth(g);
                double y = trackRect.y + trackRect.height / 2.0 - 3;
                double middle = thumbRect.x + thumbRect.width / 2.0;
                round(g2, LINE, null, trackRect.x, y, trackRect.width, 6, 6);
                round(g2, LAMP, null, trackRect.x, y, Math.max(6, middle - trackRect.x), 6, 6);
                if (recommended > min && recommended < max) {
                    round(g2, recommended <= slider.getValue() ? ON_LAMP : INK, null, xPositionForValue(recommended) - 1, y, 2, 6, 0);
                }
                g2.dispose();
            }

            @Override
            public void paintThumb(Graphics g) {
                Graphics2D g2 = smooth(g);
                if (slider.isFocusOwner()) round(g2, LAMP, null, thumbRect.x, thumbRect.y, 22, 22, 22);
                round(g2, INK, null, thumbRect.x + 3, thumbRect.y + 3, 16, 16, 16);
                g2.dispose();
            }

            @Override
            public void paintTicks(Graphics g) {
            }

            @Override
            public void paintFocus(Graphics g) {
            }
        });
        return slider;
    }

    static final class Bar extends JComponent {
        private int percent;

        Bar() {
            setPreferredSize(new Dimension(100, 6));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
        }

        void set(int value) {
            percent = Math.max(0, Math.min(100, value));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            round(g2, RAISED, null, 0, 0, getWidth(), 6, 6);
            if (percent > 0) round(g2, LAMP, null, 0, 0, Math.max(6, getWidth() * percent / 100.0), 6, 6);
            g2.dispose();
        }
    }

    // ---- Logo ----

    /** The R's upright and bowl on a 5 by 6 grid; its leg is the ray of light. */
    private static final String[] R = {"####.", "#...#", "#...#", "####.", "#....", "#...."};
    private static final Color FAR = new Color(0x9FB0E8);
    private static final Color NEAR = new Color(0xFFF6E2);

    /** The mark in a {@code size} square: an R of blocks lit by the ray that makes its leg. */
    static void mark(Graphics2D g, double size) {
        Graphics2D g2 = smooth(g);
        g2.scale(size / 64, size / 64);
        RoundRectangle2D tile = new RoundRectangle2D.Double(0, 0, 64, 64, 30, 30);
        g2.setPaint(new java.awt.GradientPaint(0, 0, new Color(0x2B3350), 0, 64, new Color(0x121622)));
        g2.fill(tile);
        double cell = 8.3;
        double x0 = 12.5;
        double y0 = 7.5;
        double hitX = x0 + 2.4 * cell;
        double hitY = y0 + 4 * cell;
        g2.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Double(hitX + 9, hitY + 7), 34, new float[] {0, 1},
                new Color[] {new Color(255, 160, 50, 150), new Color(255, 160, 50, 0)}));
        g2.fill(tile);
        Path2D ray = new Path2D.Double();
        ray.moveTo(hitX - 4.8, hitY - .4);
        ray.lineTo(hitX + 4.8, hitY - .4);
        ray.lineTo(hitX + 40, hitY + 30);
        ray.lineTo(hitX + 24, hitY + 30);
        ray.closePath();
        g2.setPaint(new java.awt.LinearGradientPaint((float) hitX, (float) hitY, (float) hitX + 26, (float) hitY + 24,
                new float[] {0, .35f, 1}, new Color[] {new Color(0xFFF3D0), LAMP, new Color(0xF0791A)}));
        // Cut to the tile as a shape: a clip would leave jagged corners.
        java.awt.geom.Area lit = new java.awt.geom.Area(ray);
        lit.intersect(new java.awt.geom.Area(tile));
        g2.fill(lit);
        for (int row = 0; row < R.length; row++) {
            for (int column = 0; column < 5; column++) {
                if (R[row].charAt(column) != '#') continue;
                double away = Math.min(1, Math.hypot(column - 2.2, (row - 3.4) * 1.1) / 4);
                double tone = size < 40 ? 1 : .94 + .06 * ((column * 7 + row * 5) % 3);
                g2.setColor(new Color(blend(NEAR.getRed(), FAR.getRed(), away, tone), blend(NEAR.getGreen(), FAR.getGreen(), away, tone),
                        blend(NEAR.getBlue(), FAR.getBlue(), away, tone)));
                // A hair wider than the cell, so neighbours meet without a seam.
                double x = x0 + column * cell;
                double y = y0 + row * cell;
                g2.fill(new java.awt.geom.Rectangle2D.Double(x, y, cell + .15, cell + .15));
                if (size < 40) continue;
                // Lit from below, where the ray leaves: each block has a bright foot and a shaded head.
                g2.setColor(new Color(20, 26, 60, 50));
                g2.fill(new java.awt.geom.Rectangle2D.Double(x, y, cell, 1.1));
                g2.setColor(new Color(255, 250, 235, 90));
                g2.fill(new java.awt.geom.Rectangle2D.Double(x, y + cell - 1.1, cell, 1.1));
            }
        }
        g2.dispose();
    }

    private static int blend(int a, int b, double part, double tone) {
        return (int) Math.min(255, (a + (b - a) * part) * tone);
    }

    static final class Logo extends JPanel {
        Logo() {
            setOpaque(false);
            Dimension size = new Dimension(320, 64);
            setPreferredSize(size);
            setMaximumSize(size);
            getAccessibleContext().setAccessibleName(Tr.t("RTX Remix para Minecraft", "RTX Remix for Minecraft"));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            mark(g2, 60);
            g2.setColor(INK);
            g2.setFont(sign(33));
            g2.drawString("RTX Remix", 76, 35);
            g2.setColor(DIM);
            g2.setFont(text(15));
            g2.drawString(Tr.t("para Minecraft", "for Minecraft"), 77, 56);
            g2.dispose();
        }
    }

    static List<BufferedImage> icons() {
        List<BufferedImage> icons = new ArrayList<>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            mark(image.createGraphics(), size);
            icons.add(image);
        }
        return icons;
    }

    // ---- Island ----

    /** The island, always turning slowly. It is only a picture: the mouse and keyboard do nothing to it. */
    static final class Island extends JPanel {
        /** What a frame may cost, in milliseconds, for the island to turn smoothly. */
        private static final double BUDGET = 18;
        /** Picture pixels along a side: from what a very slow computer manages to what is still worth drawing. */
        private static final double SMALLEST = 110;
        private static final double LARGEST = 1100;
        /** Radians per second: one turn takes about half a minute. */
        private static final double SPEED = .21;
        private static final double PITCH = .55;
        private transient Scene scene;
        private transient BufferedImage shown;
        private transient BufferedImage spare;
        private final javax.swing.Timer timer = new javax.swing.Timer(40, e -> tick());
        private double yaw = Math.PI / 4;
        private double time;
        private float fade;
        private double pixels = 260;
        private int grid = 1;
        private int steady;
        private long begun;
        private boolean drawing;
        private long last;

        Island() {
            setOpaque(false);
            getAccessibleContext().setAccessibleName(Tr.t("Isla de bloques en 3D que gira", "A turning 3D island of blocks"));
            Thread thread = new Thread(() -> {
                Scene made = new Scene();
                javax.swing.SwingUtilities.invokeLater(() -> {
                    scene = made;
                    timer.start();
                });
            }, "island");
            thread.setDaemon(true);
            thread.start();
        }

        /** Turns the island and has the next frame drawn, unless the window is minimised. */
        private void tick() {
            if (shown != null && !isDisplayable()) {
                timer.stop();
                return;
            }
            long now = System.nanoTime();
            double passed = Math.min(.1, (now - last) / 1e9);
            last = now;
            time += passed;
            yaw += SPEED * passed;
            java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(this);
            boolean minimised = window instanceof java.awt.Frame
                    && (((java.awt.Frame) window).getExtendedState() & java.awt.Frame.ICONIFIED) != 0;
            if (drawing || shown != null && (!isShowing() || minimised)) return;
            fade = Math.min(1, fade + .08f);
            double screen = getGraphicsConfiguration() == null ? 1 : getGraphicsConfiguration().getDefaultTransform().getScaleX();
            int size = (int) Math.min(side() * screen, pixels);
            int rays = grid;
            BufferedImage image = spare != null && spare.getWidth() == size ? spare
                    : new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
            double[] view = {yaw, .35 * Math.sin(time * 1.1), time};
            drawing = true;
            Thread thread = new Thread(() -> {
                long start = System.nanoTime();
                scene.draw(image, view[0], PITCH, view[1], view[2], rays);
                javax.swing.SwingUtilities.invokeLater(() -> {
                    spare = shown;
                    shown = image;
                    drawing = false;
                    begun = start;
                    repaint();
                });
            }, "island-frame");
            thread.setDaemon(true);
            thread.start();
        }

        /** Fits the picture's size to what a frame cost, drawing and painting; down at once, up little by little. */
        private void adapt(double took, int size) {
            double fits = size * Math.sqrt(BUDGET / Math.max(1, took));
            steady = took > BUDGET * 1.4 || took < BUDGET * .5 ? steady + 1 : 0;
            if (steady < (took > BUDGET ? 2 : 12)) return;
            steady = 0;
            if (grid == 2 && took > BUDGET) {
                grid = 1;
            } else if (grid == 1 && pixels >= LARGEST && took < BUDGET / 5) {
                grid = 2;
            } else {
                pixels = Math.max(SMALLEST, Math.min(LARGEST, Math.min(fits, pixels * 1.3)));
            }
        }

        private int side() {
            return Math.max(100, Math.min(getWidth(), getHeight()));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            int side = side();
            if (shown != null) {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.setComposite(java.awt.AlphaComposite.SrcOver.derive(fade));
                g2.drawImage(shown, (getWidth() - side) / 2, (getHeight() - side) / 2, side, side, null);
                g2.setComposite(java.awt.AlphaComposite.SrcOver);
                if (begun != 0) {
                    adapt((System.nanoTime() - begun) / 1e6, shown.getWidth());
                    begun = 0;
                }
            }
            g2.dispose();
        }
    }
}
