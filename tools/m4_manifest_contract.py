"""Strict M4 manifest boundary; no wildcard permission or provider exceptions."""
import xml.etree.ElementTree as ET

NS = '{http://schemas.android.com/apk/res/android}'
SUMMARY_PERMISSION = 'io.github.aimindseye.sablehealthbridge.permission.READ_CLOUD_SUMMARY'
WRITE_SUMMARY_PERMISSION = 'io.github.aimindseye.sablehealthbridge.permission.WRITE_CLOUD_SUMMARY'
CLOUD_ACTIVITY = '.M4CloudActivity'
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
    permissions = manifest.findall('permission')
    expected_permissions = {SUMMARY_PERMISSION, WRITE_SUMMARY_PERMISSION}
    require(len(permissions) == len(expected_permissions), 'Unexpected custom permission declarations')
    require({node.get(NS + 'name') for node in permissions} == expected_permissions,
            'Unexpected custom permission names')
    for permission in permissions:
        require(permission.attrib == {NS + 'name': permission.get(NS + 'name'),
                                      NS + 'protectionLevel': 'signature'}
                and len(permission) == 0, 'Summary permissions must be signature-only')
    require(all(node.get(NS + 'name') not in expected_permissions for node in manifest.findall('uses-permission')),
            'Bridge must not request either provider permission')
    for name in M4_PERMISSIONS:
        rows = [node for node in manifest.findall('uses-permission') if node.get(NS + 'name') == name]
        require(len(rows) == 1 and rows[0].attrib == {NS + 'name': name} and len(rows[0]) == 0,
                'Invalid M4 permission declaration')
    require(not manifest.findall('uses-permission-sdk-23') and not manifest.findall('uses-permission-sdk-m'),
            'Alternate permission declaration not authorized')
    app = manifest.find('application')
    require(app is not None, 'Missing application')
    activities = [node for node in app.findall('activity') if node.get(NS + 'name') == CLOUD_ACTIVITY]
    require(len(activities) == 1 and activities[0].attrib == {
        NS + 'name': CLOUD_ACTIVITY, NS + 'exported': 'false'
    } and len(activities[0]) == 0, 'Cloud activity must not be exported or have intent filters')
    require(all(node.get(NS + 'targetActivity') != CLOUD_ACTIVITY for node in app.findall('activity-alias')),
            'Cloud activity alias not authorized')
    providers = app.findall('provider')
    require(len(providers) == 1 and providers[0].attrib == {
        NS + 'name': '.M4SummaryProvider', NS + 'authorities': SUMMARY_AUTHORITY,
        NS + 'exported': 'true', NS + 'grantUriPermissions': 'false',
        NS + 'readPermission': SUMMARY_PERMISSION, NS + 'writePermission': WRITE_SUMMARY_PERMISSION,
    } and len(providers[0]) == 0, 'Summary provider contract changed')
