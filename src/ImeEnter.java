import java.awt.*;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.text.AttributedCharacterIterator;
import javax.swing.JComponent;

/**
 * Lets Enter commit an IME conversion when the input method does not.
 *
 * With IBus over XIM (Java on GNOME/Wayland via XWayland, ibus-x11 + Mozc), Enter after a
 * conversion reaches Java as a plain key press while the text is still being composed, so the
 * conversion stays open. An input method that commits on Enter itself never passes that key
 * through, so this only acts where the input method left the composition open.
 */
final class ImeEnter {
    private static final String COMPOSING = "nakamaru.composing";

    static void install() {
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event instanceof InputMethodEvent e
                && e.getID() == InputMethodEvent.INPUT_METHOD_TEXT_CHANGED
                && e.getSource() instanceof JComponent c) {
                AttributedCharacterIterator text = e.getText();
                int length = text == null ? 0 : text.getEndIndex() - text.getBeginIndex();
                c.putClientProperty(COMPOSING, length > e.getCommittedCharacterCount() ? Boolean.TRUE : null);
            }
        }, AWTEvent.INPUT_METHOD_EVENT_MASK);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (e.getKeyCode() != KeyEvent.VK_ENTER || !(e.getComponent() instanceof JComponent c)
                || c.getClientProperty(COMPOSING) == null) return false;
            if (e.getID() == KeyEvent.KEY_PRESSED) {
                c.putClientProperty(COMPOSING, null);
                var context = c.getInputContext();
                if (context != null) context.endComposition();
            }
            return true; // the Enter only confirms the conversion: no line break, no dialog button
        });
    }
}
