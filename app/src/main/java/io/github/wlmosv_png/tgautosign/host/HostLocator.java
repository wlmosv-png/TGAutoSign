package io.github.wlmosv_png.tgautosign.host;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 宿主符号**运行时自动定位**（2026-11-12 引入）。
 *
 * <p>判据与 {@code tools/hostmap-gen.py} 同源（离线生成映射表用的就是这一套），
 * 区别只是数据来源从 apk-index 换成 {@link DexReader} 的纯字节解析。
 * <b>两边改动必须同步</b>，否则会出现「离线能生成、线上定不出」的裂缝。
 *
 * <p>为什么不能靠映射表：Telegram 每个版本都重排 {@code org.telegram.messenger.*}
 * 类名，任何逐版本硬编码都必然过期（13.2.1 的表在 13.2.2 上整表失配，锚点 A/B 全不安装）。
 * 本类让模块**自己找**，只有结构（方法签名/常量字符串）真变了才需要人工介入。
 */
public final class HostLocator {

    /** 需要定位的 9 个符号（与 HostSymbols.CLASS_MAPS 的键一致）。 */
    public static final String[] LEGACY = {
            "MessagesController", "NotificationCenter", "BaseController", "UserConfig",
            "SharedConfig", "MessagesStorage", "DialogObject", "SendMessagesHelper",
            "UserNameResolver",
    };

    private static final String PKG = "org.telegram.messenger.";
    private static final String BC_FQN = PKG + "BaseController";
    private static final String OBJECT = "java.lang.Object";

    public static final class Result {
        public final Map<String, String> found = new LinkedHashMap<>();
        public final List<String> notes = new ArrayList<>();
        public final Set<String> candidates = new LinkedHashSet<>();
        public long scanMs;

        public boolean complete() {
            for (String k : LEGACY) if (found.get(k) == null) return false;
            return true;
        }

        public int missing() {
            int n = 0;
            for (String k : LEGACY) if (found.get(k) == null) n++;
            return n;
        }
    }

    private HostLocator() {}

    public static Result locate(DexReader r) {
        Result res = new Result();
        if (r == null) {
            res.notes.add("DexReader 为空（宿主 APK 读不到）");
            return res;
        }
        long t0 = System.currentTimeMillis();
        try {
            run(r, res);
        } catch (Throwable t) {
            res.notes.add("定位异常: " + t);
        }
        res.scanMs = System.currentTimeMillis() - t0;
        return res;
    }

    private static void run(DexReader r, Result res) {
        Set<String> cands = shortTopLevelClasses(r);
        res.candidates.addAll(cands);

        // ① MessagesController —— 全包唯一 (ArrayList,ArrayList,ArrayList,boolean,int)->boolean
        List<String> mc = new ArrayList<>();
        for (String c : cands) {
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if ("(Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/ArrayList;ZI)".equals(m.params)
                        && "Z".equals(m.ret)) { mc.add(c); break; }
            }
        }
        if (mc.size() != 1) {
            res.notes.add("MessagesController 候选=" + mc);
            return;                                  // 后面全部依赖它，定不出就止损
        }
        String mcCls = mc.get(0);
        res.found.put("MessagesController", mcCls);

        // ② BaseController —— MessagesController 的父类
        String bc = r.superOf(mcCls);
        // 2026-12-01：不再要求父类在 org.telegram.messenger 包下 ——
        //   13.4.0 起 R8 把业务类搬进默认包（MessagesController=Le47; 父类 Ltb0;），
        //   旧判据 `bc.startsWith("org.telegram.messenger.")` 会直接止损，后面 7 个符号全丢。
        //   现在只要求「父类不是 java.lang.Object / 框架类」即可。
        if (bc == null || OBJECT.equals(bc) || isForeignNamespace(bc)) {
            res.notes.add("BaseController: " + mcCls + " 的父类异常（" + bc + "）");
            return;
        }
        res.found.put("BaseController", bc);

