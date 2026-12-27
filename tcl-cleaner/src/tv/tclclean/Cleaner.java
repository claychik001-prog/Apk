package tv.tclclean;

import java.io.IOException;
import java.util.*;

/** What to disable and how to put it back. List: github.com/gathin23/cleanyourtv, tcl-43p725 (MIT). */
public class Cleaner {
    // {package, description, ticked by default}. Order matters: the first one re-enables the others.
    public static final String[][] LIST = {
        {"com.tcl.overseasappshow", "Служба, возвращающая промо", "1"},
        {"com.tcl.bi", "Аналитика TCL", "1"},
        {"com.tcl.guard", "Слежение за использованием (TGuard)", "1"},
        {"com.tcl.tv.tclhome_passive", "Промо на главном экране", "1"},
        {"com.tcl.waterfall.overseas", "Лента рекомендаций TCL", "1"},
        {"com.tcl.messagebox", "Рекламные сообщения", "1"},
        {"com.tcl.esticker", "Демо-наклейка для магазина", "1"},
        {"com.tcl.notereminder", "Заметки и напоминания", "1"},
        {"com.tcl.channelplus", "Каналы TCL", "1"},
        {"com.tcl.smartalexa", "Alexa", "0"},
        {"com.tcl.t_solo", "T-Solo (звук в Bluetooth-наушники)", "0"},
        {"com.tcl.keyhelp", "Подсказки по пульту", "1"},
        {"com.google.android.feedback", "Отчёты об ошибках Google", "1"},
        {"com.google.android.partnersetup", "Учёт партнёрских приложений", "1"},
        {"com.google.android.tvrecommendations", "Рекомендации на главном экране", "1"},
        {"com.google.android.backdrop", "Фото-заставка", "1"},
        {"com.google.android.apps.nbu.smartconnect.tv", "Smart Connect", "1"},
        {"com.google.android.youtube.tvmusic", "YouTube Music", "0"},
        {"com.google.android.videos", "Google Play Фильмы", "0"},
        {"com.google.android.play.games", "Google Play Игры", "0"},
    };

    /** Keeps the record of what this app switched off. */
    public interface Journal {
        Set<String> get();
        boolean put(Set<String> packages);
    }

    static boolean listed(String name) {
        for (String[] row : LIST) if (row[0].equals(name)) return true;
        return false;
    }

    private static Set<String> packages(Adb adb, String flag) throws IOException {
        Set<String> result = new HashSet<String>();
        for (String line : adb.shell("pm list packages " + flag + " --user 0").split("\n")) {
            line = line.trim();
            if (line.startsWith("package:")) result.add(line.substring(8));
        }
        return result;
    }

    public static String disable(Adb adb, List<String> chosen, Journal journal) throws IOException {
        Set<String> enabled = packages(adb, "-e");
        if (enabled.isEmpty()) throw new IOException("Не удалось получить список приложений");
        int done = 0, skipped = 0;
        StringBuilder failed = new StringBuilder();
        for (String[] row : LIST) {
            String name = row[0];
            if (!chosen.contains(name)) continue;
            if (!enabled.contains(name)) { skipped++; continue; }
            Set<String> record = new HashSet<String>(journal.get());
            record.add(name);
            if (!journal.put(record)) throw new IOException("Не удалось сохранить запись для отката");
            adb.shell("pm disable-user --user 0 " + name);
            if (packages(adb, "-d").contains(name)) done++; else failed.append('\n').append(name);
        }
        return "Отключено: " + done + ". Нет на ТВ или уже отключено: " + skipped + "."
                + (failed.length() > 0 ? "\nНе получилось:" + failed : "");
    }

    public static String restore(Adb adb, Journal journal) throws IOException {
        Set<String> left = new HashSet<String>(journal.get());
        int done = 0;
        for (String name : new ArrayList<String>(left)) {
            if (!listed(name)) continue;
            adb.shell("pm enable --user 0 " + name);
            if (packages(adb, "-e").contains(name)) { left.remove(name); done++; }
        }
        journal.put(left);
        return "Включено обратно: " + done + (left.isEmpty() ? "." : ". Не удалось: " + left);
    }
}
