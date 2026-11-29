package ssu.host;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 寄生在宿主（浏览器）里的 SSU 分身界面。
 *
 * 所有 root 操作都通过 JNI 走内核接口在宿主进程内完成，不产生 su 进程。
 */
public final class Panel {
    private static native String ssuRunNative(String cmd);

    private static FrameLayout root;
    private static TextView status;
    private static LinearLayout moduleList;
    private static TextView logView;

    public static View build(final Context ctx) {
        root = new FrameLayout(ctx);
        root.setBackgroundColor(0xCC101820);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(24, 24, 24, 24);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF4FAFF);
        bg.setCornerRadius(36f);
        card.setBackground(bg);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        clp.setMargins(40, 80, 40, 80);
        root.addView(card, clp);

        // 标题栏
        LinearLayout titleBar = new LinearLayout(ctx);
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(titleBar);

        TextView title = new TextView(ctx);
        title.setText("SenseiSU");
        title.setTextColor(0xFF1B2A38);
        title.setTextSize(22);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleBar.addView(title, tlp);

        Button close = new Button(ctx);
        close.setText("关闭");
        close.setTextSize(12);
        titleBar.addView(close);

        status = new TextView(ctx);
        status.setTextColor(0xFF6B8199);
        status.setTextSize(12);
        status.setText("读取状态中…");
        card.addView(status);

        // 滚动区
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = 12;
        card.addView(scroll, slp);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);

        // 模块列表
        TextView modTitle = new TextView(ctx);
        modTitle.setText("模块");
        modTitle.setTextColor(0xFF1B2A38);
        modTitle.setTextSize(15);
        body.addView(modTitle);

        moduleList = new LinearLayout(ctx);
        moduleList.setOrientation(LinearLayout.VERTICAL);
        body.addView(moduleList);

        // 命令输入
        TextView cmdTitle = new TextView(ctx);
        cmdTitle.setText("执行命令");
        cmdTitle.setTextColor(0xFF1B2A38);
        cmdTitle.setTextSize(15);
        LinearLayout.LayoutParams mt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mt.topMargin = 20;
        body.addView(cmdTitle, mt);

        final EditText input = new EditText(ctx);
        input.setHint("例如 id / ls /data/adb/modules");
        input.setTextSize(12);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        body.addView(input);

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(btns);

        Button runBtn = new Button(ctx);
        runBtn.setText("执行");
        runBtn.setTextSize(12);
        btns.addView(runBtn);

        Button refreshBtn = new Button(ctx);
        refreshBtn.setText("刷新状态");
        refreshBtn.setTextSize(12);
        btns.addView(refreshBtn);

        Button mgrBtn = new Button(ctx);
        mgrBtn.setText("打开管理器");
        mgrBtn.setTextSize(12);
        btns.addView(mgrBtn);

        // 电源菜单
        TextView pwrTitle = new TextView(ctx);
        pwrTitle.setText("电源");
        pwrTitle.setTextColor(0xFF1B2A38);
        pwrTitle.setTextSize(15);
        LinearLayout.LayoutParams pt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pt.topMargin = 20;
        body.addView(pwrTitle, pt);

        LinearLayout pwr1 = new LinearLayout(ctx);
        pwr1.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(pwr1);

        pwr1.addView(powerBtn(ctx, "重启", "svc power reboot || reboot"));
        pwr1.addView(powerBtn(ctx, "软重启", "setprop ctl.restart zygote"));
        pwr1.addView(powerBtn(ctx, "Recovery", "reboot recovery"));

        LinearLayout pwr2 = new LinearLayout(ctx);
        pwr2.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(pwr2);

        pwr2.addView(powerBtn(ctx, "Bootloader", "reboot bootloader"));
        pwr2.addView(powerBtn(ctx, "9008", "reboot edl"));
        pwr2.addView(powerBtn(ctx, "关机", "svc power shutdown"));

        logView = new TextView(ctx);
        logView.setTextColor(0xFF33414F);
        logView.setTextSize(10);
        logView.setMovementMethod(new ScrollingMovementMethod());
        logView.setText("");
        body.addView(logView);

        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ViewGroup parent = (ViewGroup) root.getParent();
                if (parent != null) parent.removeView(root);
                root = null;
            }
        });

        runBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String cmd = input.getText().toString().trim();
                if (cmd.isEmpty()) cmd = "id";
                logView.setText(ssuRunNative(cmd));
                refreshStatus();
            }
        });

        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshStatus(); }
        });

        mgrBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent i = ctx.getPackageManager().getLaunchIntentForPackage("com.senseisu.ssu");
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(i);
                    } else {
                        Toast.makeText(ctx, "管理器未安装", Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable t) {
                    Toast.makeText(ctx, "打开失败", Toast.LENGTH_SHORT).show();
                }
            }
        });

        refreshStatus();
        return root;
    }

    private static Button powerBtn(final Context ctx, String label, final String cmd) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextSize(11);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String r = ssuRunNative(cmd);
                Toast.makeText(ctx, r == null || r.isEmpty() ? "已执行" : r,
                        Toast.LENGTH_SHORT).show();
            }
        });
        return b;
    }

    private static void refreshStatus() {
        String id = ssuRunNative("id");
        boolean isRoot = id != null && id.contains("uid=0");

        String ver = ssuRunNative("cat /data/adb/ksu/version 2>/dev/null; cat /data/ssu/version 2>/dev/null");
        String susfs = ssuRunNative("cat /proc/susfs_version 2>/dev/null");
        if (susfs != null) susfs = susfs.trim();

        status.setText(isRoot
                ? "root 已就绪（宿主进程内提权）" +
                    (susfs != null && !susfs.isEmpty() ? " · SUSFS " + susfs : "")
                : "未获得 root（宿主需在 SSU 里授权）");

        if (moduleList == null) return;
        moduleList.removeAllViews();

        String mods = ssuRunNative("ls /data/adb/modules 2>/dev/null");
        if (mods != null) {
            for (String name : mods.split("\n")) {
                name = name.trim();
                if (name.isEmpty()) continue;
                moduleList.addView(moduleRow(name));
            }
        }
    }

    private static View moduleRow(final String name) {
        final LinearLayout row = new LinearLayout(root.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 8, 0, 8);

        TextView t = new TextView(root.getContext());
        String disableMark = ssuRunNative("[ -f /data/adb/modules/" + name + "/disable ] && echo 1 || echo 0");
        boolean disabled = disableMark != null && disableMark.trim().equals("1");
        t.setText(name + (disabled ? "（已禁用）" : ""));
        t.setTextColor(disabled ? 0xFF9DB2C6 : 0xFF1B2A38);
        t.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(t, lp);

        Button b = new Button(root.getContext());
        b.setText(disabled ? "启用" : "禁用");
        b.setTextSize(10);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String mark = ssuRunNative("[ -f /data/adb/modules/" + name + "/disable ] && echo 1 || echo 0");
                boolean dis = mark != null && mark.trim().equals("1");
                if (dis) {
                    ssuRunNative("rm -f /data/adb/modules/" + name + "/disable");
                } else {
                    ssuRunNative("touch /data/adb/modules/" + name + "/disable");
                }
                refreshStatus();
            }
        });
        row.addView(b);
        return row;
    }
}
