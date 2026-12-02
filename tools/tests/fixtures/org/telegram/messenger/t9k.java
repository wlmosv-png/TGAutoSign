package org.telegram.messenger;

import java.util.ArrayList;

/**
 * 夹具（混淆形态）：精确复刻 Telegram 13.4.2 (73941) 的 MessagesController。
 *
 * <p>13.4.2 实测形态（APK 里类名是 {@code o77}）：
 * <pre>
 *   static o77      s1(int)   ← 真正的 getInstance（返回自身）
 *   static SharedPreferences w1(int)  ← 另一个 static (I)，结构上和它撞参数表
 * </pre>
 *
 * <p>这两者**只有返回类型不同**。一旦「返回类型提示」失效（映射表无该版本档 +
 * 自愈结果还没写回时必然失效），纯参数表判定就是「多候选」→ 返回 null
 * → getInstance 解不出来 → 运行日志刷「MessagesController 为空」→ 签到全灭。
 *
 * <p>本夹具用于 {@code HostSingletonResolveTest} 锁死这条回归。
 */
public class t9k {

    /** 真正的单例访问器（对应 13.4.2 的 o77.s1）。 */
    public static t9k getInstance(int account) { return null; }

    /**
     * 另一个 static (int) 方法（对应 13.4.2 的 o77.w1 → SharedPreferences）。
     * 返回值刻意不用混淆类型，避免夹具依赖更多包。
     */
    public static java.util.ArrayList notSingleton(int account) { return null; }

    /** MessagesController 的宽字段（占位，供契约校验用）。 */
    public ArrayList dialogs = new ArrayList();

    /** 对应 13.4.2 的 processUpdateArray。 */
    public boolean processUpdateArray(ArrayList a, ArrayList b, ArrayList c,
                                      boolean d, int e) { return false; }
}
