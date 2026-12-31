package io.github.wlmosv_png.tgautosign;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 模块专属「控制台入口」悬浮标记（2026-12-31，第三版外观）。
 *
 * <h3>为什么不是一条消息</h3>
 * 入口做成聊天里的 /jmb 消息有三个死结：官方版清理不干净会越积越多；
 * 想美化就得 hook 各客户端的聊天渲染（类名/绘制方法全不同，做不到一致）；
 * 而且它会被同步、被清记录带走。改成模块自绘的悬浮标记：
 * 不产生任何消息、不 hook 宿主绘制，官方版与所有 fork 长得完全一样。
 *
 * <h3>外观</h3>
 * 三字母 {@code TGA} + 一条渐隐的强调线 + 极淡的玻璃底。没有厚重描边与实心卡片，
 * 压在聊天之上不抢内容；静止时呼吸，指针落下有回弹。
 * （字距与辉光都靠 TextView 自身的 padding 留出余量，否则最后一个字母会被裁掉。）
 *
 * <h3>安全性</h3>
 * 普通 View 挂在 content 容器上，异常一律静默跳过；Activity 销毁随之消失（WeakReference）。
 */
final class JmbDock {

    private JmbDock() {}

    private static java.lang.ref.WeakReference<View> dockRef =
            new java.lang.ref.WeakReference<View>(null);
    private static java.lang.ref.WeakReference<Activity> hostRef =
            new java.lang.ref.WeakReference<Activity>(null);

    /** 是否已经挂在指定 Activity 上（避免每次 resume 都重建）。 */
    static boolean isAttachedTo(Activity act) {
        if (act == null) return false;
        View v = dockRef.get();
        return v != null && v.getParent() != null && hostRef.get() == act;
    }

