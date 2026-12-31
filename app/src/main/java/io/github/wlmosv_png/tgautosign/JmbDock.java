package io.github.wlmosv_png.tgautosign;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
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
 * 模块专属「控制台入口」悬浮按钮（2026-12-31）。
 *
 * <h3>为什么不再是「一条消息」</h3>
 * 以前的入口是拦截后留在聊天里的那条 /jmb 消息：
 * <ul>
 *   <li>官方版清理不干净 → 每发一次就多一个「发送错误」气泡，越积越多；</li>
 *   <li>想美化它就得 hook 聊天渲染（ChatMessageCell / sendStateDrawable），
 *       而官方版和各 fork 的类名、绘制方法都不一样 —— 不可能做到「所有版本一致」；</li>
 *   <li>它是聊天记录的一部分，会占位、会被同步、会被清记录带走。</li>
 * </ul>
 * 现在改成模块自己画的悬浮入口：不产生任何消息、不 hook 宿主绘制、
 * 所有客户端（官方 / Nagram / NagramX / extera / Turrit …）长得完全一样。
 *
 * <h3>安全性</h3>
 * <ul>
 *   <li>只是一个普通 View，挂在宿主 Activity 的 content 容器上；</li>
 *   <li>任何异常都静默跳过，绝不影响宿主与命令；</li>
 *   <li>Activity 销毁时随窗口一起消失，不持有强引用（WeakReference）。</li>
 * </ul>
 */
final class JmbDock {

    private JmbDock() {}

    /** 当前挂着的入口（同一时刻最多一个）。 */
    private static java.lang.ref.WeakReference<View> dockRef =
            new java.lang.ref.WeakReference<View>(null);
    private static java.lang.ref.WeakReference<Activity> hostRef =
            new java.lang.ref.WeakReference<Activity>(null);

    private static final int TAG_ID = 0x7A1B0C01;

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
     * 把入口挂到 Activity 上（幂等）。
     *
     * @param act     宿主 Activity
     * @param onClick 点一下要做什么（打开控制台）
     */
    static void attach(final Activity act, final Runnable onClick) {
        try {
            if (act == null || act.isFinishing()) return;
            if (Build.VERSION.SDK_INT >= 17 && act.isDestroyed()) return;
            if (isAttachedTo(act)) return;
            ViewGroup root = act.findViewById(android.R.id.content);
            if (root == null) return;
            detach();

            final View dock = build(act, onClick);
            int bottom = dp(act, 96);      // 底部 tab 上沿 + 一点留白
            int left = dp(act, 16);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.START;
            lp.bottomMargin = bottom;
            lp.leftMargin = left;
            root.addView(dock, lp);
            dockRef = new java.lang.ref.WeakReference<View>(dock);
            hostRef = new java.lang.ref.WeakReference<Activity>(act);
        } catch (Throwable ignored) {}
    }

    // ─────────────────────────── 外观 ───────────────────────────

    /**
     * 悬浮入口本体：**只有 TGA 三个字母**，无边框、无底色块。
     *
     * 设计取舍（2026-12-31 第三版）：
     *   · 去掉圆角卡片/描边 —— 那看起来像「另一个界面元素」，压在聊天上很脏；
     *   · 用等宽字体 + 字距 + 极淡的青色辉光做「印记感」，静止时 alpha 呼吸，
     *     一眼能看见但不抢内容；
     *   · 触摸区域就是这三个字母本身（外加 8dp 内边距），四周不拦截任何手势；
     *   · 键盘弹出时被输入法覆盖属于预期（不跟随键盘上移，避免挡输入框）。
     */
    private static View build(final Activity act, final Runnable onClick) {
        // 颜色跟随模块主题色板：用户换「配色方案」时这里一起变
        final int accent = Theme.termCyan(act);
        final int faint = Theme.termMuted(act);

        final TextView tv = new TextView(act);
        tv.setText("TGA");
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setTextColor(accent);
        tv.setIncludeFontPadding(false);
        tv.setPadding(dp(act, 10), dp(act, 9), dp(act, 10), dp(act, 9));
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                tv.setLetterSpacing(0.22f);
                tv.setShadowLayer(dp(act, 6), 0f, 0f, accent);   // 柔和辉光
            }
        } catch (Throwable ignored) {}
        tv.setGravity(Gravity.CENTER);

        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    v.animate().scaleX(0.86f).scaleY(0.86f).alpha(1f).setDuration(70)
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
        // 长按：暂时收起（重进聊天页会回来）
        tv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                try {
                    ViewGroup p = (ViewGroup) v.getParent();
                    if (p != null) p.removeView(v);
                } catch (Throwable ignored) {}
                dockRef = new java.lang.ref.WeakReference<View>(null);
                return true;
            }
        });

        // 呼吸：0.72 ↔ 1.0，3 秒一轮。静止时略透明，不喧宾夺主。
        tv.setAlpha(0.72f);
        try {
            final android.animation.ValueAnimator va =
                    android.animation.ValueAnimator.ofFloat(0.62f, 1f);
            va.setDuration(1700);
            va.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            va.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            va.addUpdateListener(a -> {
                try {
                    Object o = a.getAnimatedValue();
                    float f = o instanceof Float ? ((Float) o).floatValue() : 1f;
                    tv.setAlpha(f);
                    // 辉光随亮度一起呼吸：fv 越大，阴影半径越大
                    if (Build.VERSION.SDK_INT >= 21) {
                        tv.setShadowLayer(dp(act, 4) + f * dp(act, 5), 0f, 0f, accent);
                    }
                } catch (Throwable ignored) {}
            });
            va.start();
            tv.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    try { va.cancel(); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        // 提示色（未用到的 faint 保留在配色里，供后续细化）
        if (faint == 0) tv.setTextColor(accent);
        return tv;
    }

    private static int dp(Context c, int v) {
        try {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                    c.getResources().getDisplayMetrics());
        } catch (Throwable t) { return v * 3; }
    }
}
