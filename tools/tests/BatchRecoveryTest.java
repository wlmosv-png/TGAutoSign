package io.github.wlmosv_png.tgautosign;

import java.lang.reflect.Method;
import java.util.*;

/** Runs before/after fixes; missing policy APIs count as failures rather than skipped coverage. */
public final class BatchRecoveryTest {
    static int passed; static final List<String> failed=new ArrayList<String>();
    static void check(boolean v,String text){if(v)passed++;else failed.add(text);}
    static Object call(Class<?> owner,String name,Class<?>[] types,Object target,Object... args)throws Exception{
        return owner.getMethod(name,types).invoke(target,args);
    }
    public static void main(String[]args){
        try {
            long total=0;
            for(int i=0;i<200;i++) {
                long wait=((Number)call(BatchSend.class,"stepDelayFor",new Class[]{int.class},null,i)).longValue();
                check(i==0?wait==0:wait>=3000&&wait<5000,"bounded relative interval "+i);total+=wait;
            }
            check(total>=199*3000L&&total<199*5000L,"200 targets linear total, not 199+198+... steps");
            check(total/1000<=BatchSend.estimateSeconds(200)*2,"actual scheduling agrees with estimate range");
        }catch(Exception e){failed.add("relative delay API: "+e);}
        try{
            Method matches=BatchSend.class.getMethod("recipientStillMatches",long.class,long.class,boolean.class);
            check((Boolean)matches.invoke(null,123L,123L,false),"unchanged private target");
            check(!(Boolean)matches.invoke(null,123L,456L,false),"retargeted entry rejected");
            check(!(Boolean)matches.invoke(null,123L,123L,true),"entry changed into group rejected");
            check(!(Boolean)matches.invoke(null,0L,0L,false),"invalid peer rejected");
        }catch(Exception e){failed.add("recipient identity API: "+e);}
        try{
            BatchTask task=new BatchTask(123,"x",0);task.add("sent",1,"sent");task.add("pending",2,"pending");task.add("queued",3,"queued");
            task.markSent(0,7);check(task.beginSend(1),"in-flight created");
            call(BatchTask.class,"abandon",new Class[]{},task);
            check(task.finished()&&task.cancelled(),"stopped task settled");
            check(task.get(0).state==BatchSend.ST_SENT,"stop preserves proven sent result");
            check(task.get(1).state==BatchSend.ST_UNKNOWN,"stop does not claim in-flight request failed");
            check(task.get(2).state==BatchSend.ST_CANCELLED,"stop cancels unsent entries");
            check(!task.beginSend(2),"stopped task cannot emit");
            check((Boolean)call(BatchTask.class,"abandoned",new Class[]{},task),"abandoned observable");
            call(BatchTask.class,"abandon",new Class[]{},task);check(task.get(1).state==BatchSend.ST_UNKNOWN,"stop is idempotent");
            task.markSent(1,99);check(task.get(1).state==BatchSend.ST_UNKNOWN,"obsolete callback cannot resurrect abandoned task");
        }catch(Exception e){failed.add("task stop policy: "+e);}
        System.out.println("BatchRecoveryTest: passed="+passed+" failed="+failed.size());
        for(String f:failed)System.out.println("FAIL "+f);
        if(!failed.isEmpty())System.exit(1);
    }
}
