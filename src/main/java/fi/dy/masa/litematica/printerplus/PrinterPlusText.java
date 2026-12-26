package fi.dy.masa.litematica.printerplus;

import fi.dy.masa.litematica.Litematica;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.Language;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class PrinterPlusText {
    private PrinterPlusText() {}

    static String t(String message) {
        Language language = Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage();
        return language != null && "ja_jp".equalsIgnoreCase(language.getLanguageCode())
                ? Japanese.LINES.getOrDefault(message, message) : message;
    }

    static String format(String message, Object... values) {
        return String.format(Locale.ROOT, t(message), values);
    }

    private static class Japanese {
        private static final Map<String, String> LINES = load();

        private static Map<String, String> load() {
            Map<String, String> translations = new HashMap<>();
            try (InputStream stream = PrinterPlusText.class.getResourceAsStream("/assets/litematica/lang/printerplus_ja.tsv")) {
                if (stream == null) return translations;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        int separator = line.indexOf('\t');
                        if (separator > 0) translations.put(line.substring(0, separator), line.substring(separator + 1));
                    }
                }
            } catch (IOException error) {
                Litematica.logger.warn("Could not read Printer+ translations", error);
            }
            return translations;
        }
    }
}
