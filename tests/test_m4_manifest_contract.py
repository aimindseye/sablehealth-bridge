"""Negative regression tests for M4's permission and IPC boundary."""
import copy
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET
from tools.m4_manifest_contract import (
    M4_PERMISSIONS, NS, SUMMARY_PERMISSION, WRITE_SUMMARY_PERMISSION, validate,
)

ROOT = Path(__file__).resolve().parents[1]


class M4ManifestTests(unittest.TestCase):
    def setUp(self):
        self.root = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
        self.app = self.root.find('application')

    def test_exact(self):
        validate(self.root)

    def test_permission_removal_duplicate_and_attributes(self):
        for name in M4_PERMISSIONS:
            for mutation in ('missing', 'duplicate', 'extra_attribute'):
                root = copy.deepcopy(self.root)
                node = next(item for item in root.findall('uses-permission') if item.get(NS + 'name') == name)
                if mutation == 'missing':
                    root.remove(node)
                elif mutation == 'duplicate':
                    root.append(copy.deepcopy(node))
                else:
                    node.set(NS + 'maxSdkVersion', '30')
                with self.subTest(name=name, mutation=mutation), self.assertRaises(ValueError):
                    validate(root)

    def test_signature_downgrade(self):
        for name in (SUMMARY_PERMISSION, WRITE_SUMMARY_PERMISSION):
            root = copy.deepcopy(self.root)
            node = next(item for item in root.findall('permission') if item.get(NS + 'name') == name)
            node.set(NS + 'protectionLevel', 'normal')
            with self.subTest(name=name), self.assertRaises(ValueError):
                validate(root)

    def test_extra_custom_permission(self):
        ET.SubElement(self.root, 'permission', {NS + 'name': 'unexpected'})
        with self.assertRaises(ValueError):
            validate(self.root)

    def test_alternate_permission(self):
        ET.SubElement(self.root, 'uses-permission-sdk-23', {NS + 'name': 'unexpected'})
        with self.assertRaises(ValueError):
            validate(self.root)

    def test_cloud_activity_export_and_filter(self):
        for mutation in ('exported', 'intent-filter', 'alias'):
            root = copy.deepcopy(self.root)
            app = root.find('application')
            node = next(item for item in app.findall('activity') if item.get(NS + 'name') == '.M4CloudActivity')
            if mutation == 'exported':
                node.set(NS + 'exported', 'true')
            elif mutation == 'intent-filter':
                ET.SubElement(node, 'intent-filter')
            else:
                ET.SubElement(app, 'activity-alias', {NS + 'targetActivity': '.M4CloudActivity'})
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                validate(root)

    def test_provider_permission_and_uri_grants(self):
        for attr, value in [('permission', 'other'), ('grantUriPermissions', 'true'),
                            ('authorities', 'other'), ('exported', 'false'), ('readPermission', 'other'),
                            ('writePermission', 'other')]:
            root = copy.deepcopy(self.root)
            root.find('application/provider').set(NS + attr, value)
            with self.subTest(attr=attr), self.assertRaises(ValueError):
                validate(root)

    def test_provider_permissions_must_be_separate_and_unrequested(self):
        for attr in ('readPermission', 'writePermission'):
            root = copy.deepcopy(self.root)
            del root.find('application/provider').attrib[NS + attr]
            with self.subTest(attr=attr), self.assertRaises(ValueError):
                validate(root)
        root = copy.deepcopy(self.root)
        root.find('application/provider').set(NS + 'writePermission', SUMMARY_PERMISSION)
        with self.assertRaises(ValueError):
            validate(root)
        for name in (SUMMARY_PERMISSION, WRITE_SUMMARY_PERMISSION):
            root = copy.deepcopy(self.root)
            ET.SubElement(root, 'uses-permission', {NS + 'name': name})
            with self.subTest(name=name), self.assertRaises(ValueError):
                validate(root)

    def test_provider_path_permission_and_additional_provider(self):
        for mutation in ('path-permission', 'grant-uri-permission', 'extra'):
            root = copy.deepcopy(self.root)
            app = root.find('application')
            if mutation == 'extra':
                ET.SubElement(app, 'provider')
            else:
                ET.SubElement(app.find('provider'), mutation)
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                validate(root)
