package tv.tclclean;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

public class Main extends Activity implements Cleaner.Journal {
    private TextView status;
    private Button apply, restore;
    private final List<CheckBox> boxes = new ArrayList<CheckBox>();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(48, 32, 48, 32);

        boolean supported = "TCL".equalsIgnoreCase(Build.MANUFACTURER) && "BeyondTV4".equals(Build.DEVICE);
        status = new TextView(this);
        status.setTextSize(20);
        status.setText(supported
                ? "Сначала включите «Отладку по USB». Когда телевизор спросит разрешение, нажмите «Разрешить»."
                : "Этот список только для TCL 43P725. Здесь " + Build.MANUFACTURER + " " + Build.MODEL
                        + " (" + Build.DEVICE + "), поэтому отключение заблокировано.");
        page.addView(status);

        apply = new Button(this);
        apply.setText("Отключить отмеченное");
        apply.setEnabled(supported);
        apply.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(Main.this)
                        .setMessage("Отключить отмеченные приложения? Их можно будет включить обратно.")
                        .setNegativeButton("Нет", null)
                        .setPositiveButton("Да", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { run(true); }
                        }).show();
            }
        });
        page.addView(apply);

        restore = new Button(this);
        restore.setText("Вернуть как было");
        restore.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { run(false); }
        });
        page.addView(restore);

        for (String[] row : Cleaner.LIST) {
            CheckBox box = new CheckBox(this);
            box.setText(row[1] + "  (" + row[0] + ")");
            box.setTextSize(18);
            box.setChecked(row[2].equals("1"));
            box.setTag(row[0]);
            boxes.add(box);
            page.addView(box);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.addView(page);
        setContentView(scroll);
    }

    public Set<String> get() {
        return new HashSet<String>(getSharedPreferences("journal", 0).getStringSet("off", new HashSet<String>()));
    }

    public boolean put(Set<String> packages) {
        return getSharedPreferences("journal", 0).edit().putStringSet("off", packages).commit();
    }

    private void run(final boolean disable) {
        final List<String> chosen = new ArrayList<String>();
        for (CheckBox box : boxes) if (box.isChecked()) chosen.add((String) box.getTag());
        apply.setEnabled(false);
        restore.setEnabled(false);
        status.setText("Подключаюсь... Если появится окно разрешения, нажмите «Разрешить».");
        final boolean applyWasAllowed = "TCL".equalsIgnoreCase(Build.MANUFACTURER) && "BeyondTV4".equals(Build.DEVICE);
        new Thread(new Runnable() {
            public void run() {
                String message;
                try {
                    Adb adb = new Adb("127.0.0.1", 5555, key());
                    try {
                        message = disable ? Cleaner.disable(adb, chosen, Main.this) + "\nПерезагрузите телевизор."
                                : Cleaner.restore(adb, Main.this);
                    } finally {
                        adb.close();
                    }
                } catch (Exception e) {
                    message = "Не получилось: " + e.getMessage()
                            + "\nПроверьте, что отладка включена и вы нажали «Разрешить».";
                }
                final String result = message;
                runOnUiThread(new Runnable() {
                    public void run() {
                        status.setText(result);
                        apply.setEnabled(applyWasAllowed);
                        restore.setEnabled(true);
                        restore.requestFocus();
                    }
                });
            }
        }).start();
    }

    // The key is kept in the app's private storage, so the TV asks only once.
    private KeyPair key() throws Exception {
        File priv = new File(getFilesDir(), "adb.key"), pub = new File(getFilesDir(), "adb.pub");
        KeyFactory factory = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            return new KeyPair(factory.generatePublic(new X509EncodedKeySpec(read(pub))),
                    factory.generatePrivate(new PKCS8EncodedKeySpec(read(priv))));
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        write(priv, pair.getPrivate().getEncoded());
        write(pub, pair.getPublic().getEncoded());
        return pair;
    }

    private static byte[] read(File file) throws IOException {
        byte[] data = new byte[(int) file.length()];
        DataInputStream in = new DataInputStream(new FileInputStream(file));
        try { in.readFully(data); } finally { in.close(); }
        return data;
    }

    private static void write(File file, byte[] data) throws IOException {
        FileOutputStream out = new FileOutputStream(file);
        try { out.write(data); } finally { out.close(); }
    }
}
