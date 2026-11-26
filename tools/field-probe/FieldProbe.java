import android.app.UiAutomation;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.Spanned;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Prints what the focused input field's accessibility node reports - text, hint, "showing hint",
 * selection, input type - as an accessibility service sees it, and changes nothing. Run with
 * app_process as shell (tools/field-probe.sh). Connects with
 * FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES, so other services stay bound.
 */
public class FieldProbe {

    public static void main(String[] args) throws Exception {
        HandlerThread thread = new HandlerThread("probe");
        thread.start();
        Class<?> connectionClass = Class.forName("android.app.UiAutomationConnection");
        Class<?> connectionInterface = Class.forName("android.app.IUiAutomationConnection");
        Constructor<?> connectionCtor = connectionClass.getDeclaredConstructor();
        connectionCtor.setAccessible(true);
        Object connection = connectionCtor.newInstance();
        Constructor<UiAutomation> ctor = UiAutomation.class.getDeclaredConstructor(Looper.class, connectionInterface);
        ctor.setAccessible(true);
        UiAutomation automation = ctor.newInstance(thread.getLooper(), connection);
        Method connect = UiAutomation.class.getDeclaredMethod("connect", int.class);
        connect.setAccessible(true);
        connect.invoke(automation, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        try {
            AccessibilityNodeInfo root = null;
            for (int i = 0; i < 20 && root == null; i++) {
                root = automation.getRootInActiveWindow();
                if (root == null) Thread.sleep(100);
            }
            if (root == null) {
                System.out.println("no active window");
                return;
            }
            AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focus == null) {
                System.out.println("no input focus in " + root.getPackageName());
                return;
            }
            describe(focus);
        } finally {
            Method disconnect = UiAutomation.class.getDeclaredMethod("disconnect");
            disconnect.setAccessible(true);
            disconnect.invoke(automation);
            thread.quitSafely();
        }
    }

    private static void describe(AccessibilityNodeInfo n) {
        CharSequence text = n.getText();
        System.out.println("package=" + n.getPackageName() + " class=" + n.getClassName() + " id=" + n.getViewIdResourceName());
        System.out.println("text=" + quote(text) + " (" + (text == null ? "null" : text.getClass().getName()) + ")");
        if (text instanceof Spanned) {
            Spanned spanned = (Spanned) text;
            for (Object span : spanned.getSpans(0, spanned.length(), Object.class)) {
                System.out.println("  span " + span.getClass().getName() + " " + spanned.getSpanStart(span) + ".." + spanned.getSpanEnd(span));
            }
        }
        System.out.println("hint=" + quote(n.getHintText()) + " showingHint=" + n.isShowingHintText());
        System.out.println("selection=" + n.getTextSelectionStart() + ".." + n.getTextSelectionEnd());
        System.out.println("inputType=0x" + Integer.toHexString(n.getInputType()) + " editable=" + n.isEditable()
            + " multiLine=" + n.isMultiLine() + " maxLength=" + n.getMaxTextLength() + " focused=" + n.isFocused());
        System.out.println("contentDesc=" + quote(n.getContentDescription()) + " error=" + quote(n.getError())
            + " paneTitle=" + quote(n.getPaneTitle()) + " tooltip=" + quote(n.getTooltipText()));
        Bundle extras = n.getExtras();
        if (extras != null && !extras.isEmpty()) {
            for (String key : extras.keySet()) System.out.println("  extra " + key + "=" + extras.get(key));
        }
        System.out.println("extraData=" + n.getAvailableExtraData());
        StringBuilder actions = new StringBuilder();
        for (AccessibilityNodeInfo.AccessibilityAction action : n.getActionList()) {
            actions.append(action.getId() > 0x00ffffff ? "custom:" + action.getLabel() : Integer.toHexString(action.getId())).append(' ');
        }
        System.out.println("actions=" + actions);
    }

    private static String quote(CharSequence s) {
        return s == null ? "null" : "\"" + s.toString().replace("\n", "\\n") + "\"";
    }
}
