"""Strict M4 manifest boundary; no wildcard permission or provider exceptions."""
import xml.etree.ElementTree as ET

NS = '{http://schemas.android.com/apk/res/android}'
SUMMARY_PERMISSION = 'io.github.aimindseye.sablehealthbridge.permission.READ_CLOUD_SUMMARY'
SUMMARY_AUTHORITY = 'io.github.aimindseye.sablehealthbridge.cloudsummary'
M4_PERMISSIONS = frozenset('android.permission.health.' + name for name in (
    'READ_OXYGEN_SATURATION', 'WRITE_OXYGEN_SATURATION',
    'READ_ACTIVE_CALORIES_BURNED', 'WRITE_ACTIVE_CALORIES_BURNED',
))


def require(condition, message):
    if not condition:
        raise ValueError(message)


def validate(manifest: ET.Element):
    """Validate exact declarations, not just presence of intended attributes."""
    require(len(manifest.findall('permission')) == 1, 'Unexpected custom permission declarations')
    permission = manifest.find('permission')
    require(permission.attrib == {NS + 'name': SUMMARY_PERMISSION,
                                  NS + 'protectionLevel': 'signature'}
            and len(permission) == 0, 'Summary permission must be signature-only')
    for name in M4_PERMISSIONS:
        rows = [node for node in manifest.findall('uses-permission') if node.get(NS + 'name') == name]
        require(len(rows) == 1 and rows[0].attrib == {NS + 'name': name} and len(rows[0]) == 0,
                'Invalid M4 permission declaration')
    require(not manifest.findall('uses-permission-sdk-23') and not manifest.findall('uses-permission-sdk-m'),
            'Alternate permission declaration not authorized')
    app = manifest.find('application')
    require(app is not None, 'Missing application')
    activities = [node for node in app.findall('activity') if node.get(NS + 'name') == '.M4CloudActivity']
    require(len(activities) == 1 and activities[0].attrib == {
        NS + 'name': '.M4CloudActivity', NS + 'exported': 'false'
    } and len(activities[0]) == 0, 'Cloud activity must not be exported or have intent filters')
    require(all(node.get(NS + 'targetActivity') != '.M4CloudActivity' for node in app.findall('activity-alias')),
            'Cloud activity alias not authorized')
    providers = app.findall('provider')
    require(len(providers) == 1 and providers[0].attrib == {
        NS + 'name': '.M4SummaryProvider', NS + 'authorities': SUMMARY_AUTHORITY,
        NS + 'exported': 'true', NS + 'grantUriPermissions': 'false', NS + 'permission': SUMMARY_PERMISSION,
    } and len(providers[0]) == 0, 'Summary provider contract changed')
