"""Synthetic color scans and legacy configuration fingerprint compatibility."""

from dataclasses import asdict
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from cv_compass_worker.child import _process_page, process_page
from cv_compass_worker.config import Config
from cv_compass_worker.contracts import page

TEXT = 'Synthetic blue text with enough ordinary words for offline extraction.'


class OcrPreprocessConfigTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.values = dict(tesseract=str(self.root / 'tesseract'), models=str(self.root / 'models'))

    def test_parse_default_and_explicit_modes(self):
        self.assertEqual(Config.parse(self.values).ocr_preprocess, 'color')
        for mode in ('color', 'gray'):
            with self.subTest(mode=mode):
                self.assertEqual(
                    Config.parse(self.values | {'ocr_preprocess': mode}).ocr_preprocess, mode
                )

    def test_parse_rejects_invalid_values_and_types(self):
        invalid = ('', 'grey', 'RGB', 'Gray', ' gray', 'gray ', None, True, 1, 1.5, [], {}, b'gray')
        for value in invalid:
            with self.subTest(value=value), self.assertRaisesRegex(
                ValueError, '^INVALID_CONFIGURATION$'
            ):
                Config.parse(self.values | {'ocr_preprocess': value})

    def test_load_toml_default_valid_and_invalid_modes(self):
        target = self.root / 'pipeline.toml'
        base = ''.join(f'{key} = {json.dumps(value)}\n' for key, value in self.values.items())
        for literal, expected in ((None, 'color'), ('"color"', 'color'), ('"gray"', 'gray')):
            with self.subTest(literal=literal):
                target.write_text(
                    base + (f'ocr_preprocess = {literal}\n' if literal is not None else ''),
                    encoding='utf-8',
                )
                self.assertEqual(Config.load(target).ocr_preprocess, expected)
        for literal in ('"grey"', 'true', '1', '1.5', '[]', '{}'):
            with self.subTest(literal=literal), self.assertRaisesRegex(
                ValueError, '^INVALID_CONFIGURATION$'
            ):
                target.write_text(base + f'ocr_preprocess = {literal}\n', encoding='utf-8')
                Config.load(target)

    def test_color_fingerprint_matches_legacy_hash_and_gray_includes_mode(self):
        for overrides in ({}, {'render_dpi': 150, 'page_timeout': 30}):
            with self.subTest(overrides=overrides):
                values = self.values | overrides
                default = Config.parse(values)
                legacy = asdict(default)
                del legacy['ocr_preprocess']
                expected = hashlib.sha256(json.dumps(legacy, sort_keys=True).encode()).hexdigest()
                self.assertEqual(default.fingerprint(), expected)
                self.assertEqual(
                    Config.parse(values | {'ocr_preprocess': 'color'}).fingerprint(), expected
                )
                gray = Config.parse(values | {'ocr_preprocess': 'gray'})
                self.assertNotEqual(gray.fingerprint(), expected)
                self.assertEqual(
                    gray.fingerprint(),
                    hashlib.sha256(json.dumps(asdict(gray), sort_keys=True).encode()).hexdigest(),
                )


class OcrPreprocessPageTests(unittest.TestCase):
    def setUp(self):
        from PIL import Image, ImageDraw, ImageFont

        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = self.root / 'scan.pdf'
        self.values = dict(tesseract=str(self.root / 'tesseract'), models=str(self.root / 'models'))
        # Match fixtures.scan's image-only PDF path without requiring an external font.
        image = Image.new('RGB', (1240, 1754), 'white')
        try:
            draw = ImageDraw.Draw(image)
            draw.text((90, 80), TEXT, font=ImageFont.load_default(size=28), fill=(0, 0, 160))
            image.save(self.source, 'PDF', resolution=150)
        finally:
            image.close()

    def test_blue_scan_mode_before_rotation_and_recognition(self):
        from PIL import Image

        source_bytes = self.source.read_bytes()
        for explicit_mode in (None, 'color', 'gray'):
            expected = 'L' if explicit_mode == 'gray' else 'RGB'
            values = self.values | (
                {'ocr_preprocess': explicit_mode} if explicit_mode is not None else {}
            )
            cfg = Config.parse(values)
            for angle in (None, 0, 90, 180, 270):
                for wrapped in (False, True):
                    with self.subTest(mode=explicit_mode, angle=angle, wrapped=wrapped):
                        observed = []

                        def rotate(config, root, target):
                            with Image.open(target) as image:
                                observed.append(('rotation', image.mode, image.size))
                            return angle

                        def recognize(config, root, target):
                            with Image.open(target) as image:
                                observed.append(('recognize', image.mode, image.size))
                            return TEXT, None

                        with (
                            patch('cv_compass_worker.ocr.rotation', side_effect=rotate),
                            patch('cv_compass_worker.ocr.recognize', side_effect=recognize),
                        ):
                            if wrapped:
                                result = process_page(self.source, 1, cfg, self.root)
                            else:
                                result = _process_page(self.source, 1, cfg, self.root, page(1))
                        self.assertEqual(result['status'], 'ok', result['error'])
                        self.assertEqual(result['method'], 'ocr')
                        self.assertEqual(result['raw_text'], TEXT)
                        self.assertEqual(
                            [(stage, mode) for stage, mode, _ in observed],
                            [('rotation', expected), ('recognize', expected)],
                        )
                        before, after = observed[0][2], observed[1][2]
                        self.assertEqual(after, before[::-1] if angle in (90, 270) else before)
                        self.assertEqual(self.source.read_bytes(), source_bytes)

    def test_gray_images_are_closed_when_ocr_fails_after_rotation(self):
        from PIL import Image

        created = []
        convert, rotate = Image.Image.convert, Image.Image.rotate

        def track_convert(image, *args, **kwargs):
            converted = convert(image, *args, **kwargs)
            created.append(converted)
            return converted

        def track_rotate(image, *args, **kwargs):
            rotated = rotate(image, *args, **kwargs)
            created.append(rotated)
            return rotated

        cfg = Config.parse(self.values | {'ocr_preprocess': 'gray'})
        with (
            patch.object(Image.Image, 'convert', track_convert),
            patch.object(Image.Image, 'rotate', track_rotate),
            patch('cv_compass_worker.ocr.rotation', return_value=90),
            patch('cv_compass_worker.ocr.recognize', side_effect=ValueError('OCR_FAILED')),
        ):
            result = process_page(self.source, 1, cfg, self.root)
        self.assertEqual(result['error']['code'], 'OCR_FAILED')
        self.assertGreaterEqual(len(created), 3)
        for image in created:
            with self.assertRaises(ValueError):
                image.getpixel((0, 0))

    def test_blank_page_does_not_call_ocr_in_either_mode(self):
        from PIL import Image

        image = Image.new('RGB', (100, 100), 'white')
        try:
            image.save(self.source, 'PDF', resolution=150)
        finally:
            image.close()
        for mode in ('color', 'gray'):
            with (
                self.subTest(mode=mode),
                patch('cv_compass_worker.ocr.rotation') as rotation,
                patch('cv_compass_worker.ocr.recognize') as recognize,
            ):
                cfg = Config.parse(self.values | {'ocr_preprocess': mode})
                result = process_page(self.source, 1, cfg, self.root)
                self.assertEqual(result['status'], 'blank')
                self.assertIn('BLANK_PAGE', result['warnings'])
                rotation.assert_not_called()
                recognize.assert_not_called()


if __name__ == '__main__':
    unittest.main()
