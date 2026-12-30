#!/usr/bin/env python3
"""Production-wiring guard for automatic retry isolation. Baseline 176 must fail."""
import os,re,sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
from importlib.util import spec_from_file_location,module_from_spec
spec=spec_from_file_location('trigger_guard',Path(__file__).with_name('check-trigger-policy.py'))
m=module_from_spec(spec);spec.loader.exec_module(m)
p=Path(os.environ.get('TGAS_CORE',str(Path(__file__).resolve().parents[1]/'app/src/main/java/io/github/wlmosv_png/tgautosign/TGAutoSignCore.java')))
s=m.strip_comments(p.read_text())
def verify(s):
 checks={
  'IDs retained per account': 'autoRetryTargets.get(retryAcc)' in s and 'selected.add(id)' in s,
  'only committed release queues': 'nAuto > 0 && autoRetryCommitted' in s,
  'retry invocation includes selected IDs': 'trySignAllFor("自动重试", true, fAcc2, true, selectedIds)' in s,
  'target selector wired': 'SignLogic.batchTargetSelected(reason, retryIds, id)' in s,
  'automatic retry uses automatic gate': 'gate.manual = manualSend;' in s and 'SignLogic.batchUsesManual(force, reason)' in s,
  'no legacy midnight release': bool(re.search(r'pendingAutoRetryDue\(_pendAt,\s*System.currentTimeMillis\(\),\s*_att,\s*_retryToday,\s*RETRY_LIMIT\)',s)),
  'queued deletion reload': 'findEntryById(entryId(fm), batchCtx.account)' in s and 'if (current == null) return;' in s,
  'queued fixed time recheck': 'fixedMinuteNotReached(batchCtx.prefix, batchCtx.account, entryId(current), entryDid(current))' in s,
  'queued day guard': 'if (!batchDay.equals(todayStr())) return;' in s,
  'actual send not manual': 'sendSign(current, batchCtx, false)' in s,
  'slot revalidation': 'slotEntry = findEntryById(entryId(fEntry), fCtx.account)' in s and 'slotDay.equals(todayStr())' in s,
  'actual automatic backoff': '_gate.inBackoff = retryIsToday' in s and '_gate.retryExhausted = retryIsToday' in s,
  'automatic daily cap': 'if (!manualSend && dailyUsed(account) >= DAILY_CAP)' in s,
 }
 return [n for n,v in checks.items() if not v]
errors=verify(s)
if errors:
 for e in errors:print('FAIL:',e)
 sys.exit(1)
# Test that reverting each crucial production connection is detected.
mutations=[('gate.manual = manualSend;','gate.manual = force;'),
 ('trySignAllFor("自动重试", true, fAcc2, true, selectedIds)','trySignAllFor("自动重试", true, fAcc2, true)'),
 ('SignLogic.batchTargetSelected(reason, retryIds, id)','true'),
 ('sendSign(current, batchCtx, false)','sendSign(current, batchCtx, true)'),
 ('if (current == null) return;',''),
 ('if (!batchDay.equals(todayStr())) return;',''),
 ('nAuto > 0 && autoRetryCommitted','nAuto > 0')]
for before,after in mutations:
 assert before in s,before
 assert verify(s.replace(before,after)),before
print('Auto retry wiring PASS: 13 production checks; 7 reverting mutations rejected')
