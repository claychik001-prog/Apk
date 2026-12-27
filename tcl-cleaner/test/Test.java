import java.security.*;
import java.util.*;
import tv.tclclean.*;

public class Test {
    public static void main(String[] args) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair key = g.generateKeyPair();
        final Set<String> saved = new HashSet<String>();
        Cleaner.Journal journal = new Cleaner.Journal() {
            public Set<String> get() { return new HashSet<String>(saved); }
            public boolean put(Set<String> p) { saved.clear(); saved.addAll(p); return true; }
        };
        List<String> chosen = new ArrayList<String>();
        for (String[] row : Cleaner.LIST) if (row[2].equals("1")) chosen.add(row[0]);
        Adb adb = new Adb("127.0.0.1", 15555, key);
        System.out.println(Cleaner.disable(adb, chosen, journal));
        System.out.println("journal: " + new TreeSet<String>(saved));
        System.out.println(Cleaner.restore(adb, journal));
        System.out.println("journal after: " + saved);
        System.out.println("still off: " + adb.shell("pm list packages -d --user 0").trim());
        adb.close();
    }
}
