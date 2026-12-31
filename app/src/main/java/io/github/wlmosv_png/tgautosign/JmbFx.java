package io.github.wlmosv_png.tgautosign;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.Random;

/**
 * /jmb 被拦下时的「专属出站动画」（2026-12-31）。
 *
 * <h3>为什么需要</h3>
 * 发 /jmb 时消息被网络层拦下、不真的发出。以前用户只看到一条「发送中」，随后被清理成
 * 红色感叹号或直接消失 —— 没有任何「命令被模块接住了」的反馈，看起来像发失败。
 * 现在在拦截的那一刻播一段终端风格的短动画（约 1.2 秒），把「拦截 → 解密 → 通道就绪」
 * 讲清楚，再进入控制台。
 *
 * <h3>为什么这样实现（安全性）</h3>
 * <ul>
 *   <li><b>不 hook 宿主绘制</b>：不碰 ChatMessageCell / 气泡 / sendStateDrawable，
 *       只在宿主 Activity 的 content 容器上叠一层自己的 View，播完立刻移除。</li>
 *   <li><b>失败即跳过</b>：任何异常（拿不到 Activity、Activity 已销毁、addView 失败）
 *       都直接回调 onDone，控制台照常打开 —— 动画永远不能挡住命令。</li>
 *   <li><b>单例</b>：上一段还没播完又来一条命令，先把旧的摘掉，不会叠层。</li>
 *   <li><b>不参与任何业务判定</b>：纯视觉，不写 prefs、不改状态。</li>
 * </ul>
 */
final class JmbFx {

    private JmbFx() {}

    /** 动画总时长（毫秒）。够看清、又不至于让人等。 */
    private static final long TOTAL_MS = 1200L;

    /** 当前正在播的覆盖层（同一时刻最多一个）。 */
    private static java.lang.ref.WeakReference<View> current = new java.lang.ref.WeakReference<View>(null);

