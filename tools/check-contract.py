#!/usr/bin/env python3
"""Static intent and permission guard. Merged release manifest still requires review."""
from pathlib import Path
import xml.etree.ElementTree as ET
import sys
import re

# Also support runpy.run_path() from the repository test suite.
sys.path.insert(0, str(Path(__file__).resolve().parent))
from m4_manifest_contract import M4_PERMISSIONS, validate as validate_m4_manifest

root = Path(__file__).resolve().parent.parent
manifest = ET.parse(root / 'app/src/main/AndroidManifest.xml').getroot()
ns = '{http://schemas.android.com/apk/res/android}'
expected = {'android.permission.INTERNET', 'android.permission.health.READ_SLEEP',
            'android.permission.health.WRITE_SLEEP', 'android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND'}
# M3.4A: only foreground BLE scanning and connecting; no location permission.
expected.update({'android.permission.BLUETOOTH_SCAN', 'android.permission.BLUETOOTH_CONNECT'})
# Explicit, separately consented native ring import. No additional Google scope.
expected.update({'android.permission.health.READ_STEPS', 'android.permission.health.WRITE_STEPS',
                 'android.permission.health.READ_HEART_RATE', 'android.permission.health.WRITE_HEART_RATE'})
# M4: exact, separately consented SpO2/active energy permissions and signed summary IPC.
expected.update(M4_PERMISSIONS)
validate_m4_manifest(manifest)
actual = [node.attrib[ns + 'name'] for node in manifest.findall('uses-permission')]
assert set(actual) == expected and len(actual) == len(expected)
scan = [node for node in manifest.findall('uses-permission')
        if node.get(ns + 'name') == 'android.permission.BLUETOOTH_SCAN']
assert len(scan) == 1 and scan[0].attrib == {
    ns + 'name': 'android.permission.BLUETOOTH_SCAN',
    ns + 'usesPermissionFlags': 'neverForLocation',
}
connect = [node for node in manifest.findall('uses-permission')
           if node.get(ns + 'name') == 'android.permission.BLUETOOTH_CONNECT']
assert len(connect) == 1 and connect[0].attrib == {ns + 'name': 'android.permission.BLUETOOTH_CONNECT'}
features = [node for node in manifest.findall('uses-feature')
            if node.get(ns + 'name') == 'android.hardware.bluetooth_le']
assert len(features) == 1 and features[0].get(ns + 'required') == 'false'
application = manifest.find('application')
ring = [node for node in application.findall('activity')
        if node.get(ns + 'name') == '.RingProbeActivity']
assert len(ring) == 1 and ring[0].get(ns + 'exported') == 'false'
assert ring[0].find('intent-filter') is None
history = [node for node in application.findall('activity')
           if node.get(ns + 'name') == '.RingHistoryActivity']
assert len(history) == 1 and history[0].attrib == {ns + 'name': '.RingHistoryActivity', ns + 'exported': 'false'}
assert history[0].find('intent-filter') is None
assert application.attrib[ns + 'allowBackup'] == 'false'
assert application.attrib[ns + 'usesCleartextTraffic'] == 'false'
assert application.find('service') is None and application.find('receiver') is None
source = root / 'app/src/main/java/io/github/aimindseye/sablehealthbridge'
ring_source = (source / 'RingProbeActivity.kt').read_text()
for forbidden in ('writeCharacteristic(', 'writeDescriptor(', 'createBond(',
                  'insertRecords(', 'updateRecords(', 'deleteRecords(', 'setCharacteristicNotification('):
    assert forbidden not in ring_source, f'Unexpected ring probe operation: {forbidden}'
transport = (source / 'AndroidRingPort.kt').read_text()
assert 'require(allowedRingCommand(request))' in transport
assert 'request.contentEquals(ringBigRequest(it))' in transport
assert 'gatt.writeCharacteristic(tx, request, kind)' in transport
assert 'gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)' in transport
for forbidden in ('createBond(', 'setTime(', 'insertRecords(', 'deleteRecords(', 'updateRecords('):
    assert forbidden not in transport
