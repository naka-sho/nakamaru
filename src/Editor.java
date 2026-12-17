import javax.swing.*;
import javax.swing.event.*;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.nio.file.Path;

class Editor extends JSplitPane {
    static final Color BLUE = new Color(0x245ba1);
    private javax.swing.undo.CompoundEdit batch;
    final UndoManager undo = new UndoManager();
    static final Color GUTTER = new Color(0xf7f9fc), LINE = new Color(0xd9e8fa), CURRENT = new Color(0xeaf2fd), TEXT = new Color(0x1b2430), NUMBER = new Color(0x637b98), TICK = new Color(0x506784);
    static final Font RULER = new Font(Font.SANS_SERIF,Font.PLAIN,11);
    private Font eof, eofBase;
    final JTextArea area = new JTextArea() {
        // Paints the white background and the current-line band itself, so the dark desktop theme does not apply.
        @Override protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            g.setColor(Color.WHITE);
            g.fillRect(clip.x,clip.y,clip.width,clip.height);
            int h = getFontMetrics(getFont()).getHeight();
            g.setColor(CURRENT);
            g.fillRect(clip.x,getInsets().top+line()*h,clip.width,h);
            super.paintComponent(g);
            try {
                Rectangle2D r = modelToView2D(getDocument().getLength());
                if (r != null) {
                    if (eofBase != getFont()) { eofBase = getFont(); eof = eofBase.deriveFont(Font.BOLD, 12f); }
                    g.setColor(BLUE);
                    g.setFont(eof);
                    g.drawString("[EOF]", (int)r.getX()+3, (int)r.getMaxY()-4);
                }
            } catch (javax.swing.text.BadLocationException ignored) {}
        }
    };
    final JScrollPane scroll = new JScrollPane();
    Markdown preview;
    /** Set by the preview button; null follows the file extension. */
    Boolean previewChoice;
    void togglePreview() {
        previewChoice = preview == null;
        updatePreview();
    }
    void updatePreview() {
        boolean enabled = previewChoice != null ? previewChoice
            : path != null && path.getFileName().toString().matches("(?i).*\\.(md|markdown|mdown|mkd)");
        if (enabled == (preview != null)) return;
        preview = enabled ? new Markdown(area) : null;
        setRightComponent(preview);
        setDividerSize(enabled ? 7 : 0);
        if (enabled) {
            resetToPreferredSizes();
            SwingUtilities.invokeLater(() -> { if (preview != null) setDividerLocation(0.5); });
        }
    }
    Path path;
    TextFile saved;
    boolean dirty;
    final String untitled;
    private int lines, caretLine;
    final JComponent gutter = new JComponent() {
        // Computed from the line count: JTextArea.getPreferredSize() measures the longest line on every call.
        @Override public Dimension getPreferredSize() {
            int digits = Math.max(4, Integer.toString(area.getLineCount()).length());
            Insets in = area.getInsets();
            return new Dimension(14+digits*metrics().charWidth('0'), area.getLineCount()*metrics().getHeight()+in.top+in.bottom);
        }
        @Override protected void paintComponent(Graphics g) {
            background(g);
            g.setFont(area.getFont());
            FontMetrics fm = metrics();
            int h = fm.getHeight();
            Rectangle clip = g.getClipBounds();
            int current = line();
            for (int i = Math.max(0,(clip.y-4)/h); i < area.getLineCount() && i*h < clip.y+clip.height; i++) {
                if (i == current) {
                    g.setColor(LINE);
                    g.fillRect(0,4+i*h,getWidth()-1,h);
                }
                g.setColor(i == current ? BLUE : NUMBER);
                String n = Integer.toString(i+1);
                g.drawString(n,getWidth()-7-fm.stringWidth(n),4+i*h+fm.getAscent());
            }
        }
    };
    final JComponent ruler = new JComponent() {
        // Painting is clipped, so a wide fixed size avoids measuring the text on every layout.
        @Override public Dimension getPreferredSize() { return new Dimension(Short.MAX_VALUE,22); }
        @Override protected void paintComponent(Graphics g) {
            background(g);
            g.setFont(RULER);
            g.setColor(TICK);
            Rectangle clip = g.getClipBounds();
            int w = metrics().charWidth('0');
            for (int i = Math.max(0,clip.x/w-3); i*w < clip.x+clip.width; i++) {
                int x = 6+i*w;
                g.drawLine(x,i%5==0 ? 14 : 18,x,21);
                if (i%10==0) g.drawString(""+i,x-3,12);
            }
            try {
                Rectangle2D caret = area.modelToView2D(area.getCaretPosition());
                if (caret == null) return;
                int x = (int)caret.getX();
                g.setColor(BLUE);
                g.fillPolygon(new int[]{x-5,x+5,x},new int[]{14,14,22},3);
            } catch (javax.swing.text.BadLocationException ignored) {}
        }
    };
    static void background(Graphics g) {
        Rectangle r = g.getClipBounds();
        g.setColor(GUTTER);
        g.fillRect(r.x,r.y,r.width,r.height);
    }
    private void repaintRow(int i) {
        int h = metrics().getHeight();
        gutter.repaint(0,4+i*h,gutter.getWidth(),h);
        area.repaint(0,area.getInsets().top+i*h,area.getWidth(),h);
    }
    FontMetrics metrics() { return area.getFontMetrics(area.getFont()); }
    int line() { return area.getDocument().getDefaultRootElement().getElementIndex(area.getCaretPosition()); }
    String title() { return (dirty ? "* " : "") + (path == null ? untitled : path.getFileName()); }

    void replace(String text) {
        batch = new javax.swing.undo.CompoundEdit();
        try {
            area.replaceSelection(text);
        } finally {
            batch.end();
            undo.addEdit(batch);
            batch = null;
        }
    }

    Editor(String name, Path path, TextFile file, Runnable refresh) {
        this.path = path;
        saved = file;
        untitled = name;
        area.setFont(new Font(Font.MONOSPACED,Font.PLAIN,16));
        area.setTabSize(4);
        area.setMargin(new Insets(4,6,4,55));
        area.setOpaque(false);
        area.setForeground(TEXT);
        area.setCaretColor(Color.BLACK);
        area.putClientProperty("caretWidth",2);
        area.setSelectionColor(BLUE);
        area.setSelectedTextColor(Color.WHITE);
        area.setText(file.text());
        area.setCaretPosition(0);
        setBorder(null);
        setResizeWeight(0.5);
        setLeftComponent(scroll);
        setRightComponent(null);
        setDividerSize(0);
        scroll.setMinimumSize(new Dimension(120,80));
        scroll.setViewportView(area);
        scroll.setRowHeaderView(gutter);
        scroll.setColumnHeaderView(ruler);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER,new JPanel());
        updatePreview();
        area.getDocument().addUndoableEditListener(e -> {
            if (batch == null) undo.addEdit(e.getEdit());
            else batch.addEdit(e.getEdit());
        });
        area.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { changedUpdate(e); }
            public void removeUpdate(DocumentEvent e) { changedUpdate(e); }
            public void changedUpdate(DocumentEvent e) {
                dirty = true;
                if (preview != null) preview.schedule();
                if (area.getLineCount() != lines) {
                    lines = area.getLineCount();
                    gutter.revalidate();
                    gutter.repaint();
                }
                refresh.run();
            }
        });
        lines = area.getLineCount();
        area.addCaretListener(e -> {
            int now = line();
            if (now != caretLine) {
                repaintRow(caretLine);
                repaintRow(now);
                caretLine = now;
            }
            ruler.repaint();
            refresh.run();
        });
    }
}
