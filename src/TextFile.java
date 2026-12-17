import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.Arrays;

record TextFile(String text, String encoding, String newline) {
    static final String[] ENCODINGS = {"UTF-8", "UTF-8 BOM", "Windows-31J", "EUC-JP", "UTF-16LE BOM", "UTF-16BE BOM"};
    static Charset charset(String name) {
        return Charset.forName(name.replace(" BOM", ""));
    }

    static TextFile read(Path path, String choice) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        String encoding = choice;
        if (encoding == null) {
            for (String name : ENCODINGS) {
                if (name.endsWith(" BOM") && startsWith(bytes, bom(name))) {
                    encoding = name;
                    break;
                }
            }
            if (encoding == null) {
                try {
                    return decode(bytes, "UTF-8");
                } catch (CharacterCodingException ex) {
                    encoding = "Windows-31J";
                }
            }
        }
        return decode(bytes, encoding);
    }

    private static byte[] bom(String name) {
        return name.endsWith(" BOM") ? "\uFEFF".getBytes(charset(name)) : new byte[0];
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }

    static TextFile decode(byte[] bytes, String encoding) throws CharacterCodingException {
        byte[] prefix = bom(encoding);
        int offset = startsWith(bytes, prefix) ? prefix.length : 0;
        String raw = charset(encoding).newDecoder().decode(ByteBuffer.wrap(bytes, offset, bytes.length-offset)).toString();
        int i = raw.indexOf('\r');
        String newline = i < 0 ? "\n" : raw.startsWith("\r\n", i) ? "\r\n" : "\r";
        return new TextFile(raw.replace("\r\n", "\n").replace('\r', '\n'), encoding, newline);
    }

    void write(Path path) throws IOException {
        String raw = (encoding.endsWith(" BOM") ? "\uFEFF" : "") + text.replace("\n", newline);
        ByteBuffer buffer = charset(encoding).newEncoder().encode(CharBuffer.wrap(raw));
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), ".nakamaru-", ".tmp");
        try {
            Files.write(temp, bytes);
            if (Files.exists(path) && Files.getFileAttributeView(path, java.nio.file.attribute.PosixFileAttributeView.class) != null)
                Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(path));
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
