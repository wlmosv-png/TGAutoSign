package io.github.wlmosv_png.tgautosign;
import java.util.*;

/** Runs production retry selection + gates. No network, Android or live messages. */
public final class AutoRetryIsolationTest {
    static int n;
    static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
    static SignLogic.SignGate gate(){return new SignLogic.SignGate();}
    public static void main(String[] args){
        long now=3600000L;
        ok(SignLogic.pendingAutoRetryDue(now-21*60000L,now,1,0,5),"A due");
        ok(!SignLogic.pendingAutoRetryDue(now-60000L,now,1,0,5),"B not due");
        ok(!SignLogic.pendingAutoRetryDue(0,now,1,0,5,1),"unknown legacy timestamp must not auto-unlock");
        ok(!SignLogic.pendingAutoRetryDue(now+1,now,1,0,5),"future timestamp");
        ok(!SignLogic.pendingAutoRetryDue(now-1200000,now,3,0,5),"send cap");
        ok(!SignLogic.pendingAutoRetryDue(now-1200000,now,1,5,5),"ignored today");
        ok(!SignLogic.pendingAutoRetryDue(now-1200000,now,0,0,5),"no known send must stay pending");
        ok(!SignLogic.pendingAutoRetryDue(now-1200000,now,1,-1,5),"invalid retry budget");
        long since=now-1200000;
        ok(SignLogic.retryEvidence(SignLogic.R_NO_REPLY,true,false,since,0,now),"qualified silence");
        ok(!SignLogic.retryEvidence(SignLogic.R_NO_REPLY,false,false,since,0,now),"missing evidence");
        ok(!SignLogic.retryEvidence(SignLogic.R_NO_REPLY,true,true,since,0,now),"late reply");
        for(int code:new int[]{-1,SignLogic.R_REPLIED_UNK,SignLogic.R_JUDGE_OFF,SignLogic.R_SIGNED,SignLogic.R_FAILED})
            ok(!SignLogic.retryEvidence(code,true,false,since,now,now),"not replayable: "+code);
        ok(SignLogic.retryEvidence(SignLogic.R_BTN_STALE,false,true,since,now-90000,now),"replacement panel");
        for(long at:new long[]{0,since,now-90001,now+1})
            ok(!SignLogic.retryEvidence(SignLogic.R_BTN_STALE,false,true,since,at,now),"invalid panel: "+at);
        ok(SignLogic.replyCandidate(0,12),"peer fallback when unquoted");
        ok(SignLogic.replyCandidate(12,12),"exact quote");
        ok(!SignLogic.replyCandidate(12,11),"different quote");
        ok(!SignLogic.replyCandidate(12,0),"missing outbound id");
        Set<String> ids=new HashSet<String>(Arrays.asList("A"));
        ok(SignLogic.batchTargetSelected("自动重试",ids,"A"),"selected A");
        ok(!SignLogic.batchTargetSelected("自动重试",ids,"B"),"must not fan out to B");
        ok(!SignLogic.batchTargetSelected("自动重试",null,"A"),"unscoped automatic retry fails closed");
        ok(!SignLogic.batchTargetSelected("自动重试",Collections.<String>emptySet(),"A"),"empty scope");
        ok(SignLogic.batchTargetSelected("立即签到",null,"B"),"manual unchanged");
        ok(!SignLogic.batchUsesManual(true,"自动重试"),"force cooldown bypass is NOT manual");
        ok(SignLogic.batchUsesManual(true,"立即签到"),"explicit manual preserved");
        ok(!SignLogic.batchUsesManual(false,"心跳"),"heartbeat automatic");
        SignLogic.SignGate b=gate();b.manual=SignLogic.batchUsesManual(true,"自动重试");b.skipSigned=true;b.pendingUnconfirmed=true;
        ok(SignLogic.decideSign(b)==SignLogic.SKIP_PENDING_CONFIRM,"pending B blocked at final gate");
        SignLogic.SignGate a=gate();a.manual=SignLogic.batchUsesManual(true,"自动重试");
        ok(SignLogic.decideSign(a)==SignLogic.SKIP_NONE,"eligible A can send");
        a.signedToday=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_ALREADY_SIGNED,"signed since queue");a.signedToday=false;
        a.inFlight=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_IN_FLIGHT,"in flight");a.inFlight=false;
        a.inBackoff=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_BACKOFF,"backoff");a.inBackoff=false;
        a.disabled=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_DISABLED,"frozen/excluded");a.disabled=false;
        a.accountDisabled=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_ACCOUNT_DISABLED,"disabled account");a.accountDisabled=false;
        a.retryExhausted=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_RETRY_EXHAUST,"retry cap gate");a.retryExhausted=false;
        a.sendAttemptsExhausted=true;ok(SignLogic.decideSign(a)==SignLogic.SKIP_SEND_ATTEMPTS_EXHAUST,"send cap gate");
        // All pending flags remain effective even if a caller forgets skipSigned.
        b.skipSigned=false;ok(SignLogic.decideSign(b)==SignLogic.SKIP_PENDING_CONFIRM,"not relying on skipSigned");
        ok(SignLogic.pendingAutoRetryDue(now-1200000,now,1,0,5),"exact 20 minute boundary");
        ok(!SignLogic.pendingAutoRetryDue(now-1199999,now,1,0,5),"one millisecond early");
        // 「忽略今天」日戳：只认今天；跨天/空/无日戳不生效（处理完待处理必须消失）
        ok(SignLogic.ignoredToday("2026-12-31","2026-12-31"),"ignored today");
        ok(!SignLogic.ignoredToday("2026-12-30","2026-12-31"),"ignored yesterday expired");
        ok(!SignLogic.ignoredToday("","2026-12-31"),"no stamp");
        ok(!SignLogic.ignoredToday(null,"2026-12-31"),"null stamp");
        System.out.println("AutoRetryIsolationTest PASS "+n);
    }
}
