package io.github.wlmosv_png.tgautosign;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class DataFilesTest {
    static int n; static void ok(boolean v,String s){n++;if(!v)throw new AssertionError(s);}
    public static void main(String[] a)throws Exception{
        byte[] bytes="中文 abc 123".getBytes("UTF-8");
        InputStream fragmented=new ByteArrayInputStream(bytes){public synchronized int read(byte[] b,int o,int len){return super.read(b,o,Math.min(1,len));}};
        ok("中文 abc 123".equals(DataFiles.readUtf8(fragmented,bytes.length)),"short reads fully consumed");
        try{DataFiles.readUtf8(new ByteArrayInputStream(bytes),bytes.length-1);throw new AssertionError("not bounded");}catch(IOException expected){n++;}
        File dir=Files.createTempDirectory("tgas-files-").toFile(),target=new File(dir,"merged.json");
        DataFiles.writeUtf8Atomic(target,"old");DataFiles.writeUtf8Atomic(target,"new 中文");
        ok(DataFiles.readUtf8(target,100).equals("new 中文"),"atomic replacement");
        try{DataFiles.readUtf8(target,2);throw new AssertionError("length not bounded");}catch(IOException expected){n++;}
        ok(dir.list().length==1,"no temp debris");
        ok(DataFiles.validDay("2024-02-29")&&!DataFiles.validDay("2025-02-29")&&!DataFiles.validDay("2025-2-01"),"strict dates");
        List<String> days=new ArrayList<String>();for(int i=0;i<240;i++)days.add(java.time.LocalDate.of(2026,1,1).plusDays(i).toString());
        Collections.shuffle(days,new Random(1));String result=DataFiles.recentDays(days,180);
        ok(result.split(",").length==180,"exact retention cap");
        ok(result.startsWith("2026-03-02")&&result.endsWith("2026-08-28"),"latest dates not hash order");
        days.add("junk");days.add("2026-02-30");ok(DataFiles.recentDays(days,180).equals(result),"reject invalid dates");
        ok(!AccountKey.peer(0,123).equals(AccountKey.peer(3,123)),"same peer different account");
        ok(!AccountKey.entry(0,"123_cb1").equals(AccountKey.entry(3,"123_cb1")),"same task different account");
        ok(AccountKey.entryId(AccountKey.entry(3,"123_cb1")).equals("123_cb1"),"key roundtrip");
        ok(DataFiles.isAutomaticBackup("TGAutoSign-backup-1.7.7-time.json"),"actual auto backup selected");
        ok(!DataFiles.isAutomaticBackup("TGAutoSign-config-1.7.7-time.json"),"manual exports excluded from pruning");
        ok(!DataFiles.isAutomaticBackup("other.eta-backup.json"),"unrelated legacy files not deleted");
        ok(AccountKey.matches(new long[]{123,3},3,123),"own account event resumes waiting");
        ok(!AccountKey.matches(new long[]{123,3},0,123),"other account same peer cannot resume");
        ok(!AccountKey.matches(new long[]{124,3},3,123),"other peer cannot resume");
        ok(!AccountKey.matches(null,3,123)&&!AccountKey.matches(new long[]{123},3,123),"invalid waiting record rejected");
        java.util.Set<String> pending=new java.util.HashSet<String>(java.util.Arrays.asList("acc1_same", "acc10_same", "acc3_other", "acc1_second"));
        checkAccountCleanup(pending);
        System.out.println("DataFilesTest PASS "+n);
    }
    static void checkAccountCleanup(java.util.Set<String> pending) throws Exception {
        java.lang.reflect.Method clear=AccountKey.class.getMethod("clearPendingForAccount",java.util.Set.class,int.class);
        int removed=((Number)clear.invoke(null,pending,1)).intValue();
        ok(removed==2,"account clear removes only its pending entries");
        ok(pending.contains("acc10_same")&&pending.contains("acc3_other"),"account clear preserves other in-flight guards");
        ok(((Number)clear.invoke(null,pending,1)).intValue()==0,"account clear idempotent");
        ok(((Number)clear.invoke(null,pending,-1)).intValue()==0&&pending.size()==2,"unknown account cannot clear");
    }
}
