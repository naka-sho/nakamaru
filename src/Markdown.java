import java.awt.*;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.*;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Markdown preview. Parsing runs on a worker thread; on the EDT only the top-level blocks
 * that changed are replaced, so the HTML views of the rest of the document keep their layout.
 */
final class Markdown extends JScrollPane {
    private static final List<org.commonmark.Extension> extensions = List.of(TablesExtension.create());
    private static final Parser parser = Parser.builder().extensions(extensions).build();
    private static final HtmlRenderer renderer = HtmlRenderer.builder().extensions(extensions)
        .escapeHtml(true).sanitizeUrls(true).build();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r,"markdown-preview");
        t.setDaemon(true);
        return t;
    });
    private static final String HEAD = """
        <html><head><style>
        body { font-family: Dialog; font-size: 12pt; color: #22334a; margin: 14px; }
        h1, h2, h3 { color: #164a83; margin-top: 12px; margin-bottom: 7px; }
        h1 { font-size: 21pt; } h2 { font-size: 16pt; } h3 { font-size: 14pt; }
        p, ul, ol { margin-top: 6px; margin-bottom: 8px; }
        pre, code { background-color: #eef3fa; font-family: Monospaced; }
        pre { padding: 8px; } blockquote { color: #51637b; margin-left: 12px; }
        th, td { padding: 5px; border: 1px solid #cbd6e3; }
        th { background-color: #e6effa; } a { color: #175aab; }
        </style></head><body>
        """, TAIL = "</body></html>";
    private final JEditorPane pane = new JEditorPane();
    private final HTMLEditorKit kit = new HTMLEditorKit();
    private final Timer delay;
    private final JTextArea source;
    /** HTML of each top-level block, one per body element of the shown document; null when they do not line up. */
    private List<String> shown;
    private int generation;

    Markdown(JTextArea source) {
        this.source = source;
        pane.setEditable(false);
        pane.setEditorKit(kit);
        pane.setBackground(Color.WHITE);
        // Keep the reader's scroll position while blocks are replaced.
        ((DefaultCaret)pane.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        setViewportView(pane);
        setMinimumSize(new Dimension(120,80));
        JLabel title = new JLabel("  Markdown プレビュー");
        title.setForeground(Editor.BLUE);
        title.setOpaque(true);
        title.setBackground(Editor.GUTTER);
        title.setPreferredSize(new Dimension(160,22));
        setColumnHeaderView(title);
        delay = new Timer(220,e -> render());
        delay.setRepeats(false);
        render();
    }
    void schedule() { delay.restart(); }
    @Override public void removeNotify() { delay.stop(); generation++; super.removeNotify(); }

    static List<String> blocks(String text) {
        Node root = parser.parse(text);
        // Avoid fetching network URLs or reading local files from untrusted documents.
        root.accept(new AbstractVisitor() {
            @Override public void visit(org.commonmark.node.Image image) {
                image.insertBefore(new Text("[画像] "));
                while (image.getFirstChild()!=null) image.insertBefore(image.getFirstChild());
                image.unlink();
            }
        });
        List<String> blocks = new ArrayList<>();
        for (Node n = root.getFirstChild(); n != null; n = n.getNext()) {
            String html = renderer.render(n).strip();
            if (!html.isEmpty()) blocks.add(html);
        }
        return blocks;
    }
    static String html(String text) { return HEAD + String.join("",blocks(text)) + TAIL; }

    /** Parses the current text off the EDT; only the newest request is shown. */
    void render() {
        String text = source.getText();
        int id = ++generation;
        worker.execute(() -> {
            List<String> blocks;
            try { blocks = blocks(text); }
            catch (RuntimeException ex) { blocks = null; }
            List<String> result = blocks;
            SwingUtilities.invokeLater(() -> { if (id == generation) show(result); });
        });
    }
    private void show(List<String> blocks) {
        if (blocks == null) {
            shown = null;
            pane.setText("プレビューを表示できませんでした。");
            return;
        }
        if (shown != null && pane.getDocument() instanceof HTMLDocument doc && update(doc,blocks)) {
            shown = blocks;
            return;
        }
        var doc = (HTMLDocument)kit.createDefaultDocument();
        try {
            kit.read(new StringReader(HEAD + String.join("",blocks) + TAIL),doc,0);
        } catch (java.io.IOException | javax.swing.text.BadLocationException ex) {
            shown = null;
            pane.setText("プレビューを表示できませんでした。");
            return;
        }
        int y = getVerticalScrollBar().getValue();
        pane.setDocument(doc);
        Element body = body(doc);
        shown = body != null && body.getElementCount() == blocks.size() ? blocks : null;
        SwingUtilities.invokeLater(()->getVerticalScrollBar().setValue(y));
    }
    /** Replaces the changed run of blocks in place; false means the caller must rebuild the document. */
    private boolean update(HTMLDocument doc, List<String> blocks) {
        Element body = body(doc);
        List<String> old = shown;
        if (body == null || body.getElementCount() != old.size()) return false;
        int n = Math.min(old.size(),blocks.size()), start = 0, same = 0;
        while (start < n && old.get(start).equals(blocks.get(start))) start++;
        while (same < n-start && old.get(old.size()-1-same).equals(blocks.get(blocks.size()-1-same))) same++;
        int oldEnd = old.size()-same, newEnd = blocks.size()-same;
        if (start == oldEnd && start == newEnd) return true;
        String html = String.join("",blocks.subList(start,newEnd));
        try {
            for (int i = oldEnd-1; i > start; i--) doc.removeElement(body.getElement(i));
            if (start < oldEnd) {
                if (html.isEmpty()) doc.removeElement(body.getElement(start));
                else doc.setOuterHTML(body.getElement(start),html);
            }
            else if (start > 0) doc.insertAfterEnd(body.getElement(start-1),html);
            else if (!old.isEmpty()) doc.insertBeforeStart(body.getElement(0),html);
            else return false;
        } catch (java.io.IOException | javax.swing.text.BadLocationException | RuntimeException ex) {
            return false;
        }
        body = body(doc);
        return body != null && body.getElementCount() == blocks.size();
    }
    private static Element body(HTMLDocument doc) {
        Element root = doc.getDefaultRootElement();
        for (int i = 0; i < root.getElementCount(); i++)
            if ("body".equals(root.getElement(i).getName())) return root.getElement(i);
        return null;
    }
}