        // ③ NotificationCenter —— (int,Object[])->void + 体内调用 keyAt + **父类为 Object**
        //
        // 2026-12-01 加严（13.4 实测）：旧判据只要求「有 (int,Object[])->void + 提到 keyAt」，
        //   在 13.4 上命中 2 个（tq1 / he7）→ 多候选 → 判定失败。
        //   其中 tq1 是 UI 类（父类 org.telegram.ui.ActionBar.e），he7 才是真正的
        //   NotificationCenter（父类 Object，static f(int)->he7 即 getInstance，
        //   k(int,Object[]) 即 postNotificationName，实例字段是 6 个 SparseArray）。
        //   加两条结构判据即可唯一：① 父类 Object（单例控制器不继承 UI/Controller 基类）；
        //   ② 存在 static (int) -> 自身 的工厂方法。
        List<String> nc = new ArrayList<>();
        for (String c : cands) {
            if (!OBJECT.equals(r.superOf(c))) continue;
            boolean sig = false, factory = false;
            String selfDesc2 = "L" + c.replace('.', '/') + ";";
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if ("(I[Ljava/lang/Object;)".equals(m.params) && "V".equals(m.ret)) sig = true;
                if (m.isStatic && "(I)".equals(m.params) && selfDesc2.equals(m.ret)) factory = true;
            }
            if (!sig || !factory) continue;
            for (String ref : r.invokeRefsOf(c)) {
                if (ref != null && ref.contains("keyAt")) { nc.add(c); break; }
            }
        }
        pick(res, "NotificationCenter", nc);

        // ④ UserConfig —— 引用字符串 "userconfing"（TG 的历史拼写）且父类是 BaseController
        List<String> uc = new ArrayList<>();
        for (String c : cands) {
            if (!bc.equals(r.superOf(c))) continue;
            if (r.stringRefsOf(c).contains("userconfing")) uc.add(c);
        }
        pick(res, "UserConfig", uc);

        // ⑤ MessagesStorage —— 引用 "cache4.db" 且父类是 BaseController
        List<String> ms = new ArrayList<>();
        for (String c : cands) {
            if (!bc.equals(r.superOf(c))) continue;
            if (r.stringRefsOf(c).contains("cache4.db")) ms.add(c);
        }
        pick(res, "MessagesStorage", ms);

        // ⑥ SharedConfig —— 引用 "mainconfig" 且父类为 Object；多个时取字段最多的（超宽配置类）
        List<String> sc = new ArrayList<>();
        for (String c : cands) {
            if (!OBJECT.equals(r.superOf(c))) continue;
            if (r.stringRefsOf(c).contains("mainconfig")) sc.add(c);
        }
        if (sc.size() > 1) {
            String best = null;
            int bestN = -1;
            for (String c : sc) {
                int n = r.fieldsOf(c).size();
                if (n >= 50 && n > bestN) { bestN = n; best = c; }
            }
            sc = best == null ? new ArrayList<String>() : java.util.Collections.singletonList(best);
        }
        pick(res, "SharedConfig", sc);

        // ⑦ DialogObject —— 同一个类上同时有 static (Peer)->long 与 static (InputPeer)->long
        List<String> dob = new ArrayList<>();
        for (String c : cands) {
            boolean a = false, b = false;
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if (!m.isStatic) continue;
                if ("(Lorg/telegram/tgnet/TLRPC$Peer;)".equals(m.params) && "J".equals(m.ret)) a = true;
                if ("(Lorg/telegram/tgnet/TLRPC$InputPeer;)".equals(m.params) && "J".equals(m.ret)) b = true;
            }
            if (a && b) dob.add(c);
        }
        pick(res, "DialogObject", dob);

        String selfDesc = "L" + mcCls.replace('.', '/') + ";";
        String bcCtor = "L" + bc.replace('.', '/') + ";";

        // ⑧ SendMessagesHelper —— BaseController 子类 + static(int)->自身 + ≥10 参方法 + invoke BC <init>(I)
        // 注意：selfStatic / big 只看**单字母方法名**的集合 —— 与 hostmap-gen.py 的
        // `members(..., "^[A-Za-z]$")` 同源。不加这条收窄，13.2.2 上有 8 个候选；
        // 加上后唯一命中 rz。（R8 会把次要方法压成 a/b/c…，这是它的稳定副产物。）
        List<String> smh = new ArrayList<>();
        // 2026-12-04：排除已确定符号（MC / BC）。MC 也满足下面整套形态判据，
        //   不排掉就是「2 个候选 → 当歧义拒掉」，真机 Nagram 实测就卡在这。
        java.util.Set<String> settled = new java.util.HashSet<String>(res.found.values());
        for (String c : cands) {
            if (settled.contains(c)) continue;
            if (!bc.equals(r.superOf(c))) continue;
            boolean selfStatic = false, big = false;
            // 2026-12-04 修（未混淆 fork 全灭的第二个同源假设）：
            //   原来 `selfStatic` 与 `big` 都被 `m.name.length() != 1 → continue` 卡住。
            //   那条判据是为 R8 混淆产物写的（次要方法被压成 a/b/c…）；
            //   而未混淆的 fork 里单例访问器就叫 getInstance（10 个字母）
            //   → selfStatic 恒 false → SendMessagesHelper 候选恒 0
            //   → 真机 Nagram 13.0.2 实测自愈停在 8/9。
            //   现在只对 `big`（≥10 参的宽方法）保留单字母收窄 —— 那条是用来
            //   把同为 BC 子类的宽类排掉的、与命名风格强相关，仍有效；
            //   `selfStatic` 改回**按结构判定**（static + (int) + 返回自身），
            //   与混淆与否无关，本来就是最硬的判据。
            String _selfDesc = "L" + c.replace('.', '/') + ";";
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if (m.isStatic && "(I)".equals(m.params) && _selfDesc.equals(m.ret)) selfStatic = true;
                if (m.name == null || m.name.length() != 1) continue;
                if (m.paramCount >= 10) big = true;
            }
            if (!selfStatic || !big) continue;
            // 追加成员判据（同 HostSymbols.METHOD_RET_HINTS 记录的 SMH 成员）：
            // 取"待发消息 id" (long)->long 与 (int,boolean)->void 两个签名，
            // 把 d20/nt/c5/w7 这类同为 BC 子类的宽类排除掉。
            boolean hasSendingId = false, hasRemoveSending = false;
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if ("(J)".equals(m.params) && "J".equals(m.ret)) hasSendingId = true;
                if ("(IZ)".equals(m.params) && "V".equals(m.ret)) hasRemoveSending = true;
            }
            if (!hasSendingId || !hasRemoveSending) continue;
            boolean callsBcCtor = false;
            for (String ref : r.invokeRefsOf(c)) {
                if (ref != null && ref.startsWith(bcCtor) && ref.contains("-><init>(I)")) { callsBcCtor = true; break; }
            }
            if (callsBcCtor) smh.add(c);
        }
        pick(res, "SendMessagesHelper", smh);

        // ⑨ UserNameResolver —— new TL_contacts_resolveUsername + **解析器形态**
        //
        // 2026-12-01 加严（13.4 实测）：旧判据「提到 TL_contacts_resolveUsername 就算」
        //   在 13.4 上命中 14 个类（多个 UI/工具类都会 new 这个请求）→ 多候选 → 判定失败。
        //   真正的 UserNameResolver（13.4 = syb）形态很特殊：
        //     · 父类 java.lang.Object（纯逻辑工具，不继承 Controller/UI）；
        //     · 有一个 **返回非 void**、参数表是 (String,String,回调) 的方法
        //       —— 13.4 实测 syb->a(String,String,yzb) 返回 ts8；
        //   这条把「发请求的 UI 类」全部排除，只剩解析器本身。
        List<String> unr = new ArrayList<>();
        for (String c : cands) {
            if (!OBJECT.equals(r.superOf(c))) continue;
            boolean mention = false;
            for (String ref : r.invokeRefsOf(c)) {
                if (ref != null && ref.contains("TL_contacts_resolveUsername;-><init>")) { mention = true; break; }
            }
            if (!mention) continue;
            boolean resolverShape = false;
            for (DexReader.MethodInfo m : r.methodsOf(c)) {
                if ("V".equals(m.ret)) continue;                    // 必须是返回值的方法
                String p2 = m.params;
                // 形态：前两个参数都是 String（用户名 + 可选参数），返回值非 void
                if (!p2.startsWith("(Ljava/lang/String;Ljava/lang/String;")) continue;
                resolverShape = true;
                break;
            }
            if (resolverShape) unr.add(c);
        }
        pick(res, "UserNameResolver", unr);

        // 兜底标注：把没定出来的原因写清楚，便于人工判断
        for (String k : LEGACY) {
            if (!res.found.containsKey(k)) res.notes.add(k + " 未定位");
        }
    }

    /** 唯一才采用；多候选/零候选都记 note 并放弃（宁可留空，也不猜）。 */
    private static void pick(Result res, String legacy, List<String> cands) {
        if (cands.size() == 1) {
            res.found.put(legacy, cands.get(0));
        } else {
            res.notes.add(legacy + " 候选数=" + cands.size() + "（" + cands + "）");
        }
    }

    /**
     * 候选类池（2026-12-01 重做，事故驱动）。
     *
     * <p><b>旧实现为什么必然失效</b>：只收 {@code org.telegram.messenger} 包下 ≤4 字符的顶层类。
     * 13.4.0 起 R8 把**整个 messenger 包的类都搬进了默认包** ——
     * 实测 13.4.0(73711) 的 MessagesController 是 {@code Le47;}（默认包，350 方法/316 字段），
     * UserConfig 是 {@code Lgyb;}，BaseController 是 {@code Ltb0;}。
     * 于是按包前缀筛出的候选只剩 2 个 → MessagesController 候选=[] →
     * 自愈 0/9 全灭 → 用户侧「TG 一更新模块就不能用」。
     *
     * <p><b>现在</b>：不再用包名做**准入**条件，改为
     * <ol>
     *   <li>排除明显无关的命名空间（android\/androidx\/kotlin\/java\/org.telegram.tgnet 等）；</li>
     *   <li>只要**顶层短名**（无 {@code $}、无内部 {@code .}）且名字长度 ≤ {@link #NAME_MAX}；</li>
     *   <li>保留原包名类（老版本与未混淆 fork 行为不变）。</li>
     * </ol>
     * 收窄仍靠「短名」这一条 —— R8 的混淆名一律短，两万类里绝大多数是第三方库的长名。
     */
    private static Set<String> shortTopLevelClasses(DexReader r) {
        Set<String> out = collect(r, NAME_MAX);
        // 2026-12-01 审计（P2-1）：自适应放宽。
        //   混淆名长度不是恒定的（13.2/13.3 是 2~3 字符，13.4 出现 3~4 字符）。
        //   若未来某版把短名整体推到 7~8 字符，固定 NAME_MAX=6 会让候选池塌到个位数
        //   → 结构指纹全部"多候选/无候选"→ 自愈失效。候选过少时按 8 再收一次。
        if (out.size() < MIN_CANDIDATES) {
            Set<String> wider = collect(r, NAME_MAX_WIDE);
            if (wider.size() > out.size()) return wider;
        }
        return out;
    }

    /** 候选池低于这个数就认为「短名阈值把小类名挡掉了」，需要放宽。 */
    /** 候选池低于此值即认为短名阈值过窄，触发放宽（供门禁断言）。 */
    public static final int MIN_CANDIDATES = 500;
    /** 放宽后的短名上限。 */
    /** 放宽后的短名上限（供门禁断言）。 */
    public static final int NAME_MAX_WIDE = 8;

    private static Set<String> collect(DexReader r, int maxName) {
        Set<String> out = new LinkedHashSet<>();
        for (String c : r.classes()) {
            if (isCandidateClass(c, maxName)) out.add(c);
        }
        return out;
    }

    /**
     * 单个类是否进入候选池（2026-12-01 审计抽出）。
     *
     * <p>抽出来的原因：准入逻辑原来内联在 {@link #collect} 里，
     * 单测只能间接测 {@code isForeignNamespace}，抓不到
     * 「有人把准入改回包前缀判断」这种变异 —— 而那正是 13.4 全灭的成因。
     * 现在谓词公开，门禁可以直接断言「默认包类必须入选」。
     */
    public static boolean isCandidateClass(String c, int maxName) {
        if (c == null) return false;
        // ① 排除确定无关的命名空间（保留 org.telegram.* 与默认包）
        if (isForeignNamespace(c)) return false;
        String s = c.lastIndexOf('.') < 0 ? c : c.substring(c.lastIndexOf('.') + 1);
        if (s.indexOf('$') >= 0) return false;                  // 内部类
        // ② 2026-12-04 根因修复：宿主自有命名空间**不看长度**。
        //    未混淆的 fork（Nagram / Turrit / Extera …）保留原始长名 ——
        //    MessagesController 短名 18 字符，被旧的 ≤6 阈值整池挡死，
        //    于是自愈 0/9、只能人工给每个 fork 补映射表（用户报的「适配太累」）。
        //    这里按**命名空间**分线：TG 自己的包一律入选，默认包才用短名判据。
        if (isHostOwnNamespace(c)) return true;
        if (s.length() > maxName) return false;                 // 默认包长名 = 非混淆产物
        return true;
    }

    /**
     * 是否属于「宿主自有代码」的命名空间（2026-12-04）。
     *
     * <p>判据：{@code org.telegram.messenger.} 前缀，且**不是**已经判外域的子包
     * （{@code .ui.} / {@code .tgnet} / {@code .voip} 等）。
     *
     * <p>为什么要单列这条：R8 混淆只改**名字**、不改包结构（混淆宿主里这些类会被搬到
     * 默认包，包前缀自然消失）；而未混淆的 fork 保留原名与包名。
     * 于是「包前缀存在」本身就是「这个类没被混淆」的证据 ——
     * 对它套用短名阈值只会把整个 fork 的符号全部挡在门外。
     */
    public static boolean isHostOwnNamespace(String c) {
        if (c == null) return false;
        if (!c.startsWith("org.telegram.messenger.")) return false;
        // 子包排除：这些是 UI / 音视频 / 工具，不是业务控制器（与 isForeignNamespace 同源）
        if (c.startsWith("org.telegram.messenger.ui.")) return false;
        if (c.startsWith("org.telegram.messenger.voip.")) return false;
        if (c.startsWith("org.telegram.messenger.video.")) return false;
        if (c.startsWith("org.telegram.messenger.audioinfo.")) return false;
        if (c.startsWith("org.telegram.messenger.support.")) return false;
        if (c.startsWith("org.telegram.messenger.time.")) return false;
        return true;
    }

    /** 混淆短名的最大长度。R8 实测 2~4（wp\/e47\/gyb\/tb0），给到 6 留余量。 */
    public static final int NAME_MAX = 6;

    /**
     * 是否属于与宿主业务无关的命名空间。
     *
     * <p>只排「一定不是」的：Android 框架、第三方库、Kotlin 运行时、TG 的网络层。
     * {@code org.telegram.messenger.*} 与**默认包**都必须保留 ——
     * 13.4 起 R8 把业务类搬到了默认包。
     */
    public static boolean isForeignNamespace(String c) {
        if (c.startsWith("android.") || c.startsWith("androidx.")) return true;
        if (c.startsWith("java.") || c.startsWith("javax.")) return true;
        if (c.startsWith("kotlin") || c.startsWith("kotlinx.")) return true;
        if (c.startsWith("dalvik.")) return true;
        if (c.startsWith("org.telegram.tgnet")) return true;      // 网络层（含 TLRPC）
        if (c.startsWith("org.telegram.ui.")) return true;         // UI 层（含 LaunchActivity）
        if (c.startsWith("com.google.") || c.startsWith("com.android.")) return true;
        if (c.startsWith("com.facebook.") || c.startsWith("com.coremedia.")) return true;
        return false;
    }
}