ring_import = (source / 'RingHistoryImport.kt').read_text()
# R99: consent/time/record-aware conflict gate; legacy/manual path remains all-writer conservative.
assert 'canImportRingDay(preview, approval.now, store.conflicts(preview.day, records), approval.confirmed)' in ring_import
assert '): Boolean = overlaps(day)' in ring_import
assert 'cutover?.let { !R99CutoverReview(client, it).permits(day, records, false) } ?: overlaps(day)' in ring_import
assert 'cutover?.let { return R99CutoverReview(client, it).permits(day, records, true) }' in ring_import
assert 'ringMigrationAssessment(audit) == RingMigrationAssessment.EXACT_BRIDGE_RECORDS_PRESENT' in ring_import
assert 'ringImportLock.withLock' in ring_import
assert ring_import.index('val records = ringRecords(preview, registration)') < ring_import.index('canImportRingDay(preview, approval.now')
assert ring_import.index('store.insert(records)') < ring_import.index('check(store.verifyIndependent(preview.day, records) && store.granted())')
assert 'verifyRingRecordValues(expected, actual)' in ring_import
assert 'ids.distinct().size == ids.size' in ring_import
# Prospective worker, durable reservation and exact readback use the same reviewed store.
r99_worker = (source / 'M8RingWorker.kt').read_text()
assert 'AndroidRingHistoryStore(context, consent.cutover)' in r99_worker
assert r99_worker.index('consent.cutover?.allows(day.start, day.zone) == false') < r99_worker.index('ports.read(registration, day, now)')
assert 'store.conflicts(day, ringRecords(result.day, consent.registration))' in r99_worker
assert 'state.attempted(dayId)' in r99_worker
assert r99_worker.index('importRingDay(store, result.day, consent.registration') < r99_worker.index('state.reserve(consent, dayId)') < r99_worker.index('state.confirm(dayId)')
assert 'state.current() == consent' in r99_worker
r99_review = (source / 'R99CutoverReview.kt').read_text()
assert 'if (!cutover.allows(day.start, day.zone) || expected.isEmpty()) return false' in r99_review
assert 'withTimeoutOrNull(minOf(timeout, R99_TIMEOUT))' in r99_review
assert r99_review.count('check(hc.permissionController.getGrantedPermissions().containsAll(RING_HISTORY_PERMISSIONS))') == 2
assert 'day.start.minus(Duration.ofDays(R99_LOOKBACK)), day.end.plus(Duration.ofDays(1))' in r99_review
assert 'val steps = read(hc, day, StepsRecord::class)' in r99_review and 'val pulse = read(hc, day, HeartRateRecord::class)' in r99_review
assert 'check(page.records.size <= R99_PAGE_SIZE)' in r99_review
assert 'check(next.isNotBlank() && seen.add(next))' in r99_review
assert 'error("Incomplete cutover review")' in r99_review
assert 'countBridgeExpectedRecords(expected, owned)' in r99_review
assert 'if (!r99OwnedMatches(expected.size, owned.size, exact, after)) return false' in r99_review
assert 'r99Independent(cutover, r99Source(record.metadata)) && expected.none { r99SameShape(it, record) }' in r99_review
assert 'metadata.recordingMethod == Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED' in r99_review
r99_core = (root / 'core/src/main/kotlin/io/github/aimindseye/sablehealthbridge/core/R99Cutover.kt').read_text()
assert 'selectedZone.id == zone && start >= firstStart' in r99_core
assert re.search(r'now\s*\.atZone\(zone\)\s*\.toLocalDate\(\)\s*\.plusDays\(1\)\s*\.atStartOfDay\(zone\)\s*\.toInstant\(\)', r99_core)
assert 'if (!source.deviceRecorded) return false' in r99_core
assert 'cutover.samsung && source.kind == R99DeviceKind.WATCH && brand in samsungBrands && model in samsungModels' in r99_core
assert 'cutover.fitbit && source.kind == R99DeviceKind.BAND && brand in fitbitBrands && model == "fitbit air"' in r99_core
assert 'expected > 0 && if (after) owned == expected && exact == expected else owned == 0 && exact == 0' in r99_core
for r99_source in (r99_worker, r99_review):
    assert all(token not in r99_source for token in ('insertRecords(', 'deleteRecords(', 'updateRecords('))
