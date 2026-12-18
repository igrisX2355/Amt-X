"""Host-independent tests of staging; these do not execute Windows tools."""
import hashlib
import importlib.util
import io
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location('portable_package', Path(__file__).with_name('package.py'))
packager = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(packager)


class StagingComplete(Exception):
    pass


class PackageStagingTest(unittest.TestCase):
    def test_metrics_reads_large_payload_in_bounded_chunks(self):
        class BoundedStream(io.BytesIO):
            def read(self, size=-1):
                if not 0 < size <= 1024 * 1024:
                    raise AssertionError('Payload must be read in bounded chunks')
                return super().read(size)

        for payload in (b'', b'x', bytes(range(256)) * 12289):
            with self.subTest(length=len(payload)):
                path = SimpleNamespace(open=lambda mode: BoundedStream(payload))
                size, digest = packager.file_metrics(path)
                self.assertEqual(len(payload), size)
                self.assertEqual(hashlib.sha256(payload).hexdigest(), digest)

    def test_manifest_describes_staged_bytes_if_source_changes_after_copy(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            image = root / 'app'
            image.mkdir()
            (image / 'runtime').mkdir()
            source = image / 'Amt-X.exe'
            original = b'staged executable'
            source.write_bytes(original)
            real_copy = packager.shutil.copyfile

            def copy_then_change(src, dst):
                result = real_copy(src, dst)
                if src == source:
                    source.write_bytes(b'changed after staging; different length')
                return result

            def stop_at_cabinet(*args, **kwargs):
                raise StagingComplete()

            with patch.object(packager, 'os', SimpleNamespace(name='nt')), \
                    patch.object(packager.shutil, 'copyfile', side_effect=copy_then_change), \
                    patch.object(packager.subprocess, 'run', side_effect=stop_at_cabinet):
                with self.assertRaises(StagingComplete):
                    packager.package(image, root / 'out.exe', root / 'work', root / 'icon.ico')
            work = next((root / 'work').glob('portable-*'))
            self.assertEqual(original, (work / 'input' / '000000').read_bytes())
            manifest = (work / 'manifest.h').read_text()
            self.assertIn(hashlib.sha256(original).hexdigest(), manifest)
            self.assertIn(str(len(original)) + 'ULL', manifest)


if __name__ == '__main__':
    unittest.main()
