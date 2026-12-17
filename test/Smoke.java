import java.nio.file.*;
import javax.swing.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public class Smoke {
    public static void main(String[] args) throws Exception {
        Path p = Files.createTempFile(Path.of("build"),"編集", ".txt");
        try {
            for(String enc:TextFile.ENCODINGS) for(String nl:new String[]{"\r\n","\n","\r"}) {
                TextFile f = new TextFile("日本語\nテスト\n",enc,nl);
                f.write(p);
                assert f.equals(TextFile.read(p,enc.equals("EUC-JP") ? enc : null));
            }
            byte[] old = Files.readAllBytes(p);
            try {
                new TextFile("😀","Windows-31J","\n").write(p);
                throw new AssertionError();
            } catch(java.nio.charset.CharacterCodingException expected) {}
            assert java.util.Arrays.equals(old,Files.readAllBytes(p));
            SwingUtilities.invokeAndWait(()->{
                Nakamaru n = new Nakamaru();
                try {
                    n.setVisible(true);
                    n.open(p,null);
                    assert n.tabs.getTabCount()==1;
                    n.area().append("日本語の編集\n");
                    n.area().setCaretPosition(0);
                    n.query.setText("日本語");
                    n.find(false);
                    assert n.area().getSelectionStart()==0;
                    n.find(false);
                    assert n.area().getSelectionStart()==8;
                    n.find(true);
                    assert n.area().getSelectionStart()==0;
                    n.regex.setSelected(true);
                    n.query.setText("(日本)語");
                    n.replacement.setText("$1語入力");
                    n.replaceAll();
                    assert n.area().getText().equals("日本語入力\nテスト\n日本語入力の編集\n");
                    n.current().undo.undo();
                    assert n.area().getText().equals("日本語\nテスト\n日本語の編集\n");
                    n.current().undo.redo();
                    n.area().select(0,3);
                    n.replaceOne();
                    assert n.area().getText().startsWith("日本語入力入力");
                    n.current().undo.undo();
                    assert n.save(false);
                    n.blank();
                    n.cycle(-1);
                    n.validate();
                    BufferedImage image = new BufferedImage(1000,700,BufferedImage.TYPE_INT_RGB);
                    var g = image.createGraphics();
                    n.printAll(g);
                    g.dispose();
                    ImageIO.write(image,"png",Path.of("build/preview.png").toFile());
                } catch(Exception ex) { throw new RuntimeException(ex); }
                finally { n.dispose(); }
            });
            assert TextFile.read(p,null).text().equals("日本語入力\nテスト\n日本語入力の編集\n");
            System.out.println("OK");
        } finally { Files.deleteIfExists(p); }
    }
}
