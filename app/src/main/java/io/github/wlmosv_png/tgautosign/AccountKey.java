package io.github.wlmosv_png.tgautosign;

/** Composite keys for in-memory host state, never only the peer or entry id. */
public final class AccountKey {
    private AccountKey() {}
    public static String peer(int account, long peer) { return account + "#" + peer; }
    public static String entry(int account, String entry) { return account + "#" + entry; }
    public static boolean matches(long[] waiting, int account, long peer) {
        return waiting != null && waiting.length >= 2 && waiting[0] == peer && waiting[1] == account;
    }
    /** Release one account's in-flight keys without unlocking any other account. */
    public static int clearPendingForAccount(java.util.Set<String> pending, int account) {
        if (pending == null || account < 0) return 0;
        String prefix = "acc" + account + "_";
        int removed = 0;
        for (String key : new java.util.ArrayList<String>(pending)) {
            if (key != null && key.startsWith(prefix) && pending.remove(key)) removed++;
        }
        return removed;
    }
    public static String entryId(String key) {
        int sep=key.indexOf('#');
        if(sep<1 || sep==key.length()-1) throw new IllegalArgumentException("Invalid task key");
        return key.substring(sep+1);
    }
}
