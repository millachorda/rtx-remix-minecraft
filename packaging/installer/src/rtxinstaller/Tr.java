package rtxinstaller;

import java.util.Arrays;
import java.util.Locale;

/** The installer's two languages. Each text is written once, in both, where it is used. */
final class Tr {
    /** Spanish for systems set to one of Spain's languages, English for everyone else. */
    static boolean english = !Arrays.asList("es", "ca", "gl", "eu").contains(Locale.getDefault().getLanguage());

    private Tr() {
    }

    /** The text in the current language, with {@code %s} filled in from {@code values}. */
    static String t(String spanish, String text, Object... values) {
        return values.length == 0 ? (english ? text : spanish) : String.format(english ? text : spanish, values);
    }
}
