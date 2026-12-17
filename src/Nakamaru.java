import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.regex.*;
import javax.swing.*;
import static javax.swing.JOptionPane.*;

public class Nakamaru extends JFrame {
    final JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP,JTabbedPane.SCROLL_TAB_LAYOUT);
    final JLabel position = new JLabel(), format = new JLabel();
    final JToolBar tools = new JToolBar();
    final JToggleButton previewButton = new JToggleButton();
    final JMenuBar bar = new JMenuBar();
    final JTextField query = new JTextField(26), replacement = new JTextField(26);
    final JCheckBox regex = new JCheckBox("正規表現"), exact = new JCheckBox("大文字と小文字を区別");
    Resident resident;
    int serial;
    Path directory = Path.of("").toAbsolutePath();

    public static void main(String[] args) {
        Locale.setDefault(Locale.JAPAN);
        // --show [files...] is the launcher and "Open with" entry; --startup is the login entry.
        boolean residentMode = args.length >= 1 && ("--startup".equals(args[0]) || "--show".equals(args[0]));
        boolean background = residentMode && "--startup".equals(args[0]);
        java.util.List<Path> files = new java.util.ArrayList<>();
        for (int i = residentMode ? 1 : 0; i < args.length; i++) files.add(Path.of(args[i]).toAbsolutePath());
        Resident resident = null;
        java.io.IOException failure = null;
        if (residentMode) {
            // Check for a running instance before loading any UI: a second launch then exits at once.
            try {
                resident = Resident.acquire(background,files);
                if (resident == null) return;
            } catch (java.io.IOException ex) { failure = ex; }
        }
        Resident owned = resident;
        java.io.IOException startFailure = failure;
        SwingUtilities.invokeLater(() -> {
            lookAndFeel();
            ImeEnter.install();
            Nakamaru app = new Nakamaru();
            if (residentMode) {
                java.io.IOException error = startFailure;
                if (owned != null) {
                    app.resident = owned;
                    try {
                        owned.start(app,background,files);
                        return;
                    } catch (java.io.IOException ex) {
                        owned.stop();
                        app.resident = null;
                        error = ex;
                    }
                }
                app.setVisible(true);
                app.error("常駐モードを開始できませんでした。",error);
            } else app.setVisible(true);
            for (Path f : files) app.open(f, null);
        });
    }

    /** A light theme of its own, so menus and toolbar stay white whatever the desktop theme is. */
    static void lookAndFeel() {
        UIManager.put("swing.boldMetal",Boolean.FALSE);
        javax.swing.plaf.metal.MetalLookAndFeel.setCurrentTheme(new javax.swing.plaf.metal.DefaultMetalTheme() {
            final javax.swing.plaf.ColorUIResource white = new javax.swing.plaf.ColorUIResource(Color.WHITE),
                line = new javax.swing.plaf.ColorUIResource(0xc9d3df), hover = new javax.swing.plaf.ColorUIResource(0xdbe7f6),
                accent = new javax.swing.plaf.ColorUIResource(Editor.BLUE), text = new javax.swing.plaf.ColorUIResource(0x1b2430);
            @Override public String getName() { return "nakamaru"; }
            @Override protected javax.swing.plaf.ColorUIResource getPrimary1() { return accent; }
            @Override protected javax.swing.plaf.ColorUIResource getPrimary2() { return hover; }
            @Override protected javax.swing.plaf.ColorUIResource getPrimary3() { return hover; }
            @Override protected javax.swing.plaf.ColorUIResource getSecondary1() { return line; }
            @Override protected javax.swing.plaf.ColorUIResource getSecondary2() { return line; }
            @Override protected javax.swing.plaf.ColorUIResource getSecondary3() { return white; }
            @Override protected javax.swing.plaf.ColorUIResource getBlack() { return text; }
            @Override public javax.swing.plaf.ColorUIResource getMenuSelectedForeground() { return text; }
        });
        try { UIManager.setLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel()); }
        catch (Exception ignored) {}
    }

    Nakamaru() {
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                if (resident != null && resident.inTray()) setVisible(false);
                else quit();
            }
        });
        setJMenuBar(bar);
        tools.setFloatable(false);
        tools.setRollover(true);
        add(tools, BorderLayout.NORTH);
        add(tabs);
        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createEmptyBorder(4,10,4,12));
        status.add(position,BorderLayout.WEST);
        status.add(format,BorderLayout.EAST);
        add(status,BorderLayout.SOUTH);
        JMenu file = menu("ファイル",'F');
        item(file,"新規作成","ctrl N",this::blank,true);
        item(file,"開く","ctrl O",this::choose,true);
        item(file,"上書き保存","ctrl S",()->save(false),true);
        item(file,"名前を付けて保存","ctrl shift S",()->save(true),false);
        file.addSeparator();
        item(file,"閉じる","ctrl W",()->closeTab(current()),false);
        item(file,"終了","alt F4",this::quit,false);
        tools.addSeparator();
        JMenu edit = menu("編集",'E');
        item(edit,"元に戻す","ctrl Z",()->{ if(current().undo.canUndo()) current().undo.undo(); },true);
        item(edit,"やり直し","ctrl Y",()->{ if(current().undo.canRedo()) current().undo.redo(); },true);
        edit.addSeparator();
        item(edit,"切り取り","ctrl X",()->area().cut(),false);
        item(edit,"コピー","ctrl C",()->area().copy(),false);
        item(edit,"貼り付け","ctrl V",()->area().paste(),false);
        item(edit,"すべて選択","ctrl A",()->area().selectAll(),false);
        tools.addSeparator();
        JMenu search = menu("検索",'S');
        item(search,"検索","ctrl F",()->dialog(false),true);
        item(search,"下候補","F3",()->find(false),true);
        item(search,"上候補","shift F3",()->find(true),true);
        item(search,"置換","ctrl H",()->dialog(true),true);
        item(search,"指定行へ移動","ctrl G",this::jump,false);
        JMenu view = menu("表示",'V');
        item(view,"拡大","ctrl EQUALS",()->zoom(2),false);
        item(view,"縮小","ctrl MINUS",()->zoom(-2),false);
        item(view,"標準サイズ","ctrl 0",()->zoom(0),false);
        view.addSeparator();
        item(view,"Markdownプレビュー","ctrl shift M",this::togglePreview,false);
        tools.addSeparator();
        previewButton.setAction(view.getItem(view.getItemCount()-1).getAction());
        previewButton.setText("プレビュー");
        previewButton.setFocusable(false);
        previewButton.setToolTipText("Markdownプレビューの表示／非表示  ctrl shift M");
        previewButton.setMargin(new Insets(4,8,4,8));
        tools.add(previewButton);
        JMenu window = menu("ウィンドウ",'W');
        item(window,"次のタブ","ctrl PAGE_DOWN",()->cycle(1),false);
        item(window,"前のタブ","ctrl PAGE_UP",()->cycle(-1),false);
        item(menu("ヘルプ",'H'),"バージョン情報","F1",()->showMessageDialog(this,
            "nakamaru 1.1\nJava "+Runtime.version()+"\n日本語テキストエディタ"),false);
        tabs.addChangeListener(e->{ refresh(); if(current()!=null) area().requestFocusInWindow(); });
        blank();
        setSize(1000,700);
        setLocationRelativeTo(null);
    }

    JMenu menu(String name,char key) {
        JMenu m = bar.add(new JMenu(name+"("+key+")"));
        m.setMnemonic(key);
        return m;
    }
    void item(JMenu menu,String name,String key,Runnable fn,boolean tool) {
        Action action = new AbstractAction(name) {
            public void actionPerformed(ActionEvent event) { fn.run(); }
        };
        menu.add(action).setAccelerator(KeyStroke.getKeyStroke(key));
        if(tool) {
            JButton b = tools.add(action);
            b.setFocusable(false);
            b.setToolTipText(name+"  "+key);
            b.setMargin(new Insets(4,8,4,8));
        }
    }
    Editor current() { return (Editor)tabs.getSelectedComponent(); }
    JTextArea area() { return current().area; }
    void cycle(int step) { tabs.setSelectedIndex(Math.floorMod(tabs.getSelectedIndex()+step,tabs.getTabCount())); }
    void zoom(int step) {
        int size = step==0 ? 16 : Math.clamp(area().getFont().getSize()+step,8,64);
        area().setFont(area().getFont().deriveFont((float)size));
        current().gutter.revalidate();
        current().repaint();
        refresh();
    }
    void togglePreview() {
        current().togglePreview();
        refresh();
    }
    void refresh() {
        Editor e = current();
        if(e==null) return;
        previewButton.setSelected(e.preview != null);
        int i = tabs.getSelectedIndex();
        if (!tabs.getTitleAt(i).equals(e.title())) {
            tabs.setTitleAt(i,e.title());
            if (tabs.getTabComponentAt(i) instanceof JPanel header)
                ((JLabel)header.getComponent(0)).setText(e.title());
        }
        String title = e.title()+" - nakamaru";
        if (!title.equals(getTitle())) setTitle(title);
        int line = e.line();
        int start = area().getDocument().getDefaultRootElement().getElement(line).getStartOffset();
        int selected = area().getSelectionEnd()-area().getSelectionStart();
        position.setText((line+1)+" 行  "+(area().getCaretPosition()-start+1)+" 列     全 "+area().getLineCount()+" 行"
            +(selected>0 ? "     "+selected+" 文字選択中" : ""));
        format.setText(e.saved.encoding()+"    |    "+newlineName(e.saved.newline())+"    |    "+area().getFont().getSize()+" pt");
    }
    String newlineName(String s) { return s.equals("\r\n") ? "CRLF" : s.equals("\r") ? "CR" : "LF"; }
    void blank() { addFile(null,new TextFile("","UTF-8",System.lineSeparator())); }
    void addFile(Path path,TextFile content) {
        Editor e = new Editor(path==null ? "無題"+(++serial) : "",path,content,this::refresh);
        JPopupMenu popup = new JPopupMenu();
        for(Component c : bar.getMenu(1).getMenuComponents())
            if(c instanceof JMenuItem mi) popup.add(mi.getAction()); else popup.addSeparator();
        e.area.setComponentPopupMenu(popup);
        for (int i=0;i<bar.getMenuCount();i++) {
            for (Component c : bar.getMenu(i).getMenuComponents()) {
                if (c instanceof JMenuItem mi) {
                    e.area.getInputMap().put(mi.getAccelerator(),mi.getAction());
                    e.area.getActionMap().put(mi.getAction(),mi.getAction());
                }
            }
        }
        tabs.addTab(e.title(),null,e,path==null ? null : path.toString());
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
        header.setOpaque(false);
        JLabel label = new JLabel(e.title());
        label.putClientProperty("html.disable",Boolean.TRUE);
        header.add(label);
        JButton close = new JButton("×");
        close.setFont(close.getFont().deriveFont(16f));
        close.setFocusable(false);
        close.setMargin(new Insets(0,3,0,3));
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setToolTipText("タブを閉じる");
        close.addActionListener(event -> closeTab(e));
        header.add(close);
        tabs.setTabComponentAt(tabs.indexOfComponent(e),header);
        tabs.setSelectedComponent(e);
    }
    void closeTab(Editor e) {
        Editor previous = current();
        tabs.setSelectedComponent(e);
        if (confirm()) {
            tabs.remove(e);
            if (previous != e) tabs.setSelectedComponent(previous);
            if (current()==null) blank();
        }
        area().requestFocusInWindow();
    }
    Editor owner(Path path) {
        for(int i=0;i<tabs.getTabCount();i++) {
            Editor e = (Editor)tabs.getComponentAt(i);
            if(path.equals(e.path)) return e;
        }
        return null;
    }
    void choose() {
        JFileChooser chooser = new JFileChooser(directory.toFile());
        JComboBox<String> enc = new JComboBox<>(TextFile.ENCODINGS);
        enc.insertItemAt("自動判定",0);
        enc.setSelectedIndex(0);
        JPanel panel = new JPanel(new GridLayout(0,1));
        panel.add(new JLabel("文字コード"));
        panel.add(enc);
        chooser.setAccessory(panel);
        chooser.setMultiSelectionEnabled(true);
        if(chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)
            for(var f:chooser.getSelectedFiles()) open(f.toPath(),enc.getSelectedIndex()==0 ? null : (String)enc.getSelectedItem());
    }
    void open(Path path,String encoding) {
        try {
            path = path.toRealPath();
            Editor other = owner(path);
            if(other!=null) { tabs.setSelectedComponent(other); return; }
            TextFile f = TextFile.read(path,encoding);
            if(f.text().contains("\0")) throw new java.io.IOException("バイナリファイルの可能性があります");
            directory = path.getParent();
            if(tabs.getTabCount()==1 && current().path==null && !current().dirty) tabs.remove(current());
            addFile(path,f);
        } catch(Exception ex) { error("開けませんでした。文字コードとファイルを確認してください。\n"+path,ex); }
    }
    void error(String msg,Exception e) { showMessageDialog(this,msg+"\n"+e.getMessage(),"nakamaru",ERROR_MESSAGE); }
    boolean save(boolean as) {
        Editor e = current();
        Path path = e.path;
        String encoding = e.saved.encoding(), newline = e.saved.newline();
        try {
            if(as || path==null) {
                JFileChooser chooser = new JFileChooser(directory.toFile());
                if(path!=null) chooser.setSelectedFile(path.toFile());
                JComboBox<String> enc = new JComboBox<>(TextFile.ENCODINGS);
                enc.setSelectedItem(encoding);
                JComboBox<String> lines = new JComboBox<>(new String[]{"LF","CRLF","CR"});
                lines.setSelectedItem(newlineName(newline));
                JPanel p = new JPanel(new GridLayout(0,1));
                p.add(new JLabel("文字コード")); p.add(enc);
                p.add(new JLabel("改行コード")); p.add(lines);
                chooser.setAccessory(p);
                if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION) return false;
                path = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
                if(Files.exists(path)) {
                    path = path.toRealPath();
                    if(owner(path)!=null && owner(path)!=e) {
                        showMessageDialog(this,"別のタブで開いているファイルです。");
                        return false;
                    }
                    if(showConfirmDialog(this,path+"\n上書きしますか？","保存",YES_NO_OPTION)!=YES_OPTION) return false;
                }
                encoding = (String)enc.getSelectedItem();
                newline = new String[]{"\n","\r\n","\r"}[lines.getSelectedIndex()];
            }
            TextFile f = new TextFile(area().getText(),encoding,newline);
            f.write(path);
            e.saved = f;
            e.path = path;
            e.updatePreview();
            directory = path.getParent();
            e.dirty = false;
            tabs.setToolTipTextAt(tabs.getSelectedIndex(),path.toString());
            refresh();
            return true;
        } catch(Exception ex) { error("保存できませんでした。文字コードと保存先を確認してください。",ex); return false; }
    }
    boolean confirm() {
        if(!current().dirty || area().getText().equals(current().saved.text())) return true;
        int answer = showConfirmDialog(this,current().title()+" の変更を保存しますか？","nakamaru",YES_NO_CANCEL_OPTION);
        return answer==NO_OPTION || answer==YES_OPTION && save(false);
    }
    void quit() {
        if (!isVisible() && resident != null) resident.show(this);
        for(int i=0;i<tabs.getTabCount();i++) {
            tabs.setSelectedIndex(i);
            if(!confirm()) return;
        }
        if (resident != null) resident.stop();
        dispose();
    }
    void jump() {
        String n = showInputDialog(this,"行番号（1 ～ "+area().getLineCount()+"）");
        if(n==null) return;
        try { area().setCaretPosition(area().getLineStartOffset(Integer.parseInt(n.trim())-1)); }
        catch(Exception ex) { showMessageDialog(this,"範囲内の行番号を入力してください。"); }
    }
    void dialog(boolean replace) {
        String selected = area().getSelectedText();
        if((!replace || query.getText().isEmpty()) && selected!=null && !selected.contains("\n")) query.setText(selected);
        JPanel p = new JPanel(new GridLayout(0,1));
        p.add(new JLabel("検索する文字列")); p.add(query);
        if(replace) { p.add(new JLabel("置換後の文字列")); p.add(replacement); }
        p.add(regex); p.add(exact);
        SwingUtilities.invokeLater(()->{ query.requestFocusInWindow(); query.selectAll(); });
        String[] buttons = replace ? new String[]{"次を検索","置換して次へ","すべて置換","キャンセル"} : new String[]{"下候補","上候補","キャンセル"};
        int result = showOptionDialog(this,p,replace?"置換":"検索",DEFAULT_OPTION,PLAIN_MESSAGE,null,buttons,buttons[0]);
        if(result<0 || result==buttons.length-1 || query.getText().isEmpty()) return;
        if(replace && result==2) replaceAll();
        else if(replace && result==1) replaceOne();
        else find(result==1);
    }
    Pattern pattern() {
        int flags = exact.isSelected()?0:Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE;
        return Pattern.compile(query.getText(),flags | (regex.isSelected()?Pattern.MULTILINE:Pattern.LITERAL));
    }
    void find(boolean previous) {
        if(query.getText().isEmpty()) { dialog(false); return; }
        try {
            Matcher m = pattern().matcher(area().getText());
            int a=-1,b=-1,wrapA=-1,wrapB=-1;
            while(m.find()) {
                if(previous || wrapA<0) { wrapA=m.start(); wrapB=m.end(); }
                if(previous ? m.end()<=area().getSelectionStart() : m.start()>=area().getSelectionEnd()) {
                    if(m.start()==m.end() && m.start()==area().getCaretPosition()) continue;
                    a=m.start(); b=m.end();
                    if(!previous) break;
                }
            }
            if(a<0) { a=wrapA; b=wrapB; }
            if(a<0) showMessageDialog(this,"見つかりませんでした。");
            else { area().requestFocusInWindow(); area().select(a,b); }
        } catch(PatternSyntaxException ex) { error("正規表現を確認してください。",ex); }
    }
    void replaceOne() {
        try {
            Matcher m = pattern().matcher(area().getText());
            int start = area().getSelectionStart();
            if (m.find(start) && m.start()==start && m.end()==area().getSelectionEnd()) {
                String value = replacement.getText();
                if (regex.isSelected()) {
                    StringBuilder out = new StringBuilder();
                    m.appendReplacement(out,value);
                    value = out.substring(start);
                }
                current().replace(value);
            }
            find(false);
        } catch(IllegalArgumentException | IndexOutOfBoundsException ex) { error("検索・置換の式を確認してください。",ex); }
    }
    void replaceAll() {
        try {
            Matcher m = pattern().matcher(area().getText());
            String value = replacement.getText();
            if(!regex.isSelected()) value = Matcher.quoteReplacement(value);
            StringBuilder out = new StringBuilder();
            int count=0;
            while(m.find()) { m.appendReplacement(out,value); count++; }
            if(count>0) {
                m.appendTail(out);
                area().selectAll();
                current().replace(out.toString());
                area().setCaretPosition(0);
            }
            position.setText(count+" 件置換しました");
        } catch(IllegalArgumentException | IndexOutOfBoundsException ex) { error("検索・置換の式を確認してください。",ex); }
    }
}
