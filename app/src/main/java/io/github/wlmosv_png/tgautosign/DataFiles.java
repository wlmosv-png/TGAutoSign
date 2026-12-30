package io.github.wlmosv_png.tgautosign;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/** Bounded JSON file IO; same-directory replacement never exposes a partially written file. */
public final class DataFiles {
    private DataFiles() {}
    public static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    public static String readUtf8(File file, int limit) throws IOException {
        if (limit <= 0 || file.length() > limit) throw new IOException("JSON file exceeds limit");
        try (InputStream in = new FileInputStream(file)) { return readUtf8(in, limit); }
    }
    public static String readUtf8(InputStream in, int limit) throws IOException {
        if (limit <= 0) throw new IOException("Invalid limit");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n; long total = 0;
        while ((n = in.read(buf)) != -1) {
            if (n == 0) continue;
            total += n; if (total > limit) throw new IOException("JSON file exceeds limit");
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
    public static void writeUtf8Atomic(File file, String text) throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) throw new IOException("Missing directory");
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_JSON_BYTES) throw new IOException("JSON file exceeds limit");
        File tmp = File.createTempFile(file.getName()+".", ".tmp", parent);
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(bytes); out.getFD().sync(); }
            try { Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { throw new IOException("Atomic replacement unsupported", e); }
        } finally { if (tmp.exists()) tmp.delete(); }
    }
    public static boolean isAutomaticBackup(String name) {
        return name != null && name.startsWith("TGAutoSign-backup-") && name.endsWith(".json");
    }
    public static boolean validDay(String day) {
        if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}")) return false;
        try { return LocalDate.parse(day).toString().equals(day); } catch (RuntimeException e) { return false; }
    }
    public static String recentDays(Collection<String> days, int keep) {
        if (keep <= 0) return "";
        TreeSet<String> sorted = new TreeSet<String>();
        if (days != null) for (String day : days) if (validDay(day)) sorted.add(day);
        while (sorted.size() > keep) sorted.pollFirst();
        return String.join(",", sorted);
    }
}
