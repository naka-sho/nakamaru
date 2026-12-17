import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

/** Single resident instance for the desktop launcher and login entry. */
final class Resident {
    /** Show requests are files named show-*, holding NUL-separated absolute paths to open. */
    private static final String REQUEST = "show-";
    private final Path dir;
    private final FileChannel channel;
    private final FileLock lock;
    private WatchService watch;
    private TrayIcon icon;

    private Resident(Path dir, FileChannel channel, FileLock lock) {
        this.dir = dir;
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Takes the single-instance lock. Called before any UI is built, so a second launch only
     * leaves a show request (with the files to open) for the running instance and exits.
     * Returns null in that case.
     */
    static Resident acquire(boolean background, List<Path> files) throws IOException {
        Path dir = Files.createDirectories(Path.of(System.getProperty("user.home"),".cache","nakamaru"));
        FileChannel channel = FileChannel.open(dir.resolve("resident.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        FileLock lock;
        try { lock = channel.tryLock(); }
        catch (IOException ex) { channel.close(); throw ex; }
        if (lock == null) {
            channel.close();
            if (!background) request(dir,files);
            return null;
        }
        return new Resident(dir,channel,lock);
    }

    /** Each launch writes its own request file and renames it into place, so none is lost or read half-written. */
    private static void request(Path dir, List<Path> files) throws IOException {
        StringBuilder text = new StringBuilder();
        for (Path f : files) text.append(f).append('\0');
        Path temp = Files.createTempFile(dir,".request-",".tmp");
        try {
            Files.writeString(temp,text,StandardCharsets.UTF_8);
            Files.move(temp,dir.resolve(REQUEST+ProcessHandle.current().pid()+"-"+System.nanoTime()),StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(temp); }
    }
    /** Takes the pending requests: null if there are none, otherwise the files they name (possibly none). */
    private List<Path> takeRequests() throws IOException {
        List<Path> files = null;
        try (DirectoryStream<Path> requests = Files.newDirectoryStream(dir,REQUEST+"*")) {
            for (Path r : requests) {
                String text;
                try { text = Files.readString(r,StandardCharsets.UTF_8); }
                catch (NoSuchFileException ex) { continue; }
                Files.deleteIfExists(r);
                if (files == null) files = new ArrayList<>();
                for (String name : text.split("\0")) if (!name.isEmpty()) files.add(Path.of(name));
            }
        }
        return files;
    }

    void start(Nakamaru app, boolean background, List<Path> files) throws IOException {
        // Wait for show requests with inotify instead of polling.
        watch = dir.getFileSystem().newWatchService();
        dir.register(watch,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_MODIFY);
        takeRequests(); // stale requests from an earlier session
        Thread watcher = new Thread(() -> {
            try {
                while (true) {
                    WatchKey key = watch.take();
                    key.pollEvents();
                    try {
                        List<Path> requested = takeRequests();
                        if (requested != null) SwingUtilities.invokeLater(() -> {
                            show(app);
                            for (Path f : requested) app.open(f,null);
                        });
                    }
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
        for (Path f : files) app.open(f,null);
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