    /**
     * 播放一次拦截动画。
     *
     * @param act    宿主 Activity（拿不到就立刻回调）
     * @param cmd    被拦下的命令原文（显示在动画里，让用户确认「是我刚发的那条」）
     * @param onDone 动画结束（或被跳过）后执行；保证只执行一次
     */
    static void play(final Activity act, final String cmd, final Runnable onDone) {
        final Runnable once = new Runnable() {
            private boolean fired;
            @Override public void run() {
                if (fired) return;
                fired = true;
                if (onDone != null) {
                    try { onDone.run(); } catch (Throwable ignored) {}
                }
            }
        };
        try {
            if (act == null || act.isFinishing()) { once.run(); return; }
            if (Build.VERSION.SDK_INT >= 17 && act.isDestroyed()) { once.run(); return; }
            ViewGroup root = act.findViewById(android.R.id.content);
            if (root == null) { once.run(); return; }
            // 上一次没播完：先摘掉，避免叠层（旧动画的回调也要放行，不能把前一条命令吞掉）
            View old = current.get();
            if (old != null) {
                try {
                    if (old.getParent() instanceof ViewGroup) ((ViewGroup) old.getParent()).removeView(old);
                } catch (Throwable ignored) {}
            }
            final FxView v = new FxView(act, cmd == null ? "/jmb" : cmd);
            current = new java.lang.ref.WeakReference<View>(v);
            root.addView(v, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            v.start(new Runnable() {
                @Override public void run() {
                    try {
                        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
                    } catch (Throwable ignored) {}
                    if (current.get() == v) current = new java.lang.ref.WeakReference<View>(null);
                    once.run();
                }
            });
        } catch (Throwable t) {
            once.run();
        }
    }

    // ─────────────────────────── 绘制 ───────────────────────────

    private static final class FxView extends View {

        private static final String SCRAMBLE = "01<>/\\|#*+=-_%$&@";
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private final String cmd;
        private final float dp1;
        private final Typeface mono = Typeface.MONOSPACE;
        private float progress;
        private ValueAnimator anim;
        private boolean finished;

        FxView(Context c, String cmd) {
            super(c);
            this.cmd = cmd == null ? "/jmb" : cmd.trim();
            dp1 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1f,
                    c.getResources().getDisplayMetrics());
            setClickable(true);          // 吞掉期间的点击，避免误触聊天
            setFocusable(false);
            setWillNotDraw(false);
        }

        void start(final Runnable onEnd) {
            try {
                anim = ValueAnimator.ofFloat(0f, 1f);
                anim.setDuration(TOTAL_MS);
                anim.addUpdateListener(a -> {
                    try {
                        Object o = a.getAnimatedValue();
                        progress = o instanceof Float ? ((Float) o).floatValue() : 0f;
                        invalidate();
                    } catch (Throwable ignored) {}
                });
                anim.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator a) { finish(onEnd); }
                    @Override public void onAnimationCancel(android.animation.Animator a) { finish(onEnd); }
                });
                anim.start();
            } catch (Throwable t) { finish(onEnd); }
        }

        private void finish(Runnable onEnd) {
            if (finished) return;
            finished = true;
            try { if (anim != null) anim.removeAllUpdateListeners(); } catch (Throwable ignored) {}
            anim = null;
            if (onEnd != null) { try { onEnd.run(); } catch (Throwable ignored) {} }
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            try { if (anim != null) { anim.cancel(); anim = null; } } catch (Throwable ignored) {}
        }

        @Override protected void onDraw(Canvas c) {
            try {
                drawFx(c);
            } catch (Throwable ignored) {}
        }

        private void drawFx(Canvas c) {
            final int W = getWidth(), H = getHeight();
            if (W <= 0 || H <= 0) return;
            final float t = clamp01(progress);

            // ── 背景：淡入 → 保持 → 淡出（遮住下面的聊天，注意力集中）──
            float dim = t < 0.14f ? (t / 0.14f) * 0.80f
                    : t > 0.90f ? ((1f - t) / 0.10f) * 0.80f
                    : 0.80f;
            c.drawColor(Color.argb((int) (clamp01(dim) * 255), 0, 0, 0));

            final float cardW = Math.min(W * 0.86f, 560f * dp1);
            final float cardH = 178f * dp1;
            final float cx = W / 2f;
            final float cy = H / 2f;

            // 卡片轻微上浮 + 缩放（入场动画的一部分）
            float intro = clamp01(t / 0.18f);
            float ease = 1f - (1f - intro) * (1f - intro);
            float scale = 0.94f + 0.06f * ease;
            float rise = (1f - ease) * 14f * dp1;

            c.save();
            c.translate(cx, cy + rise);
            c.scale(scale, scale);

            // 跟随模块主题色板（用户在「配色方案」里换主题时动画一起变）
            final int cyan = Theme.termCyan(getContext());
            final int amber = Theme.termAmber(getContext());
            final int green = Theme.termGreen(getContext());
            final int muted = Theme.termMuted(getContext());
            final int ink = Theme.termCardDeep(getContext());

            RectF card = new RectF(-cardW / 2f, -cardH / 2f, cardW / 2f, cardH / 2f);

            // 卡片底色 + 描边（描边在「就绪」阶段闪一下绿）
            boolean ready = t >= 0.72f;
            int edge = ready ? green : cyan;
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(ink);
            bg.setAlpha(240);
            c.drawRoundRect(card, 14f * dp1, 14f * dp1, bg);
            bg.setStyle(Paint.Style.STROKE);
            bg.setStrokeWidth(1.6f * dp1);
            bg.setColor(edge);
            bg.setAlpha(ready ? 210 : 150);
            c.drawRoundRect(card, 14f * dp1, 14f * dp1, bg);

            // ── 扫描线：解码阶段自上而下扫过一次 ──
            if (t > 0.16f && t < 0.70f) {
                float scanY = card.top + cardH * ((t - 0.16f) / 0.54f);
                p.setStyle(Paint.Style.FILL);
                p.setColor(cyan);
                p.setAlpha(46);
                c.drawRect(card.left + 2f * dp1, scanY - 9f * dp1, card.right - 2f * dp1, scanY + 9f * dp1, p);
                p.setAlpha(180);
                c.drawRect(card.left + 2f * dp1, scanY - 0.7f * dp1, card.right - 2f * dp1, scanY + 0.7f * dp1, p);
            }

            final float padX = 16f * dp1;
            final float left = card.left + padX;
            final float right = card.right - padX;

            // ── 第 1 行：标签 ──
            p.setTypeface(mono);
            p.setTextSize(11f * dp1);
            p.setColor(cyan);
            p.setAlpha(ready ? 200 : 235);
            p.setStyle(Paint.Style.FILL);
            String tagL = "◆ TGAS";
            c.drawText(tagL, left, card.top + 26f * dp1, p);

            p.setColor(muted);
            p.setAlpha(200);
            String tagR = ready ? "LINK OK" : "INTERCEPT";
            float trW = p.measureText(tagR);
            c.drawText(tagR, right - trW, card.top + 26f * dp1, p);

            // 分隔线
            p.setColor(edge);
            p.setAlpha(70);
            c.drawRect(left, card.top + 36f * dp1, right, card.top + 36.6f * dp1, p);

            // ── 第 2 行：命令（乱码逐步解密）──
            final String plain = cmd.length() > 24 ? cmd.substring(0, 24) : cmd;
            float reveal = clamp01((t - 0.20f) / 0.42f);
            int shown = (int) Math.floor(reveal * plain.length());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < plain.length(); i++) {
                char ch = plain.charAt(i);
                if (i < shown || ch == ' ' || ch == '/') { sb.append(ch); continue; }
                sb.append(SCRAMBLE.charAt(rnd.nextInt(SCRAMBLE.length())));
            }
            p.setTextSize(17f * dp1);
            p.setTypeface(Typeface.create(mono, Typeface.BOLD));
            p.setColor(ready ? green : Theme.termTxt(getContext()));
            p.setAlpha(250);
            c.drawText(sb.toString(), left, card.top + 74f * dp1, p);

            // 解密进度数字（右侧，等宽对齐）
            p.setTextSize(11f * dp1);
            p.setTypeface(mono);
            p.setColor(muted);
            p.setAlpha(190);
            String pct = (int) Math.round(reveal * 100) + "%";
            c.drawText(pct, right - p.measureText(pct), card.top + 74f * dp1, p);

            // ── 第 3 行：进度方块 ──
            final int blocks = 18;
            final float gap = 3.6f * dp1;
            final float bw = (right - left - gap * (blocks - 1)) / blocks;
            final float by = card.top + 96f * dp1;
            final float bh = 5.2f * dp1;
            int lit = (int) Math.floor(reveal * blocks);
            for (int i = 0; i < blocks; i++) {
                float x0 = left + i * (bw + gap);
                p.setColor(i < lit ? (ready ? green : cyan) : muted);
                p.setAlpha(i < lit ? 245 : 60);
                c.drawRect(x0, by, x0 + bw, by + bh, p);
            }

            // ── 第 4 行：状态 ──
            p.setTextSize(12f * dp1);
            p.setTypeface(mono);
            p.setColor(ready ? green : amber);
            p.setAlpha(235);
            String status = ready ? Lang.tr("通道就绪 · 正在进入控制台")
                                  : Lang.tr("命令已拦截 · 建立本地通道");
            c.drawText(status, left, card.bottom - 20f * dp1, p);

            c.restore();
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
