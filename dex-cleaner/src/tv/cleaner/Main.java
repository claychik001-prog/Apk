package tv.cleaner;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.StatFs;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class Main extends Activity {
    private LinearLayout list;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
    }

    // Rebuilt on every return, so an uninstalled app disappears from the list.
    @Override protected void onResume() {
        super.onResume();
        show();
    }

    private void show() {
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 32, 48, 32);
        status = text(memory());

        button("Закрыть фоновые приложения", new View.OnClickListener() {
            public void onClick(View v) { clean(); }
        }).requestFocus();

        text("Установленные приложения (нажмите, чтобы удалить):");
        final PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = userApps();
        Collections.sort(apps, new Comparator<ApplicationInfo>() {
            public int compare(ApplicationInfo a, ApplicationInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });
        for (final ApplicationInfo app : apps) {
            button(app.loadLabel(pm) + "  (" + app.packageName + ")", new View.OnClickListener() {
                public void onClick(View v) {
                    // Android shows its own confirmation before anything is removed.
                    try {
                        startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName)));
                    } catch (Exception e) {
                        status.setText("Этот телевизор не открыл окно удаления.");
                    }
                }
            });
        }
        if (apps.isEmpty()) text("Нет приложений, которые можно удалить.");

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(16, 24, 40));
        scroll.addView(list);
        setContentView(scroll);
    }

    // Only apps installed by the user: preinstalled ones are never listed or closed.
    private List<ApplicationInfo> userApps() {
        List<ApplicationInfo> result = new ArrayList<ApplicationInfo>();
        for (ApplicationInfo app : getPackageManager().getInstalledApplications(0)) {
            if ((app.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !app.packageName.equals(getPackageName())) {
                result.add(app);
            }
        }
        return result;
    }

    private void clean() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        final long before = free();
        for (ApplicationInfo app : userApps()) am.killBackgroundProcesses(app.packageName);
        status.setText("Закрываю...");
        new Handler().postDelayed(new Runnable() {
            public void run() {
                status.setText(memory() + "\nБыло свободно ОЗУ: " + before + " МБ, стало: " + free() + " МБ");
            }
        }, 2000);
    }

    private ActivityManager.MemoryInfo info() {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(info);
        return info;
    }

    private long free() { return info().availMem / 1048576; }

    private String memory() {
        StatFs disk = new StatFs(Environment.getDataDirectory().getPath());
        return "ОЗУ: свободно " + free() + " из " + info().totalMem / 1048576 + " МБ\n"
                + "Память: свободно " + disk.getAvailableBytes() / 1048576 + " из "
                + disk.getTotalBytes() / 1048576 + " МБ";
    }

    private TextView text(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(22);
        view.setTextColor(Color.WHITE);
        view.setPadding(0, 12, 0, 12);
        list.addView(view);
        return view;
    }

    // Bright focus colour so the remote's position is visible.
    private Button button(String label, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(20);
        view.setTextColor(Color.WHITE);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_focused}, new ColorDrawable(Color.rgb(230, 120, 0)));
        background.addState(new int[] {}, new ColorDrawable(Color.rgb(45, 60, 90)));
        view.setBackground(background);
        view.setOnClickListener(action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, 6, 0, 6);
        list.addView(view, params);
        return view;
    }
}
