package ssu.host;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 寄生在宿主进程里的操作面板。
 * 通过 JNI 调用 libssu_host.so 里注册的原生方法（进程内提权 + 执行命令）。
 */
public final class Panel {
    private static native String ssuRunNative(String cmd);

    private static LinearLayout root;
    private static TextView status;
    private static TextView output;
    private static boolean expanded = false;

    public static View build(final Context ctx) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        GradientDrawable bgc = new GradientDrawable();
        bgc.setColor(0xEEF2FAFF);
        bgc.setCornerRadius(28f);
        bgc.setStroke(2, 0xFF3E9BE0);
        box.setBackground(bgc);
        box.setPadding(10, 10, 10, 10);

        final TextView dot = new TextView(ctx);
        dot.setText("SSU");
        dot.setTextColor(0xFF1B2A38);
        dot.setTextSize(13);
        box.addView(dot);

        final LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(700,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = 8;
        box.addView(panel, plp);

        status = new TextView(ctx);
        status.setTextColor(0xFF1B2A38);
        status.setTextSize(11);
        status.setText("未提权");
        panel.addView(status);

        final EditText input = new EditText(ctx);
        input.setHint("输入 root 命令，例如 id");
        input.setTextSize(12);
        input.setSingleLine(true);
        panel.addView(input);

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(btns);

        Button runBtn = new Button(ctx);
        runBtn.setText("执行");
        runBtn.setTextSize(12);
        btns.addView(runBtn);

        Button mgrBtn = new Button(ctx);
        mgrBtn.setText("管理器");
        mgrBtn.setTextSize(12);
        btns.addView(mgrBtn);

        Button closeBtn = new Button(ctx);
        closeBtn.setText("×");
        closeBtn.setTextSize(12);
        btns.addView(closeBtn);

        output = new TextView(ctx);
        output.setTextColor(0xFF33414F);
        output.setTextSize(10);
        output.setMaxLines(8);
        output.setMovementMethod(new ScrollingMovementMethod());
        panel.addView(output);

        dot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expanded = !expanded;
                panel.setVisibility(expanded ? View.VISIBLE : View.GONE);
            }
        });

        runBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String cmd = input.getText().toString().trim();
                if (cmd.isEmpty()) cmd = "id";
                String r = ssuRunNative(cmd);
                output.setText(r);
                status.setText("euid=" + (r != null && r.contains("uid=0") ? "0 (root)" : "非 root"));
            }
        });

        mgrBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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

        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expanded = false;
                panel.setVisibility(View.GONE);
            }
        });

        root = box;
        return box;
    }

    public static LinearLayout rootView() { return root; }
}
