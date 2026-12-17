import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import javax.swing.SwingUtilities;

/** Single resident instance for the desktop launcher and login entry. */
final class Resident {
    private final Path dir, request;
    private final FileChannel channel;
    private final FileLock lock;
    private WatchService watch;
    private TrayIcon icon;

    private Resident(Path dir, FileChannel channel, FileLock lock) {
        this.dir = dir;
        this.request = dir.resolve("show");
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Takes the single-instance lock. Called before any UI is built, so a second launch only
     * leaves a show request for the running instance and exits. Returns null in that case.
     */
    static Resident acquire(boolean background) throws IOException {
        Path dir = Files.createDirectories(Path.of(System.getProperty("user.home"),".cache","nakamaru"));
        FileChannel channel = FileChannel.open(dir.resolve("resident.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        FileLock lock;
        try { lock = channel.tryLock(); }
        catch (IOException ex) { channel.close(); throw ex; }
        if (lock == null) {
            channel.close();
            if (!background) Files.write(dir.resolve("show"),new byte[0],StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            return null;
        }
        return new Resident(dir,channel,lock);
    }

    void start(Nakamaru app, boolean background) throws IOException {
        // Wait for show requests with inotify instead of polling the file.
        watch = dir.getFileSystem().newWatchService();
        dir.register(watch,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_MODIFY);
        Files.deleteIfExists(request);
        Thread watcher = new Thread(() -> {
            try {
                while (true) {
                    WatchKey key = watch.take();
                    key.pollEvents();
                    try { if (Files.deleteIfExists(request)) SwingUtilities.invokeLater(() -> show(app)); }
                    catch (IOException ex) { System.err.println(ex); }
                    if (!key.reset()) return;
                }
            } catch (InterruptedException | ClosedWatchServiceException ex) {
                // stopped
            }
        },"nakamaru-resident");
        watcher.setDaemon(true);
        watcher.start();
        if (SystemTray.isSupported()) {
            var image = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
            var g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Editor.BLUE);
            g.fillRoundRect(0,0,32,32,8,8);
            g.setColor(Color.WHITE);
            g.setFont(new Font("SansSerif",Font.BOLD,25));
            g.drawString("n",7,24);
            g.dispose();
            app.setIconImage(image);
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("nakamaru を表示");
            open.addActionListener(e -> show(app));
            menu.add(open);
            MenuItem exit = new MenuItem("終了");
            exit.addActionListener(e -> app.quit());
            menu.add(exit);
            icon = new TrayIcon(image,"nakamaru",menu);
            icon.setImageAutoSize(true);
            icon.addMouseListener(new java.awt.event.MouseAdapter() {
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) show(app);
                }
            });
            try { SystemTray.getSystemTray().add(icon); }
            catch (AWTException ex) { icon = null; System.err.println(ex); }
        }
        if (!background || icon == null) show(app);
    }
    boolean inTray() { return icon != null; }
    void show(Nakamaru app) {
        app.setExtendedState(app.getExtendedState() & ~Frame.ICONIFIED);
        app.setVisible(true);
        app.toFront();
        app.area().requestFocusInWindow();
    }
    void stop() {
        if (icon != null) SystemTray.getSystemTray().remove(icon);
        try {
            if (watch != null) watch.close();
            lock.close();
            channel.close();
        } catch (IOException ex) { System.err.println(ex); }
    }
}
