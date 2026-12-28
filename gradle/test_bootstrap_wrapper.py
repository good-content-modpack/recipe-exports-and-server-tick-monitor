import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


HERE = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location('bootstrap_wrapper', HERE / 'bootstrap-wrapper.py')
BOOT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(BOOT)
CANONICAL = (HERE / 'wrapper/gradle-wrapper.properties').read_bytes()


class BootstrapWrapperTest(unittest.TestCase):
    def test_both_pinned_distributions_with_lf_and_crlf(self):
        other = CANONICAL.replace(b'gradle-8.5', b'gradle-8.8').replace(
            BOOT.DISTRIBUTIONS['8.5'].encode(), BOOT.DISTRIBUTIONS['8.8'].encode())
        for version, raw in (('8.5', CANONICAL), ('8.8', other)):
            self.assertEqual(version, BOOT.wrapper_version(raw))
            self.assertEqual(version, BOOT.wrapper_version(raw.replace(b'\n', b'\r\n')))

    def test_ambiguous_or_overriding_settings_are_rejected_before_cache_access(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / 'gradle/wrapper/gradle-wrapper.properties'
            path.parent.mkdir(parents=True)
            for extra in (b'distributionUrl=https://example.invalid/override.zip\n',
                          b'distributionSha256Sum=' + b'0'*64 + b'\n',
                          b'distributionUrl https://example.invalid/override.zip\n',
                          b'distributionUrl:https://example.invalid/override.zip\n',
                          b'distribution\\Url=https://example.invalid/override.zip\n',
                          b'networkTimeout=10\\\n000\n'):
                with self.subTest(extra=extra):
                    path.write_bytes(CANONICAL + extra)
                    with patch.object(BOOT, 'digest', side_effect=AssertionError('cache reached')), \
                            patch.object(BOOT.urllib.request, 'urlopen', side_effect=AssertionError('network reached')):
                        for cached in (False, True):
                            jar = path.with_name('gradle-wrapper.jar')
                            if cached:
                                jar.write_bytes(b'fake-wrapper')
                            with self.assertRaisesRegex(RuntimeError, 'Duplicate|Noncanonical|canonical settings'):
                                BOOT.main(root)
                            if cached:
                                self.assertEqual(b'fake-wrapper', jar.read_bytes())
                                jar.unlink()
