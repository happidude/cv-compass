"""OCR 2.1 per-page hyperlinks: synthetic PDFs and fake pages only."""

import copy
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from cv_compass_worker.__main__ import validated_identity
from cv_compass_worker.child import MAX_LINKS, page_links, process_page
from cv_compass_worker.config import Config
from cv_compass_worker.contracts import (
    V20,
    V21,
    fit_result,
    validate_page,
    validate_request,
    validate_result,
)

ROOT = Path(__file__).resolve().parents[1]
BACKEND_OCR = ROOT.parent / 'backend/src/main/resources/ocr'
TEXT = (
    b'BT /F1 12 Tf 50 760 Td (Synthetic native page with enough ordinary words for extraction.) Tj '
    b'0 -24 Td (Second line preserves reading order and tests the offline pipeline.) Tj '
    b'0 -24 Td (Online profile) Tj ET'
)


def pdf_with_links(path, uris, rect=(50, 715, 130, 730), content=TEXT):
    """One-page PDF; each uri becomes a URI link annotation over the `Online profile` line."""
    annots = ' '.join(f'{6 + i} 0 R' for i in range(len(uris)))
    objects = [
        b'<< /Type /Catalog /Pages 2 0 R >>',
        b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
        (
            '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >>'
            f' /Contents 5 0 R /Annots [{annots}] >>'
        ).encode(),
        b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
        b'<< /Length ' + str(len(content)).encode() + b' >>\nstream\n' + content + b'\nendstream',
    ]
    for uri in uris:
        objects.append(
            (
                '<< /Type /Annot /Subtype /Link /Rect [%d %d %d %d] /Border [0 0 0]'
                ' /A << /S /URI /URI (%s) >> >>' % (*rect, uri)
            ).encode()
        )
    data = bytearray(b'%PDF-1.7\n')
    offsets = []
    for i, obj in enumerate(objects, 1):
        offsets.append(len(data))
        data.extend(f'{i} 0 obj\n'.encode() + obj + b'\nendobj\n')
    start = len(data)
    data.extend(f'xref\n0 {len(objects) + 1}\n0000000000 65535 f \n'.encode())
    for offset in offsets:
        data.extend(f'{offset:010d} 00000 n \n'.encode())
    data.extend(
        f'trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{start}\n%%EOF\n'.encode()
    )
    path.write_bytes(data)


class Cropped:
    def __init__(self, text, fail=False):
        self.text, self.fail = text, fail

    def extract_text(self):
        if self.fail:
            raise ValueError('crop')
        return self.text


class FakePage:
    bbox = (0, 0, 600, 800)

    def __init__(self, links, text='  label  ', fail=False):
        self.hyperlinks, self.text, self.fail = links, text, fail
        self.boxes = []

    def crop(self, box):
        self.boxes.append(box)
        return Cropped(self.text, self.fail)


def link(uri, x0=10, top=10, x1=50, bottom=20):
    return dict(uri=uri, x0=x0, top=top, x1=x1, bottom=bottom)


def config():
    here = str(Path.cwd().resolve())  # Native pages never touch OCR paths; they must be absolute.
    return Config.parse(dict(tesseract=here, models=here, mode='diagnostic'))


class PageLinksTests(unittest.TestCase):
    def test_keeps_uri_verbatim_including_non_http_schemes(self):
        uris = ['https://example.invalid/u/an-nguyen', 'mailto:an@example.invalid', 'tel:+84000']
        links, truncated = page_links(FakePage([link(u) for u in uris]))
        self.assertEqual([x['uri'] for x in links], uris)
        self.assertEqual([x['text'] for x in links], ['label'] * 3)
        self.assertFalse(truncated)

    def test_drops_empty_and_overlong_uri_keeps_2048(self):
        ok = 'https://example.invalid/' + 'a' * (2048 - 24)
        links, truncated = page_links(
            FakePage([link(''), link(ok + 'b'), link(ok), link(None), 'junk'])
        )
        self.assertEqual([x['uri'] for x in links], [ok])
        self.assertFalse(truncated)

    def test_text_blank_is_null_and_long_is_cut_to_500(self):
        self.assertIsNone(
            page_links(FakePage([link('https://a.invalid')], text=' \n '))[0][0]['text']
        )
        self.assertIsNone(
            page_links(FakePage([link('https://a.invalid')], text=None))[0][0]['text']
        )
        text = page_links(FakePage([link('https://a.invalid')], text='x' * 501))[0][0]['text']
        self.assertEqual(text, 'x' * 500)

    def test_crop_failure_gives_null_text_and_keeps_link(self):
        links, _ = page_links(FakePage([link('https://a.invalid')], fail=True))
        self.assertEqual(links, [{'uri': 'https://a.invalid', 'text': None}])

    def test_bbox_is_clamped_to_page(self):
        fake = FakePage([link('https://a.invalid', x0=-5, top=-5, x1=700, bottom=900)])
        page_links(fake)
        self.assertEqual(fake.boxes, [(0, 0, 600, 800)])

    def test_201_links_cut_to_200_and_flagged(self):
        links, truncated = page_links(
            FakePage([link(f'https://a.invalid/{i}') for i in range(201)])
        )
        self.assertEqual(len(links), MAX_LINKS)
        self.assertEqual(links[-1]['uri'], 'https://a.invalid/199')
        self.assertTrue(truncated)
        links, truncated = page_links(
            FakePage([link(f'https://a.invalid/{i}') for i in range(200)])
        )
        self.assertEqual((len(links), truncated), (200, False))

    def test_hyperlinks_failure_gives_empty_links(self):
        class Broken:
            @property
            def hyperlinks(self):
                raise RuntimeError('boom')

        self.assertEqual(page_links(Broken()), ([], False))


class ProcessPageTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='cv-tf10-tests-')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def run_page(self, uris, version):
        source = self.root / 'a.pdf'
        pdf_with_links(source, uris)
        return process_page(source, 1, config(), self.root, version)

    def test_v21_reads_real_annotations_and_validates(self):
        item = self.run_page(
            ['https://example.invalid/u/an-nguyen', 'mailto:an@example.invalid'], V21
        )
        self.assertEqual(item['status'], 'ok')
        self.assertEqual(
            [x['uri'] for x in item['links']],
            ['https://example.invalid/u/an-nguyen', 'mailto:an@example.invalid'],
        )
        self.assertEqual(item['links'][0]['text'], 'Online profile')
        validate_page(item, 1, config(), V21)

    def test_v21_hyperlinks_failure_does_not_fail_page(self):
        source = self.root / 'a.pdf'
        pdf_with_links(source, ['https://example.invalid/u'])
        with mock.patch(
            'pdfplumber.page.Page.hyperlinks', new_callable=mock.PropertyMock
        ) as hyperlinks:
            hyperlinks.side_effect = RuntimeError('boom')
            item = process_page(source, 1, config(), self.root, V21)
        self.assertEqual(item['status'], 'ok')
        self.assertEqual(item['links'], [])
        self.assertNotIn('NATIVE_EXTRACTION_FAILED', item['warnings'])
        validate_page(item, 1, config(), V21)

    def test_v21_ocr_branch_keeps_pdf_links(self):
        source = self.root / 'a.pdf'
        pdf_with_links(source, ['https://example.invalid/u'], content=b'0 g 100 100 300 300 re f')
        text = 'Synthetic scanned page with enough ordinary words for extraction.'
        with (
            mock.patch('cv_compass_worker.ocr.rotation', return_value=0),
            mock.patch('cv_compass_worker.ocr.recognize', return_value=(text, None)),
        ):
            item = process_page(source, 1, config(), self.root, V21)
        self.assertEqual((item['status'], item['method']), ('ok', 'ocr'))
        self.assertEqual([x['uri'] for x in item['links']], ['https://example.invalid/u'])
        validate_page(item, 1, config(), V21)

    def test_v21_without_annotations_has_empty_links(self):
        item = self.run_page([], V21)
        self.assertEqual(item['links'], [])
        validate_page(item, 1, config(), V21)

    def test_v21_201_annotations_truncate_with_warning(self):
        item = self.run_page([f'https://example.invalid/{i}' for i in range(201)], V21)
        self.assertEqual(len(item['links']), 200)
        self.assertIn('LINKS_TRUNCATED', item['warnings'])
        validate_page(item, 1, config(), V21)

    def test_v20_page_has_no_links_and_matches_default(self):
        uris = ['https://example.invalid/u/an-nguyen']
        item = self.run_page(uris, V20)
        self.assertNotIn('links', item)
        validate_page(item, 1, config())
        again = self.run_page(uris, None)
        item.pop('timings_ms'), again.pop('timings_ms')
        self.assertEqual(json.dumps(item, sort_keys=True), json.dumps(again, sort_keys=True))


def design(name):
    return json.loads((ROOT / 'design' / name).read_text(encoding='utf-8'))


def v21_result():
    result = design('examples-v2/result-success.json')
    result['schema_version'] = V21
    for item in result['pages']:
        item['links'] = []
    result['pages'][0]['links'] = [{'uri': 'https://example.invalid/u', 'text': None}]
    return result


class ContractTests(unittest.TestCase):
    def test_v21_result_and_request_validate(self):
        validate_result(v21_result(), config())
        request = design('examples-v2/request.json')
        request['schema_version'] = V21
        validate_request(request)

    def test_v21_requires_links_and_v20_forbids_them(self):
        result = v21_result()
        del result['pages'][1]['links']
        with self.assertRaises(Exception):
            validate_result(result, config())
        result = design('examples-v2/result-success.json')
        result['pages'][0]['links'] = []
        with self.assertRaises(Exception):
            validate_result(result, config())

    def test_unknown_version_is_rejected(self):
        request = design('examples-v2/request.json')
        request['schema_version'] = 'cv-compass.ocr/2.2'
        with self.assertRaises(Exception):
            validate_request(request)
        self.assertFalse(validated_identity(request))
        for version in (V20, V21):
            self.assertTrue(validated_identity(request | {'schema_version': version}))

    def test_v20_example_still_validates(self):
        validate_result(design('examples-v2/result-success.json'), config())

    def test_fit_result_keeps_links_on_placeholder_pages(self):
        result = v21_result()
        tight = Config.parse(
            dict(tesseract=str(Path.cwd()), models=str(Path.cwd()), mode='diagnostic')
            | dict(max_document_text=len(result['pages'][0]['raw_text']) + 1)
        )
        data = json.loads(fit_result(copy.deepcopy(result), tight))
        self.assertEqual(data['pages'][1]['error']['code'], 'OUTPUT_LIMIT')
        self.assertEqual(data['pages'][1]['links'], [])
        self.assertEqual(data['pages'][0]['links'], result['pages'][0]['links'])

    def test_design_21_files_are_byte_identical_to_backend(self):
        if not BACKEND_OCR.is_dir():
            self.skipTest('backend resources not in this checkout')
        for name in ('ocr-v2.1.schema.json', 'ocr-v2.1.limits.json'):
            self.assertEqual(
                (ROOT / 'design' / name).read_bytes(), (BACKEND_OCR / name).read_bytes()
            )


if __name__ == '__main__':
    unittest.main()
