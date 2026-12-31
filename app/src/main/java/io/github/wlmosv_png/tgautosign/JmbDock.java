package io.github.wlmosv_png.tgautosign;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

/**
 * 模块专属「控制台入口」悬浮标记（2026-12-31，第四版外观）。
 *
 * <h3>为什么不是一条消息</h3>
 * 入口做成聊天里的 /jmb 消息有三个死结：官方版清理不干净会越积越多；
 * 想美化就得 hook 各客户端的聊天渲染（类名/绘制方法全不同，做不到一致）；
 * 而且它会被同步、被清记录带走。改成模块自绘的悬浮标记：
 * 不产生任何消息、不 hook 宿主绘制，官方版与所有 fork 长得完全一样。
 *
 * <h3>外观</h3>
 * 胶囊形终端提示符：左侧强调色 chevron「›」+ 等宽字重 TGA + 末尾闪烁光标，
 * 半透明玻璃底、渐变细描边、顶部内高光、胶囊投影；按下回弹，静止时光标呼吸。
 * 全部用 Canvas 自绘（逐字排布），不依赖 TextView 的 letterSpacing，
 * 不会出现尾部字母被裁掉的问题。
 *
 * <h3>安全性</h3>
 * 普通 View 挂在 DecorView 顶层，异常一律静默跳过；Activity 销毁随之消失（WeakReference）。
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
        final DockView v = new DockView(act);
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (onClick != null) { try { onClick.run(); } catch (Throwable ignored) {} }
            }
        });
        // 长按：暂时收起（重进界面会回来）
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                try {
                    ViewGroup p = (ViewGroup) view.getParent();
                    if (p != null) p.removeView(view);
                } catch (Throwable ignored) {}
                dockRef = new java.lang.ref.WeakReference<View>(null);
                return true;
            }
        });
        return v;
    }

    /**
     * 自绘胶囊：提示符 › + TGA + 闪烁光标。
     */
    private static final class DockView extends View {

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pressedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();
        private final RectF caretRect = new RectF();

        private final boolean dk;
        private final int accent;
        private final int textColor;
        private final float density;

        private float pulse = 0.55f;      // 0..1 呼吸值
        private boolean pressed = false;
        // 2026-12-31 性能：光标呼吸不再用常驻 ValueAnimator（60fps 全屏重绘），
        //   改为 20fps 轻量 tick（50ms 一次），且仅在可见时运行；官方版常驻悬浮条不再拖慢宿主。
        private boolean pulseOn = false;
        private long pulseT0 = 0L;
        private final Runnable pulseTick = new Runnable() {
            @Override public void run() {
                if (!pulseOn) return;
                try {
                    long el = (android.os.SystemClock.uptimeMillis() - pulseT0) % 2500L;
                    float t = el / 1250f;
                    pulse = t <= 1f ? t : (2f - t);
                    invalidate();
                    handler.postDelayed(this, 50L);
                } catch (Throwable ignored) {}
            }
        };

        private void startPulse() {
            if (pulseOn) return;
            pulseOn = true;
            pulseT0 = android.os.SystemClock.uptimeMillis();
            handler.removeCallbacks(pulseTick);
            handler.postDelayed(pulseTick, 50L);
        }

        private void stopPulse() {
            pulseOn = false;
            handler.removeCallbacks(pulseTick);
        }

        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable longPress = new Runnable() {
            @Override public void run() {
                if (!pressed) return;
                pressed = false;
                performLongClick();
            }
        };

        private final float padL, padR, chevW, chevGap, caretGap, caretW, height;
        private final float tracking;
        private final float textW;
        private final float[] charW = new float[3];
        private final String label = "TGA";
        private final Paint.FontMetrics baseMetrics;
        private float baseline;

        DockView(Context c) {
            super(c);
            density = getResources().getDisplayMetrics().density;
            dk = Theme.dark(c);
            accent = Theme.termCyan(c);
            textColor = Theme.termTxt(c);

            padL = dp(11);
            padR = dp(10);
            chevW = dp(4.5f);
            chevGap = dp(6f);
            caretGap = dp(5f);
            caretW = dp(2f);
            height = dp(30f);
            tracking = dp(0.9f);

            textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            textPaint.setTextSize(sp(11.5f));
            textPaint.setColor(textColor);
            textPaint.setSubpixelText(true);
            baseMetrics = textPaint.getFontMetrics();
            float sum = 0f;
            for (int i = 0; i < label.length(); i++) {
                charW[i] = textPaint.measureText(label, i, i + 1);
                sum += charW[i];
            }
            textW = sum + tracking * (label.length() - 1);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, dp(0.8f)));
            hiPaint.setStyle(Paint.Style.STROKE);
            hiPaint.setStrokeWidth(Math.max(1f, dp(0.8f)));

            markPaint.setStyle(Paint.Style.STROKE);
            markPaint.setStrokeWidth(dp(1.6f));
            markPaint.setStrokeCap(Paint.Cap.ROUND);
            markPaint.setStrokeJoin(Paint.Join.ROUND);
            markPaint.setColor(accent);

            caretPaint.setColor(accent);
            caretPaint.setStyle(Paint.Style.FILL);

            setClickable(true);
            setFocusable(true);
            setContentDescription("TGA");
            try {
                if (Build.VERSION.SDK_INT >= 21) {
                    setElevation(dp(5f));
                    setOutlineProvider(new ViewOutlineProvider() {
                        @Override public void getOutline(View view, Outline outline) {
                            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                                    view.getHeight() / 2f);
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }

        private float dp(float v) { return v * density; }
        private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                getResources().getDisplayMetrics()); }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = Math.round(padL + chevW + chevGap + textW + caretGap + caretW + padR);
            int h = Math.round(height);
            setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float th = baseMetrics.descent - baseMetrics.ascent;
            baseline = (h - th) / 2f - baseMetrics.ascent;
            rect.set(0f, 0f, w, h);
            clipPath.reset();
            clipPath.addRoundRect(rect, h / 2f, h / 2f, Path.Direction.CW);

            int top, bottom;
            if (dk) {
                top = withAlpha(lighten(Theme.termCard(getContext()), 0.07f), 0xEA);
                bottom = withAlpha(darken(Theme.termCardDeep(getContext()), 0.02f), 0xEA);
            } else {
                top = withAlpha(Color.WHITE, 0xF4);
                bottom = withAlpha(blend(Theme.termCard(getContext()), accent, 0.06f), 0xF4);
            }
            bgPaint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
            borderPaint.setShader(new LinearGradient(0, 0, w, 0,
                    withAlpha(accent, 0x5C), withAlpha(accent, 0x28), Shader.TileMode.CLAMP));
            // 顶部内高光：中间亮、两端渐隐（玻璃感）
            hiPaint.setShader(new LinearGradient(0, 0, w, 0,
                    new int[]{withAlpha(0xFFFFFF, 0x00), withAlpha(0xFFFFFF, dk ? 0x34 : 0x78),
                            withAlpha(0xFFFFFF, 0x00)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            // 光标柔光：shader 只建一次（原实现每帧 new RadialGradient，很贵），亮度用 paint.alpha 调
            try {
                float cx = w - padR - caretW / 2f;
                float cy = h / 2f;
                float gr = dp(7f);
                glowPaint.setShader(new RadialGradient(cx, cy, gr,
                        new int[]{withAlpha(accent, 0x50), withAlpha(accent, 0x00)},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            } catch (Throwable ignored) {}
            pressedPaint.setColor(withAlpha(0xFFFFFF, dk ? 0x12 : 0x20));
        }

        @Override protected void onDraw(Canvas canvas) {
            final int w = getWidth();
            final int h = getHeight();
            final float r = h / 2f;

            // 1) 胶囊底
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, bgPaint);

            // 2) 顶部内高光 + 按压反馈（不再 save/clipPath/restore —— 都在胶囊内部，无需裁剪）
            float hy = dp(1.2f);
            canvas.drawLine(r * 0.55f, hy, w - r * 0.55f, hy, hiPaint);
            if (pressed) {
                canvas.drawRoundRect(rect, r, r, pressedPaint);
            }

            // 3) 渐变细描边（呼吸时描边略亮）
            float bp = 0.72f + 0.28f * pulse;
            borderPaint.setAlpha(Math.round(255 * bp));
            rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
            canvas.drawRoundRect(rect, r, r, borderPaint);

            // 4) 提示符 ›
            float cy = h / 2f;
            float cx = padL;
            float half = dp(2.1f);
            float dy = dp(2.6f);
            canvas.drawLine(cx, cy - dy, cx + half, cy, markPaint);
            canvas.drawLine(cx + half, cy, cx, cy + dy, markPaint);

            // 5) TGA（逐字排布，字距精确，不会被裁）
            float tx = cx + chevW + chevGap;
            for (int i = 0; i < label.length(); i++) {
                canvas.drawText(label, i, i + 1, tx, baseline, textPaint);
                tx += charW[i] + tracking;
            }

            // 6) 末尾闪烁光标 + 柔光
            float caretX = w - padR - caretW;
            float caretH = dp(10.5f);
            float topY = cy - caretH / 2f;
            caretRect.set(caretX, topY, caretX + caretW, topY + caretH);
            float ca = 0.22f + 0.78f * pulse;
            caretPaint.setColor(withAlpha(accent, Math.round(255 * ca)));
            canvas.drawRoundRect(caretRect, caretW / 2f, caretW / 2f, caretPaint);

            // 光标外一圈很淡的辉光（shader 已缓存，仅调 paint alpha）
            float gr = dp(7f);
            glowPaint.setAlpha(Math.max(0, Math.min(255, Math.round(255 * pulse))));
            canvas.drawCircle(caretX + caretW / 2f, cy, gr, glowPaint);
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = true;
                    animate().cancel();
                    animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start();
                    handler.removeCallbacks(longPress);
                    handler.postDelayed(longPress, 620L);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float x = ev.getX(), y = ev.getY();
                    boolean inside = x >= 0 && x <= getWidth() && y >= 0 && y <= getHeight();
                    if (!inside && pressed) {
                        pressed = false;
                        handler.removeCallbacks(longPress);
                        animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(longPress);
                    if (pressed) {
                        pressed = false;
                        bounceBack();
                        performClick();
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPress);
                    pressed = false;
                    bounceBack();
                    invalidate();
                    return true;
            }
            return super.onTouchEvent(ev);
        }

        private void bounceBack() {
            try {
                animate().cancel();
                animate().scaleX(1f).scaleY(1f).setDuration(200)
                        .setInterpolator(new OvershootInterpolator(1.7f)).start();
            } catch (Throwable ignored) {}
        }

        @Override public boolean performClick() {
            return super.performClick();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            try { if (isShown()) startPulse(); } catch (Throwable ignored) {}
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            try {
                if (visibility == VISIBLE && isAttachedToWindow()) startPulse();
                else stopPulse();
            } catch (Throwable ignored) {}
        }

        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            try {
                if (visibility == VISIBLE && isAttachedToWindow()) startPulse();
                else stopPulse();
            } catch (Throwable ignored) {}
        }

        @Override protected void onDetachedFromWindow() {
            stopPulse();
            try { handler.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
            super.onDetachedFromWindow();
        }
    }

    // ─────────────────────────── 颜色工具 ───────────────────────────

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static int blend(int a, int b, float t) {
        float k = t < 0f ? 0f : (t > 1f ? 1f : t);
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * k);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * k);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k);
        return Color.rgb(r, g, bl);
    }

    private static int lighten(int c, float t) { return blend(c, 0xFFFFFF, t); }
    private static int darken(int c, float t) { return blend(c, 0x000000, t); }

    private static int dp(Context c, int v) {
        try {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                    c.getResources().getDisplayMetrics());
        } catch (Throwable t) { return v * 3; }
    }

    /** 轻量日志（只在 attach 路径调用，量极小；用于排查「入口没出现」）。 */
    private static void log(String msg) {
        try { android.util.Log.i("TGAutoSignModule", msg); } catch (Throwable ignored) {}
    }
}
