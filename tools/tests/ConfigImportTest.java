package io.github.wlmosv_png.tgautosign;
import io.github.wlmosv_png.tgautosign.update.ConfigImport;
import android.content.SharedPreferences;
import java.lang.reflect.*;
import java.util.*;

/** Test the production parser and transaction, including a commit that fails after editing memory. */
public final class ConfigImportTest {
    static int n;
    static void ok(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
    static final String[] NAMES={"a","b"};
    static final ConfigImport.Keys FILTER=k->k.startsWith("acc");
    static final class Memory {
        final Map<String,Object> map=new HashMap<String,Object>(); int edits,commits; boolean failNext;
        final SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(ConfigImportTest.class.getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)->{
            String method=m.getName();
            if(method.equals("getAll"))return new HashMap<String,Object>(map);
            if(method.equals("edit")){
                edits++;Map<String,Object> puts=new HashMap<String,Object>();Set<String> removals=new HashSet<String>();boolean[] clear={false};
                return Proxy.newProxyInstance(ConfigImportTest.class.getClassLoader(),new Class[]{SharedPreferences.Editor.class},(ep,em,ea)->{
                    String op=em.getName();
                    if(op.equals("clear")){clear[0]=true;return ep;}
                    if(op.equals("remove")){removals.add((String)ea[0]);return ep;}
                    if(op.startsWith("put")){puts.put((String)ea[0],ea[1]);return ep;}
                    if(op.equals("commit")||op.equals("apply")){
                        commits++;if(clear[0])map.clear();for(String k:removals)map.remove(k);map.putAll(puts);
                        boolean success=!failNext;failNext=false;return op.equals("commit")?success:null;
                    }return null;
                });
            }return null;
        });
    }
    static String wrap(String prefs){return "{\"format\":1,\"module\":\"test\",\"prefs\":"+prefs+"}";}
    static ConfigImport.Plan parse(String t)throws Exception{return ConfigImport.parse(t,NAMES,1,"test",FILTER);}
    static void invalid(String t,Memory a,Memory b)throws Exception{
        Map<String,Object> oldA=new HashMap<String,Object>(a.map),oldB=new HashMap<String,Object>(b.map);
        int edits=a.edits+b.edits;
        try{ConfigImport.apply(parse(t),name->name.equals("a")?a.prefs:b.prefs,FILTER,true);throw new AssertionError("accepted invalid input");}
        catch(AssertionError e){throw e;}catch(Exception expected){}
        ok(a.map.equals(oldA)&&b.map.equals(oldB),"invalid import preserves data");ok(edits==a.edits+b.edits,"invalid input never edits");
    }
    public static void main(String[] args)throws Exception{
        Memory a=new Memory(),b=new Memory();a.map.put("acc_old","old");a.map.put("jmb_theme","dark");b.map.put("acc_other","keep");
        for(String s:new String[]{"{",wrap("{}"),"{\"format\":99,\"prefs\":{}}",wrap("{\"a\":{\"acc_x\":{\"t\":\"i\",\"v\":\"oops\"}}}"),wrap("{\"a\":{\"acc_x\":{\"t\":\"l\",\"v\":1.5}}}"),wrap("{\"a\":{\"acc_x\":{\"t\":\"i\",\"v\":2147483648}}}"),wrap("{\"a\":{\"acc_x\":{\"t\":\"bad\",\"v\":1}}}"),wrap("{\"a\":{\"acc_x\":{\"t\":\"s\",\"v\":null}}}"),wrap("{\"a\":{\"acc_x\":{\"t\":\"b\",\"v\":\"false\"}}}"),wrap("{\"a\":null}"),wrap("{\"a\":{\"unrecognized\":{\"t\":\"s\",\"v\":\"x\"}}}")})invalid(s,a,b);
        String valid=wrap("{\"a\":{\"acc_new\":{\"t\":\"s\",\"v\":\"new\"},\"jmb_number\":{\"t\":\"i\",\"v\":3}}}");
        ConfigImport.apply(parse(valid),name->name.equals("a")?a.prefs:b.prefs,FILTER,true);
        ok(!a.map.containsKey("acc_old")&&"new".equals(a.map.get("acc_new")),"replace removes old entries");
        ok("dark".equals(a.map.get("jmb_theme")),"settings retained");ok(b.map.containsKey("acc_other"),"missing store not cleared");
        ConfigImport.apply(parse(wrap("{\"a\":{\"acc_extra\":{\"t\":\"b\",\"v\":true}}}")),name->a.prefs,FILTER,false);
        ok(a.map.containsKey("acc_new")&&Boolean.TRUE.equals(a.map.get("acc_extra")),"merge keeps current entries");
        Map<String,Object> oldA=new HashMap<String,Object>(a.map),oldB=new HashMap<String,Object>(b.map);
        b.failNext=true;
        try{ConfigImport.apply(parse(wrap("{\"a\":{\"acc_x\":{\"t\":\"s\",\"v\":\"x\"}},\"b\":{\"acc_y\":{\"t\":\"s\",\"v\":\"y\"}}}")),name->name.equals("a")?a.prefs:b.prefs,FILTER,true);throw new AssertionError("ignored failed commit");}
        catch(java.io.IOException expected){ok(expected.getMessage().contains("restored"),"failure explicitly reported");}
        ok(a.map.equals(oldA)&&b.map.equals(oldB),"failed second store rolls both back including memory changes");
        System.out.println("ConfigImportTest PASS "+n);
    }
}