    static void detach() {
        try {
            View v = dockRef.get();
            if (v != null && v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
        } catch (Throwable ignored) {}
        dockRef = new java.lang.ref.WeakReference<View>(null);
        hostRef = new java.lang.ref.WeakReference<Activity>(null);
    }

    /**
     * 把标记挂到 Activity 上（幂等）。
     *
     * @param act     宿主 Activity
     * @param onClick 点一下做什么（打开控制台）
     */
    static void attach(final Activity act, final Runnable onClick) {
        try {
            if (act == null) { log("[dock] skip: act=null"); return; }
            if (act.isFinishing()) { log("[dock] skip: finishing"); return; }
            if (Build.VERSION.SDK_INT >= 17 && act.isDestroyed()) { log("[dock] skip: destroyed"); return; }
            if (isAttachedTo(act)) return;
            // 挂到 **DecorView** 顶层：官方版/各 fork 的 content 会被自己的 fragment 容器、
            // 浮动面板继续覆盖，挂 content 上常常被盖住（实测官方版看不见）。
            // DecorView 是所有窗口内容的最终容器，加为最后一个子 View 一定在最上层。
            ViewGroup root = null;
            try {
                View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
                if (decor instanceof ViewGroup) root = (ViewGroup) decor;
            } catch (Throwable ignored) {}
            if (root == null) root = act.findViewById(android.R.id.content);
            if (root == null) { log("[dock] skip: content root=null on " + act.getClass().getName()); return; }
            detach();

            final View dock = build(act, onClick);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.START;
            lp.bottomMargin = dp(act, 96);     // 底部 tab 上沿留白
            lp.leftMargin = dp(act, 16);
            root.addView(dock, lp);
            dockRef = new java.lang.ref.WeakReference<View>(dock);
            hostRef = new java.lang.ref.WeakReference<Activity>(act);
            log("[dock] attached to " + act.getClass().getSimpleName()
                    + " root=" + root.getClass().getSimpleName());
        } catch (Throwable t) {
            log("[dock] attach failed: " + t);
        }
    }

    // ─────────────────────────── 外观 ───────────────────────────

    private static View build(final Activity act, final Runnable onClick) {
        // 颜色全部取自模块主题色板：换「配色方案」时这里跟着变
        final int accent = Theme.termCyan(act);
        final int fg = Theme.termTxt(act);

        final LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(act, 5), dp(act, 5), dp(act, 5), dp(act, 6));

        // 极淡的玻璃底 + 一丝强调描边（不是实心卡片，不抢内容）
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ blend(Theme.termCard(act), 0xF0), blend(Theme.termCardDeep(act), 0xF0) });
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(act, 12));
        bg.setStroke(Math.max(1, dp(act, 1)), blend(accent, 0x55));
        box.setBackground(bg);
        try { if (Build.VERSION.SDK_INT >= 21) box.setElevation(dp(act, 4)); } catch (Throwable ignored) {}

        // ── 三字母 ──
        // 注意（2026-12-31 修「只看到 TG 两个字」）：
        //   letterSpacing 会在**每个**字符后面加间距，包括最后一个 ——
        //   而 WRAP_CONTENT 的 TextView 量宽时不含尾部那段，于是最后一个 A 被裁掉。
        //   修法：① 关掉 includeFontPadding；② 显式给右侧留出「字距 + 辉光」的余量；
        //        ③ singleLine + 固定最小宽度，任何字体度量下都不会被裁。
        final int glow = dp(act, 3);
        final TextView tv = new TextView(act);
        tv.setText("TGA");
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setTextColor(accent);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        // 不用 letterSpacing：它的尾随间距不计入测量宽度，最后一个字母必被裁掉（真机实测「TG/」）。
        // 改成固定宽度 + 居中，任何字重/主题下都完整显示三个字母。
        tv.setWidth(dp(act, 50));
        tv.setPadding(glow, dp(act, 2), glow, dp(act, 2));
        try {
            if (Build.VERSION.SDK_INT >= 21) tv.setShadowLayer(glow + dp(act, 2), 0f, 0f, blend(accent, 0x66));
        } catch (Throwable ignored) {}
        box.addView(tv);

        // ── 底部渐隐强调线（透明 → 强调色 → 透明）──
        final View line = new View(act);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(act, 30), Math.max(1, dp(act, 1)));
        llp.topMargin = dp(act, 4);
        try {
            line.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{ blend(accent, 0x00), blend(accent, 0xE0), blend(accent, 0x00) }));
        } catch (Throwable ignored) {}
        box.addView(line, llp);

        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70)
                            .withEndAction(new Runnable() {
                                @Override public void run() {
                                    try { v.animate().scaleX(1f).scaleY(1f).setDuration(130).start(); }
                                    catch (Throwable ignored) {}
                                }
                            }).start();
                } catch (Throwable ignored) {}
                if (onClick != null) { try { onClick.run(); } catch (Throwable ignored) {} }
            }
        });
        // 长按：暂时收起（重进界面会回来）
        box.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                try {
                    ViewGroup p = (ViewGroup) v.getParent();
                    if (p != null) p.removeView(v);
                } catch (Throwable ignored) {}
                dockRef = new java.lang.ref.WeakReference<View>(null);
                return true;
            }
        });

        // 呼吸：文字 + 强调线一起明暗，3.4 秒一轮；静止时不抢眼。
        box.setAlpha(0.82f);
        try {
            final android.animation.ValueAnimator va =
                    android.animation.ValueAnimator.ofFloat(0.66f, 1f);
            va.setDuration(1700);
            va.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            va.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            va.addUpdateListener(a -> {
                try {
                    Object o = a.getAnimatedValue();
                    float f = o instanceof Float ? ((Float) o).floatValue() : 1f;
                    box.setAlpha(0.66f + 0.34f * f);
                    tv.setTextColor(blendOn(blend(accent, 0xB0), accent, f));
                    line.setAlpha(0.35f + 0.65f * f);
                } catch (Throwable ignored) {}
            });
            va.start();
            box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    try { va.cancel(); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        return box;
    }

    /** 给颜色套上指定不透明度。 */
    private static int blend(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    /** 在两色之间插值（t=0 → a，t=1 → b），并保留 b 的不透明度。 */
    private static int blendOn(int a, int b, float t) {
        float k = t < 0f ? 0f : (t > 1f ? 1f : t);
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * k);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * k);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k);
        return Color.argb(0xFF, r, g, bl);
    }

    /** 轻量日志（只在 attach 路径调用，量极小；用于排查「入口没出现」）。 */
    private static void log(String msg) {
        try { android.util.Log.i("TGAutoSignModule", msg); } catch (Throwable ignored) {}
    }

    private static int dp(Context c, int v) {
        try {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                    c.getResources().getDisplayMetrics());
        } catch (Throwable t) { return v * 3; }
    }
}
