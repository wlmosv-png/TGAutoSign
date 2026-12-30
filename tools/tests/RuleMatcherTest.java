package io.github.wlmosv_png.tgautosign;
import java.util.*;
import java.util.regex.Pattern;
public final class RuleMatcherTest {
    static int n;static void check(boolean v,String s){n++;if(!v)throw new AssertionError(s);}
    static String old(String source,String hay){
        if(source==null||hay==null||hay.isEmpty())return null;
        String low=hay.toLowerCase(Locale.US);
        for(String raw:source.split("\\r?\\n")){
            String r=raw.trim();if(r.isEmpty()||r.startsWith("#"))continue;
            if(r.length()>2&&r.startsWith("/")&&r.endsWith("/")){
                try{if(Pattern.compile(r.substring(1,r.length()-1),Pattern.CASE_INSENSITIVE).matcher(hay).find())return r;}catch(RuntimeException ignored){}
            }else if(low.contains(r.toLowerCase(Locale.US)))return r;
        }return null;
    }
    public static void main(String[]args)throws Exception{
        RuleMatcher m=new RuleMatcher();
        String[] configs={null,"","# comment\n /check.?in/ \n领取\nABC","a,b\n/[bad/\nok","/Foo/\r\n领取","//\n/#notcomment/","^not regex$\n每日"};
        String[] samples={null,"","CHECKIN","Check-in","领取成功","a,b","ABCDEF","foo","#notcomment","//","xx每日xx","ok","普通会话"};
        for(String config:configs)for(String sample:samples)check(Objects.equals(old(config,sample),m.firstHit(config,sample)),"preserve matching semantics");
        m.firstHit("/checkin/","checkin");int count=m.compilationCount();for(int i=0;i<1000;i++)m.firstHit("/checkin/","other");
        check(m.compilationCount()==count,"same source compiles once");
        m.firstHit("new","new");check(m.compilationCount()==count+1,"edited source invalidates cache");
        List<RuleMatcher.Problem> errors=m.problems("# comment\nvalid\n/[bad/\n/ok/");
        check(errors.size()==1&&errors.get(0).line==3,"bad regex exact line");
        check(errors.get(0).rule.equals("/[bad/")&&!errors.get(0).detail.isEmpty(),"diagnostic carries rule");
        try{errors.clear();throw new AssertionError("mutable problems");}catch(UnsupportedOperationException expected){n++;}
        check(m.firstHit("/[bad/\nok","ok").equals("ok"),"legacy invalid line does not hide valid rule");
        check(m.ruleCount("# x\none,two\n/three/\n\n")==2,"comma is not line delimiter");
        RuleMatcher force=new RuleMatcher();force.firstHit("other","other");check(m.firstHit("ok","ok").equals("ok"),"instances do not share cached rule set");
        final Throwable[] failures={null};Thread[] threads=new Thread[6];
        for(int t=0;t<threads.length;t++){final int id=t;threads[t]=new Thread(()->{try{for(int i=0;i<300;i++)if(!("rule"+id).equals(m.firstHit("rule"+id,"rule"+id)))throw new AssertionError("mixed snapshots");}catch(Throwable e){synchronized(failures){failures[0]=e;}}});threads[t].start();}
        for(Thread t:threads)t.join();check(failures[0]==null,"concurrent source switches use coherent snapshots");
        System.out.println("RuleMatcherTest PASS "+n);
    }
}
