package io.github.wlmosv_png.tgautosign;

import android.content.SharedPreferences;

import java.util.Map;

/**
 * Preference access. commit() reports synchronous persistence; apply() updates memory
 * immediately but persists asynchronously for standard Android SharedPreferences.
 * Neither API is a cross-process synchronization mechanism. Existing state-machine
 * writes retain their durability contract; this audit does not globally replace them.
 */
public final class PrefsStore {

    private final SharedPreferences prefs;

    public PrefsStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public SharedPreferences raw() { return prefs; }

    // ───────────── 读 ─────────────

    public String s(String key, String def) {
        try { return prefs.getString(key, def); } catch (Throwable t) { return def; }
    }

    public String s(String key) { return s(key, ""); }

    public int i(String key, int def) {
        try { return prefs.getInt(key, def); } catch (Throwable t) { return def; }
    }

    public long l(String key, long def) {
        try { return prefs.getLong(key, def); } catch (Throwable t) { return def; }
    }

    public boolean b(String key, boolean def) {
        try { return prefs.getBoolean(key, def); } catch (Throwable t) { return def; }
    }

    public boolean has(String key) {
        try { return prefs.contains(key); } catch (Throwable t) { return false; }
    }

    public Map<String, ?> all() {
        try { return prefs.getAll(); } catch (Throwable t) { return java.util.Collections.emptyMap(); }
    }

    // ───────────── 写（默认 commit：可被紧随其后的读依赖）─────────────

    /** 写单个键（commit）。返回是否成功。 */
    public boolean set(String key, String v) {
        try { return prefs.edit().putString(key, v).commit(); } catch (Throwable t) { return false; }
    }

    public boolean set(String key, int v) {
        try { return prefs.edit().putInt(key, v).commit(); } catch (Throwable t) { return false; }
    }

    public boolean set(String key, long v) {
        try { return prefs.edit().putLong(key, v).commit(); } catch (Throwable t) { return false; }
    }

    public boolean set(String key, boolean v) {
        try { return prefs.edit().putBoolean(key, v).commit(); } catch (Throwable t) { return false; }
    }

    /** 删单个键（commit）。 */
    public boolean remove(String key) {
        try { return prefs.edit().remove(key).commit(); } catch (Throwable t) { return false; }
    }

    // ───────────── 批量（编辑器封装）─────────────

    /**
     * 批量编辑：**同步落盘**，返回是否成功。
     * 用法：{@code store.tx(ed -> ed.putString(a,b).remove(c));}
     */
    public boolean tx(Tx body) {
        try {
            SharedPreferences.Editor ed = prefs.edit();
            body.apply(ed);
            return ed.commit();
        } catch (Throwable t) { return false; }
    }

    public interface Tx { void apply(SharedPreferences.Editor ed); }

    /**
     * 批量编辑但**异步落盘**（apply）：仅用于"丢了也不影响正确性"的缓存类写入。
     * 涉及状态机的键请用 {@link #tx}。
     */
    public void txFast(Tx body) {
        try {
            SharedPreferences.Editor ed = prefs.edit();
            body.apply(ed);
            ed.apply();
        } catch (Throwable ignored) {}
    }

    // ───────────── 便捷：日期型状态（今天已签等）─────────────

    /** 某键是否等于"今天"（yyyy-MM-dd）。跨天自动视为 false，无需显式清理。 */
    public boolean isToday(String key, String today) {
        return today != null && today.equals(s(key, ""));
    }

    /** 把某键置为今天。 */
    public boolean markToday(String key, String today) { return set(key, today); }
}
