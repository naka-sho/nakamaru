import javax.swing.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public class DesktopSmoke {
    static Nakamaru app;
    public static void main(String[] args) throws Exception {
        try {
            SwingUtilities.invokeAndWait(() -> {
                app = new Nakamaru();
                app.setVisible(true);
                app.open(Path.of("README.md"),null);
                assert app.current().preview != null;
                assert !Markdown.html("![x](https://example.org/a) <img src='file:///abc'>").contains("<img");
                assert Markdown.html("|a|b|\n|---|---|\n|1|2|").contains("<table>");
                app.area().insert("# 編集テスト\n",0);
                app.area().setCaretPosition(0);
            });
            Thread.sleep(750);
            SwingUtilities.invokeAndWait(() -> {
                Editor e = app.current();
                assert e.preview.getWidth()>300;
                assert ((JEditorPane)e.preview.getViewport().getView()).getText().contains("<h1>");
                BufferedImage image = new BufferedImage(1000,700,BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                app.printAll(g);
                g.dispose();
                try { ImageIO.write(image,"png",Path.of("build/markdown.png").toFile()); }
                catch(Exception ex) { throw new RuntimeException(ex); }
                app.blank();
                assert app.current().getRightComponent()==null;
                JPanel header = (JPanel)app.tabs.getTabComponentAt(1);
                ((JButton)header.getComponent(1)).doClick();
                assert app.current()==e && app.tabs.getTabCount()==1;
                e.path = Path.of("demo.txt");
                e.updatePreview();
                assert e.getRightComponent()==null;
                app.previewButton.doClick();
                assert e.preview != null && app.previewButton.isSelected();
                app.previewButton.doClick();
                assert e.getRightComponent()==null && !app.previewButton.isSelected();
            });
        } finally { SwingUtilities.invokeAndWait(()->app.dispose()); }
        System.out.println("Desktop OK");
    }
}
