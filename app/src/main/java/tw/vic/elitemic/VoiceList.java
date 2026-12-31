package tw.vic.elitemic;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/**
 * Android ships a list of headsets it will not agree a better voice format with. Those get telephone sound.
 * This reads the shipped part. Entries the phone adds by itself are kept where apps cannot look.
 */
final class VoiceList {
    static final String SECTION = "[INTEROP_DISABLE_CODEC_NEGOTIATION]";
    private static final String[] FOLDERS = {"/apex/com.android.bt", "/apex/com.android.btservices", "/system_ext", "/system", "/product", "/vendor"};

    static final class Headset {
        final String address, name;
        Headset(String address, String name) { this.address = address == null ? "" : address; this.name = name == null ? "" : name; }
    }

    static String describe(List<Headset> headsets) {
        if (headsets.isEmpty()) return "手機內建名單：不知道要找哪一副耳機";
        StringBuilder all = new StringBuilder();
        for (String folder : FOLDERS) {
            File file = new File(folder, "etc/bluetooth/interop_database.conf");
            if (!file.isFile()) continue;
            String found;
            try {
                String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                found = !text.contains(SECTION) ? "沒有這一類" : listed(text, headsets) ? "有 Jabra" : "沒有 Jabra";
            } catch (IOException | RuntimeException unavailable) { found = "讀不到"; }
            all.append(all.length() == 0 ? "" : "、").append(found).append("（").append(folder).append("）");
        }
        return "手機內建名單：" + (all.length() == 0 ? "App 看不到檔案" : all);
    }

    static boolean listed(String text, List<Headset> headsets) {
        boolean here = false;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("[")) { here = line.equals(SECTION); continue; }
            int equals = line.lastIndexOf('=');
            if (!here || line.startsWith("#") || equals < 1) continue;
            String key = line.substring(0, equals).trim().toLowerCase(Locale.ROOT), kind = line.substring(equals + 1).trim();
            for (Headset headset : headsets) {
                String address = headset.address.toLowerCase(Locale.ROOT), name = headset.name.toLowerCase(Locale.ROOT);
                if (kind.equalsIgnoreCase("Address_Based") && address.startsWith(key)) return true;
                if (kind.equalsIgnoreCase("Name_Based") && name.startsWith(key)) return true;
                int dash = key.indexOf('-');
                if (kind.equalsIgnoreCase("Address_Range_Based") && dash > 0 && !address.isEmpty()
                        && address.compareTo(key.substring(0, dash).trim()) >= 0 && address.compareTo(key.substring(dash + 1).trim()) <= 0) return true;
            }
        }
        return false;
    }
    private VoiceList() {}
}