assert 'RingImportApproval(confirmed, now)' in ring_import
assert ring_import.index('check(store.granted())') < ring_import.index('canImportRingDay(preview, approval.now')
assert ring_import.index('canImportRingDay(preview, approval.now') < ring_import.index('beforeInsert()')
assert ring_import.index('beforeInsert()') < ring_import.index('store.insert(records)')
assert 'client.insertRecords(records).recordIdsList' in ring_import
assert 'deleteRecords(' not in ring_import and 'updateRecords(' not in ring_import
api = (source / 'SleepApi.kt').read_text()
assert 'requestMethod = "GET"' in api and 'instanceFollowRedirects = false' in api
assert 'https://health.googleapis.com/v4/users/me/dataTypes/sleep/dataPoints:reconcile' in api
activity = (source / 'BridgeController.kt').read_text()
assert 'if (fresh != candidate.session)' in activity
writer = (source / 'ConnectSleep.kt').read_text()
assert 'confirmedDecision(preview, fresh)' in writer
assert 'store.delete(requireNotNull(fresh.ownId))' in writer
assert 'deleteRecords(SleepSessionRecord::class, listOf(id), emptyList())' in writer
assert 'deleteRecords(' in writer and 'insertRecords(' in writer
probe = (source / 'BackgroundProbeWorker.kt').read_text()
assert 'ConnectSleep(applicationContext).inspect(session)' in probe
for name in ('BackgroundProbeWorker.kt', 'BackgroundProbeActivity.kt', 'AndroidProbePlatform.kt', 'ProbePolicy.kt'):
    text = (source / name).read_text()
    assert '.apply(' not in text and 'insertRecords(' not in text and 'deleteRecords(' not in text
assert 'hasResolution()' in probe and 'pendingIntent' not in probe
assert 'setInitialDelay(' in (source / 'BackgroundProbeActivity.kt').read_text()
auto = (source / 'AutomaticSyncWorker.kt').read_text()
engine = (source / 'AutomaticSyncEngine.kt').read_text()
scheduler = (source / 'SyncScheduler.kt').read_text()
journal = (source / 'SyncJournal.kt').read_text()
assert 'insertAutomatically(session, decision)' in auto
assert 'reserveAutomaticSleep(settings, ledger, consent, session)' in auto
assert 'ledger.reserve(session)' in auto and 'guard(consent)' in auto
reserve = auto.split('internal fun reserveAutomaticSleep(', 1)[1]
assert 'synchronized(settingsLock)' in reserve
assert reserve.index('if (!settings.isCurrent(consent)) throw SyncHalt(SyncStatus.PAUSED)') < reserve.index('ledger.reserve(session)')
assert auto.index('guard(consent)', auto.index('health.insertAutomatically(session, decision)')) < auto.index('reserveAutomaticSleep(settings, ledger, consent, session)')
assert 'silentAccess(ports.authorize())' in engine and 'consent.binding' in engine
assert 'enqueueUniquePeriodicWork' in scheduler and 'enqueueUniqueWork' in scheduler
assert 'SYNC_GENERATION to consent.generation' in scheduler
assert 'UNRESOLVED_ATTEMPT' in journal and 'editor.commit()' in journal
for text in (auto, engine, scheduler):
    assert 'deleteRecords(' not in text and 'pendingIntent' not in text
assert 'fresh.action != Action.INSERT' in writer
bound = (source / 'BoundPreview.kt').read_text()
assert 'silentAccess(authorize())' in bound and 'consent.binding' in bound
assert bound.count('requireCurrentPreviewConsent(settings, consent)') == 3
assert 'screen.boundReadOnly' in activity
assert all(token not in bound for token in ('pendingIntent', '.apply(', 'insertRecords(', 'deleteRecords('))
print('RESULT=PASS_SBR2A_SOURCE_CONTRACT')
