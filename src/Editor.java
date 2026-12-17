import javax.swing.*;
import javax.swing.event.*;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.nio.file.Path;

class Editor extends JScrollPane {
    static final Color BLUE = new Color(0x245ba1);
    private javax.swing.undo.CompoundEdit batch;
    final UndoManager undo = new UndoManager();
    final JTextArea area = new JTextArea() {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            try {
                Rectangle2D r = modelToView2D(getDocument().getLength());
                if (r != null) {
                    g.setColor(BLUE);
                    g.setFont(getFont().deriveFont(Font.BOLD, 12f));
                    g.drawString("[EOF]", (int)r.getX()+3, (int)r.getMaxY()-4);
                }
            } catch (javax.swing.text.BadLocationException ignored) {}
        }
    };
    Path path;
    TextFile saved;
    boolean dirty;
    final String untitled;
    final JComponent gutter = new JComponent() {
        @Override public Dimension getPreferredSize() {
            int digits = Math.max(4, Integer.toString(area.getLineCount()).length());
            return new Dimension(14+digits*metrics().charWidth('0'), area.getPreferredSize().height);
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
                    g.setColor(new Color(0xd9e8fa));
                    g.fillRect(0,4+i*h,getWidth()-1,h);
                }
                g.setColor(i == current ? BLUE : new Color(0x637b98));
                String n = Integer.toString(i+1);
                g.drawString(n,getWidth()-7-fm.stringWidth(n),4+i*h+fm.getAscent());
            }
        }
    };
    final JComponent ruler = new JComponent() {
        @Override public Dimension getPreferredSize() {
            return new Dimension(area.getPreferredSize().width,22);
        }
        @Override protected void paintComponent(Graphics g) {
            background(g);
            g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,11));
            g.setColor(new Color(0x506784));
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
        g.setColor(new Color(0xf0f4f9));
        g.fillRect(r.x,r.y,r.width,r.height);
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
        area.setSelectionColor(BLUE);
        area.setSelectedTextColor(Color.WHITE);
        area.setText(file.text());
        area.setCaretPosition(0);
        setViewportView(area);
        setRowHeaderView(gutter);
        setColumnHeaderView(ruler);
        setCorner(UPPER_LEFT_CORNER,new JPanel());
        area.getDocument().addUndoableEditListener(e -> {
            if (batch == null) undo.addEdit(e.getEdit());
            else batch.addEdit(e.getEdit());
        });
        area.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { changedUpdate(e); }
            public void removeUpdate(DocumentEvent e) { changedUpdate(e); }
            public void changedUpdate(DocumentEvent e) {
                dirty = true;
                gutter.revalidate();
                gutter.repaint();
                refresh.run();
            }
        });
        area.addCaretListener(e -> {
            gutter.repaint();
            ruler.repaint();
            refresh.run();
        });
    }
}
