package io.github.wlmosv_png.tgautosign.update;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.*;

/** Parse everything before editing anything. Roll back touched stores on a failed commit.
 * Multi-file process-crash atomicity is not claimed: Android prefs do not provide it.
 */
public final class ConfigImport {
    private ConfigImport() {}
    public interface Stores { SharedPreferences get(String name); }
    public interface Keys { boolean entry(String key); }
    public static final class Plan {
        private final Map<String,Map<String,Object>> writes;
        public final int keys, skipped;
        private Plan(Map<String,Map<String,Object>> writes,int keys,int skipped) {
            this.writes=writes; this.keys=keys; this.skipped=skipped;
        }
    }
    public static Plan parse(String text, String[] names, int maxFormat, String module, Keys filter) throws Exception {
        JSONObject root=new JSONObject(text);
        int fmt=root.optInt("format",0);
        if (fmt<=0 || fmt>maxFormat) throw new IllegalArgumentException("Unsupported format: "+fmt);
        String owner=root.optString("module",module);
        if (!module.equals(owner)) throw new IllegalArgumentException("Wrong module");
        JSONObject prefs=root.optJSONObject("prefs");
        if(prefs==null) throw new IllegalArgumentException("Missing prefs");
        Map<String,Map<String,Object>> writes=new LinkedHashMap<String,Map<String,Object>>();
        int count=0,skip=0;
        for(String name:names) {
            if (!prefs.has(name)) continue;
            JSONObject file=prefs.optJSONObject(name);
            if(file==null) throw new IllegalArgumentException("Invalid prefs store: "+name);
            Map<String,Object> values=new LinkedHashMap<String,Object>();
            Iterator<String> it=file.keys();
            while(it.hasNext()) {
                String key=it.next();
                if (!filter.entry(key) && !key.startsWith("jmb_")) {skip++;continue;}
                JSONObject cell=file.optJSONObject(key);
                if(cell==null || !cell.has("v") || cell.isNull("v")) throw new IllegalArgumentException("Invalid cell: "+key);
                String type=cell.optString("t",""); Object raw=cell.get("v"),value;
                if("s".equals(type) && raw instanceof String) value=raw;
                else if("b".equals(type) && raw instanceof Boolean) value=raw;
                else if(("i".equals(type)||"l".equals(type)) && raw instanceof Number) {
                    long l=new java.math.BigDecimal(raw.toString()).longValueExact();
                    if("i".equals(type)) {if(l<Integer.MIN_VALUE||l>Integer.MAX_VALUE) throw new IllegalArgumentException("Integer overflow: "+key);value=Integer.valueOf((int)l);}
                    else value=Long.valueOf(l);
                } else if("f".equals(type) && raw instanceof Number) {
                    float f=((Number)raw).floatValue();if(Float.isNaN(f)||Float.isInfinite(f)) throw new IllegalArgumentException("Invalid float");value=Float.valueOf(f);
                } else throw new IllegalArgumentException("Invalid type: "+key);
                values.put(key,value);count++;
            }
            if(!values.isEmpty()) writes.put(name,values);
        }
        if(count==0) throw new IllegalArgumentException("No supported keys");
        return new Plan(writes,count,skip);
    }
    private static void put(SharedPreferences.Editor ed,String key,Object v) {
        if(v instanceof String) ed.putString(key,(String)v);
        else if(v instanceof Integer) ed.putInt(key,(Integer)v);
        else if(v instanceof Long) ed.putLong(key,(Long)v);
        else if(v instanceof Boolean) ed.putBoolean(key,(Boolean)v);
        else if(v instanceof Float) ed.putFloat(key,(Float)v);
        else if(v instanceof Set) ed.putStringSet(key,new HashSet<String>((Set<String>)v));
        else throw new IllegalArgumentException("Unsupported preference value");
    }
    public static int apply(Plan plan, Stores stores, Keys filter, boolean replace) throws Exception {
        Map<String,Map<String,?>> before=new LinkedHashMap<String,Map<String,?>>();
        // Resolve every store and snapshot BEFORE the first edit.
        for(String name:plan.writes.keySet()) before.put(name,new HashMap<String,Object>(stores.get(name).getAll()));
        List<String> touched=new ArrayList<String>();
        try {
            for(Map.Entry<String,Map<String,Object>> file:plan.writes.entrySet()) {
                String name=file.getKey();SharedPreferences.Editor ed=stores.get(name).edit();
                if(replace) for(String key:before.get(name).keySet()) if(filter.entry(key)) ed.remove(key);
                for(Map.Entry<String,Object> v:file.getValue().entrySet()) put(ed,v.getKey(),v.getValue());
                touched.add(name);
                if(!ed.commit()) throw new java.io.IOException("Preference commit failed: "+name);
            }
        } catch(Exception failure) {
            boolean restored=true;
            for(String name:touched) try {
                SharedPreferences.Editor ed=stores.get(name).edit().clear();
                for(Map.Entry<String,?> v:before.get(name).entrySet()) put(ed,v.getKey(),v.getValue());
                if(!ed.commit()) restored=false;
            } catch(Exception e) {restored=false;}
            throw new java.io.IOException(restored?"Import failed; original configuration restored":"Import failed; rollback incomplete; restore backup",failure);
        }
        return touched.size();
    }
}
