#!/usr/bin/env python3
"""Fail-closed source wiring checks complement executed production JVM regression tests."""
from pathlib import Path
import sys, os
R=Path(os.environ.get('TGAS_AUDIT_ROOT',Path(__file__).resolve().parents[1]))
J=R/'app/src/main/java/io/github/wlmosv_png/tgautosign'
core=(J/'TGAutoSignCore.java').read_text();entry=(J/'TGAutoSignEntry.java').read_text()
store=(J/'SignStateStore.java').read_text();config=(J/'update/ConfigStore.java').read_text()
def section(s,a,b):
    return s[s.index(a):s.index(b,s.index(a))]
def checks(c,e,st,cf):
    sender=section(c,'    private void sendBatchOne(','    /** 队列式发送')
    sync=section(c,'    private void syncNow(final boolean force)','    /** 读取合并结果')
    importer=section(c,'    private void doImportNow(','    /** 排除管理')
    waiting=section(c,'    private void onPanelRefreshedForWaiting(','    /**\n     * 解析任意 peer')
    return {
      'result persistence uses account keys': '"result_" + id' not in st and 'Keys.result(prefix, id)' in st,
      'result date scoped': '"result_day_" + id' not in st and 'Keys.resultDay(prefix, id)' in st,
      'network hook passes instance': 'onSendRequest(chain.getArgs().toArray(), chain.getThisObject())' in e,
      'no destructive clear before import': 'clearAllConfig' not in importer,
      'parse before edit': 'ConfigImport.parse(' in cf and 'ConfigImport.apply(' in cf and cf.index('ConfigImport.parse(')<cf.index('ConfigImport.apply('),
      'panel cache scoped': 'panelLive.get(did)' not in c and 'panelLive.get(AccountKey.peer(account, did))' in c,
      'panel event account matched': 'AccountKey.matches(v, eventAccount, did)' in waiting,
      'continuation not manual': 'sendSign(target, hitAcc, false)' in waiting and 'fixedMinuteNotReached(accountPrefix(hitAcc), hitAcc' in waiting and 'sendSign(target, hitAcc, true)' not in waiting,
      'waiting records keyed by account': 'waitingPanel.put(AccountKey.entry(account, id)' in c,
      'network learns originating account': 'learnCallback(u, disp, d, h instanceof Number ? ((Number) h).longValue() : 0L, mid0, hookAccount)' in c,
      'actual batch cancellation check': 'task.cancelled() || task.finished()' in sender,
      'actual batch send claims permission': 'task.beginSend(idx)' in sender and sender.index('task.beginSend(idx)')<sender.index('invoke(cm, "sendRequest"'),
      'actual batch timeout connected': 'task.expire(idx)' in sender,
      'actual batch pacing connected': 'lastBatchEmitUptime + BatchSend.GAP_MIN_MS' in sender,
      'deleted batch target not resurrected': 'if (entry == null)' in sender,
      'sync file write stays off UI': 'mainHandler.post(new Runnable() { @Override public void run() { syncPush(); } })' not in sync and 'syncPush();' in sync and 'LOG_IO.execute(() -> {' in c and 'writeTextFile(new java.io.File(dir, "shared.json"), payload)' in c,
      'bounded atomic sync IO': 'DataFiles.readUtf8(f, DataFiles.MAX_JSON_BYTES)' in c and 'DataFiles.writeUtf8Atomic(f, content)' in c,
      'only automatic backups pruned': 'DataFiles.isAutomaticBackup(f.getName())' in c,
      'automatic backup path used': 'ConfigStore.exportBackup(appContext)' in c,
      'calendar sorted cap': 'DataFiles.recentDays(s, 180)' in c,
    }
results=checks(core,entry,store,config)
failed=[k for k,v in results.items() if not v]
if failed:
    print('\n'.join('FAIL '+x for x in failed));sys.exit(1)
mutants=[('sendSign(target, hitAcc, false)','sendSign(target, hitAcc, true)'),('AccountKey.matches(v, eventAccount, did)','true'),('task.beginSend(idx)','true'),('task.expire(idx)','false'),('DataFiles.isAutomaticBackup(f.getName())','true'),('DataFiles.recentDays(s, 180)','s.toString()'),('panelLive.get(AccountKey.peer(account, did))','panelLive.get(did)')]
for before,after in mutants:
    assert before in core,before
    assert not all(checks(core.replace(before,after),entry,store,config).values()),before
print('Audit wiring PASS: '+str(len(results))+' checks; '+str(len(mutants))+' rollback mutations rejected')
