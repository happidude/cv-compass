"""TF-09 acceptance: pull engine llm-extraction/3.0 (template body, links, reference contacts).

All data is fictional (example.invalid); providers and the backend client are in-memory fakes.
"""

import hashlib
import io
import json
import unittest
from collections import Counter
from contextlib import redirect_stdout
from dataclasses import replace
from unittest.mock import Mock, patch

from test_o4_quick_wins import settings as llm_settings
from test_pull import claim, config
from test_pull_v3 import pinned_v3
from test_tf08_template import HEADER, LINES, OPTIONS, tf_response

from cv_compass_llm.backend_client import BackendClient
from cv_compass_llm.links import LinkedDocument, extract_links
from cv_compass_llm.ocr_input import Document, Page
from cv_compass_llm.pipeline import extract
from cv_compass_llm.providers.fake import FakeProvider
from cv_compass_llm.pull import _definition, run_attempt, run_pull
from cv_compass_llm.pull_payload import (
    ENGINE_V2,
    ENGINE_V3,
    EXTENDED,
    TEMPLATE,
    compact_result,
    input_document,
)
from cv_compass_llm.schema import (
    Evidence,
    ExtractionResult,
    FieldValue,
    Reference,
    Template,
)

PROVENANCE = {'model': 'synthetic-model', 'promptVersion': 'synthetic-v3', 'workerVersion': 'dev'}
PAGE1 = '\n'.join(
    (
        'Nguyễn Văn Ứng Viên',
        'Email: ung.vien@example.invalid',
        'ĐT: 0911 111 111',
        'GitHub: github.com/ung-vien-demo.',
        LINES['role'],
    )
)
PAGE2 = '\n'.join(value for key, value in LINES.items() if key != 'role')
PAGES = [PAGE1, PAGE2]
DEFAULT_TEMPLATE = {
    'objective': {'enabled': True, 'maxItems': 0},
    'hometown': {'enabled': True, 'maxItems': 0},
    'salary': {'enabled': True, 'maxItems': 0},
    'references': {'enabled': True, 'maxItems': 10},
    'achievements': {'enabled': True, 'maxItems': 50},
    'links': {'enabled': True, 'maxItems': 30},
}


def pinned_tf(**template):
    pinned = pinned_v3()
    pinned['engineVersion'] = ENGINE_V3
    pinned['definition'].update(
        schemaVersion=6,
        engineCompatibility=ENGINE_V3,
        template={**DEFAULT_TEMPLATE, **template},
    )
    return pinned


def tf_settings():
    base = config('http://127.0.0.1')
    return replace(
        base,
        llm=replace(
            base.llm,
            extraction='tf',
            mode='whole',
            name_style='clean',
            whole_personal=False,
            **OPTIONS,
        ),
    )


def document(pages=PAGES, **links):
    rows = [{'page': number, 'raw_text': text} for number, text in enumerate(pages, 1)]
    for number, items in links.items():
        rows[int(number[1:]) - 1]['links'] = items
    return input_document({'pages': rows}, links=True)


def pipeline(doc, response=None):
    config = llm_settings(
        mode='whole',
        whole_personal=False,
        dates='v3',
        prompt_rules='v4',
        name_style='clean',
        extraction='tf',
    )
    provider = FakeProvider([response or tf_response(), HEADER])
    return extract(doc, provider, mode='whole', config=config)


def body(result, pinned=None, doc=None):
    return json.loads(compact_result(result, pinned or pinned_tf(), PROVENANCE, doc))


def raw_slice(doc, span):
    text = doc.pages[span['page'] - 1].raw_text
    return text[span['start'] : span['end']]


def hand_result(fields=(), template=None):
    return ExtractionResult(tuple(fields), (), (), 'synthetic-prompt', 'fake', None, template)


def empty_template(**values):
    return Template(None, None, (), (), None, (), None, None, **values)


class ConfigAndClaimTests(unittest.TestCase):
    def test_claim_advertises_engine_3(self):
        pinned = pinned_tf()
        pinned['status'] = 'ACCEPTED'
        client = Mock(spec=BackendClient)
        client.request.return_value = (201, pinned)
        with (
            patch('cv_compass_llm.pull.BackendClient', return_value=client),
            redirect_stdout(io.StringIO()),
        ):
            self.assertEqual(run_pull(tf_settings(), FakeProvider([]), once=True), 0)
        posted = json.loads(client.request.call_args.args[3])
        self.assertEqual(posted['engineVersions'], [ENGINE_V3])

    def test_definition_v6(self):
        _definition(pinned_tf())
        mutations = (
            lambda d: d.update(schemaVersion=5),
            lambda d: d.update(engineCompatibility=ENGINE_V2),
            lambda d: d.pop('template'),
            lambda d: d['template'].pop('links'),
            lambda d: d['template'].update(extra={'enabled': True, 'maxItems': 1}),
            lambda d: d['template']['links'].update(extra=1),
            lambda d: d['template']['links'].update(enabled=1),
            lambda d: d['template']['links'].update(maxItems=301),
            lambda d: d['template']['links'].update(maxItems=True),
        )
        for mutate in mutations:
            pinned = pinned_tf()
            mutate(pinned['definition'])
            with self.subTest(mutation=mutate), self.assertRaises((ValueError, KeyError)):
                _definition(pinned)
        # A v5 definition must not be accepted for engine 3.0, nor v6 for engine 2.0.
        old = pinned_v3()
        old['definition']['template'] = DEFAULT_TEMPLATE
        with self.assertRaises(ValueError):
            _definition(old)

    def test_v3_worker_still_claims_engine_2(self):
        base = config('http://127.0.0.1')
        v3 = replace(
            base,
            llm=replace(base.llm, extraction='v3', mode='whole', name_style='clean', **OPTIONS),
        )
        pinned = pinned_v3()
        pinned['status'] = 'ACCEPTED'
        client = Mock(spec=BackendClient)
        client.request.return_value = (201, pinned)
        with (
            patch('cv_compass_llm.pull.BackendClient', return_value=client),
            redirect_stdout(io.StringIO()),
        ):
            run_pull(v3, FakeProvider([]), once=True)
        self.assertEqual(
            json.loads(client.request.call_args.args[3])['engineVersions'], [ENGINE_V2]
        )


class InputTests(unittest.TestCase):
    def test_links_are_read_when_present(self):
        doc = document(
            p2=[
                {'index': 0, 'uri': 'https://example.invalid/p/demo', 'text': 'Portfolio'},
                {'index': 1, 'uri': 'mailto:ung.vien@example.invalid', 'text': None},
            ]
        )
        self.assertIsInstance(doc, LinkedDocument)
        self.assertEqual(
            doc.annotations,
            (
                (2, 0, 'https://example.invalid/p/demo'),
                (2, 1, 'mailto:ung.vien@example.invalid'),
            ),
        )

    def test_older_engines_keep_the_plain_document_and_ignore_links(self):
        rows = [
            {'page': 1, 'raw_text': PAGE1, 'links': 'not-a-list'},
            {'page': 2, 'raw_text': PAGE2},
        ]
        doc = input_document({'pages': rows})
        self.assertIs(type(doc), Document)
        with self.assertRaisesRegex(ValueError, 'INVALID_INPUT'):
            input_document({'pages': rows}, links=True)

    def test_invalid_links_are_rejected(self):
        for bad in (
            {'index': 'x', 'uri': 'https://example.invalid', 'text': 't'},
            {'index': -1, 'uri': 'https://example.invalid', 'text': 't'},
            {'index': 0, 'uri': None, 'text': 't'},
            {'index': 0, 'uri': 'https://example.invalid', 'text': 5},
            'https://example.invalid',
        ):
            with self.subTest(bad=bad), self.assertRaisesRegex(ValueError, 'INVALID_INPUT'):
                document(p1=[bad])
        with self.assertRaisesRegex(ValueError, 'INVALID_INPUT'):
            document(p1={'index': 0})


class LinkTests(unittest.TestCase):
    def links(self, text, annotations=(), **options):
        doc = LinkedDocument((Page(1, 'ok', text),), tuple(annotations))
        return extract_links(doc, **options)

    def test_trailing_punctuation_is_trimmed_per_character(self):
        for mark in '.,;:!?)]}>\'"':
            text = f'Xem https://example.invalid/u/an{mark} nhé'
            with self.subTest(mark=mark):
                (link,) = self.links(text)
                self.assertEqual(link['url'], 'https://example.invalid/u/an')
                self.assertEqual(link['source'], 'TEXT')
                evidence = link['evidence']
                self.assertEqual(text[evidence['start'] : evidence['end']], evidence['text'])
                self.assertEqual(evidence['text'], link['url'])
        (link,) = self.links('(https://example.invalid/a).,;')
        self.assertEqual(link['url'], 'https://example.invalid/a')

    def test_forms_and_dropped_schemes(self):
        text = '\n'.join(
            (
                'Web: www.example.invalid/cv',
                'in: linkedin.com/in/tran-van-mau',
                'code github.com/tran-van-mau/demo.',
                'fb facebook.com/tran.van.mau',
                'be behance.net/tranvanmau',
                'Mail: mau@github.com/ignored',
                'mailto:mau@example.invalid tel:+84900000000 javascript:alert(1)',
                'ftp://example.invalid/file //example.invalid/x',
            )
        )
        urls = [link['url'] for link in self.links(text)]
        self.assertEqual(
            urls,
            [
                'www.example.invalid/cv',
                'linkedin.com/in/tran-van-mau',
                'github.com/tran-van-mau/demo',
                'facebook.com/tran.van.mau',
                'behance.net/tranvanmau',
            ],
        )

    def test_invalid_candidates_are_skipped(self):
        self.assertEqual(self.links('https://. www. https://.,'), [])
        self.assertEqual(self.links('https://example.invalid/' + 'a' * 2100), [])

    def test_duplicate_keeps_text_and_annotation_filters(self):
        text = 'https://example.invalid/p/demo, và github.com/x'
        annotations = (
            (1, 0, 'https://example.invalid/p/demo'),
            (1, 1, 'mailto:mau@example.invalid'),
            (1, 2, 'tel:0900000000'),
            (1, 3, 'javascript:alert(1)'),
            (1, 4, 'ftp://example.invalid/f'),
            (1, 5, 'https://example.invalid/other'),
            (1, 6, 'github.com/x'),
        )
        rows = self.links(text, annotations)
        self.assertEqual(
            [(row['url'], row['source']) for row in rows],
            [
                ('https://example.invalid/p/demo', 'TEXT'),
                ('github.com/x', 'TEXT'),
                ('https://example.invalid/other', 'ANNOTATION'),
            ],
        )
        self.assertEqual(rows[2]['evidence'], {'page': 1, 'index': 5})

    def test_enabled_and_max_items(self):
        text = 'https://example.invalid/1 https://example.invalid/2 https://example.invalid/3'
        self.assertEqual(len(self.links(text, max_items=2)), 2)
        self.assertEqual(self.links(text, max_items=0), [])
        self.assertEqual(self.links(text, enabled=False), [])

    def test_code_point_offsets(self):
        text = '🧪 xem https://example.invalid/a'
        (link,) = self.links(text)
        self.assertEqual(link['evidence']['start'], text.index('https'))


class TemplatePayloadTests(unittest.TestCase):
    def test_template_shape_and_reference_contacts(self):
        doc = document()
        result = pipeline(doc)
        payload = body(result, doc=doc)
        template = payload['template']
        self.assertEqual(
            set(template),
            {*TEMPLATE, 'referencesOnRequest'},
        )
        self.assertEqual(set(payload['extended']), set(EXTENDED))
        (reference,) = template['references']
        self.assertEqual(reference['name'], 'Trần Văn Mẫu')
        self.assertEqual(reference['phone'], '0900 000 000')
        self.assertEqual(reference['email'], 'mau@example.invalid')
        self.assertEqual(
            set(reference['evidence']),
            {'name', 'title', 'company', 'relation', 'phone', 'email'},
        )
        span = reference['span']
        self.assertEqual(raw_slice(doc, span), span['text'])
        for key, evidence in reference['evidence'].items():
            self.assertEqual(raw_slice(doc, evidence), evidence['text'], key)
            self.assertEqual(evidence['page'], span['page'])
            self.assertTrue(span['start'] <= evidence['start'] and evidence['end'] <= span['end'])
        # Candidate contacts live in the header on page 1 and are untouched.
        self.assertEqual(payload['personal']['email']['value'], 'ung.vien@example.invalid')
        self.assertEqual(payload['personal']['phone']['value'], '0911 111 111')
        self.assertEqual(payload['other'], [])
        self.assertNotIn('0900 000 000', json.dumps(payload['personal']))
        self.assertNotIn('mau@example.invalid', json.dumps(payload['personal']))
        self.assertEqual(set(template['objective']), {'value', 'evidence'})
        self.assertEqual(set(template['hometown']), {'value', 'evidence'})
        self.assertEqual(
            set(reference),
            {'name', 'title', 'company', 'relation', 'email', 'phone', 'span', 'evidence'},
        )
        for row in template['achievements']:
            self.assertEqual(set(row), {'kind', 'name', 'organization', 'year', 'evidence'})
            self.assertEqual(
                set(row['evidence']),
                {key for key in ('name', 'organization', 'year') if row[key] is not None},
            )
        for key in ('current', 'expected'):
            self.assertEqual(set(template['salary']), {'current', 'expected'})
            self.assertEqual(set(template['salary'][key]), {'value', 'evidence'})
            self.assertEqual(
                set(template['salary'][key]['evidence']), {'page', 'start', 'end', 'text'}
            )
        for row in template['links']:
            self.assertEqual(set(row), {'url', 'source', 'evidence'})
            self.assertEqual(set(row['evidence']), {'page', 'start', 'end', 'text'})
        self.assertEqual(template['hometown']['value'], 'Xã Hư Cấu, tỉnh Giả Lập')
        self.assertEqual(len(template['objective']['evidence']), 1)
        self.assertEqual(len(template['achievements']), 2)
        self.assertEqual(
            sorted(template['achievements'][0]['evidence']), ['name', 'organization', 'year']
        )
        self.assertEqual(template['salary']['current']['value'], '15-18 triệu/tháng (net)')
        self.assertEqual(
            [(row['url'], row['source']) for row in template['links']],
            [('github.com/ung-vien-demo', 'TEXT')],
        )
        # Engine 3.0 never sends url in other.
        self.assertTrue(all(row['label'] != 'url' for row in payload['other']))

    def test_reference_on_request_is_only_sent_when_enabled(self):
        doc = document()
        data = tf_response(references=[], referencesOnRequest={'quote': LINES['on_request']})
        result = pipeline(doc, data)
        sent = body(result, doc=doc)['template']
        self.assertEqual(sent['references'], [])
        self.assertEqual(set(sent['referencesOnRequest']), {'evidence'})
        self.assertEqual(
            raw_slice(doc, sent['referencesOnRequest']['evidence']), LINES['on_request']
        )
        off = body(result, pinned_tf(references={'enabled': False, 'maxItems': 0}), doc)
        self.assertIsNone(off['template']['referencesOnRequest'])

    def test_disabled_sections_send_nothing_and_contacts_stay_blocked(self):
        doc = document()
        result = pipeline(doc)
        pinned = pinned_tf(
            **{
                key: {'enabled': False, 'maxItems': 0}
                for key in (
                    'objective',
                    'hometown',
                    'salary',
                    'references',
                    'achievements',
                    'links',
                )
            }
        )
        template = body(result, pinned, doc)
        self.assertEqual(
            template['template'],
            {
                'objective': None,
                'hometown': None,
                'references': [],
                'referencesOnRequest': None,
                'achievements': [],
                'salary': {'current': None, 'expected': None},
                'links': [],
            },
        )
        # The reference span still excludes the reference's phone and email.
        self.assertEqual(template['personal']['phone']['value'], '0911 111 111')
        self.assertEqual(template['other'], [])

    def test_dropped_or_truncated_reference_still_blocks_contacts(self):
        text = 'a@example.invalid\nTrần Văn Mẫu ĐT: 0900 000 000 mau@example.invalid\n'
        start = text.index('Trần')
        span = Evidence(1, start, len(text) - 1, text[start:-1])
        phone = FieldValue(
            'phone', '0900 000 000', Evidence(1, start + 15, start + 27, '0900 000 000')
        )
        email = FieldValue(
            'email',
            'mau@example.invalid',
            Evidence(1, start + 28, start + 47, 'mau@example.invalid'),
        )
        candidate = FieldValue(
            'email', 'a@example.invalid', Evidence(1, 0, 17, 'a@example.invalid')
        )
        template = replace(empty_template(), reference_spans=(span,))
        result = hand_result((phone, email, candidate), template)
        payload = body(result)
        self.assertIsNone(payload['personal']['phone'])
        self.assertEqual(payload['personal']['email']['value'], 'a@example.invalid')
        self.assertEqual(payload['other'], [])
        self.assertEqual(payload['template']['references'], [])

    def test_invalid_spans_do_not_swallow_candidate_contacts(self):
        text = 'Nguyễn Văn Ứng Viên ung.vien@example.invalid ' + 'x' * 1600
        name = FieldValue('fullName', 'Nguyễn Văn Ứng Viên', Evidence(1, 0, 19, text[:19]))
        email = FieldValue(
            'email', 'ung.vien@example.invalid', Evidence(1, 20, 44, 'ung.vien@example.invalid')
        )
        too_long = Evidence(1, 0, 1700, text[:1700])
        overlapping = Evidence(1, 5, 44, text[5:44])
        template = replace(empty_template(), reference_spans=(too_long, overlapping))
        payload = body(hand_result((name, email), template))
        self.assertEqual(payload['personal']['email']['value'], 'ung.vien@example.invalid')

    def test_first_contact_of_each_kind_per_reference(self):
        text = 'Trần Văn Mẫu 0900 000 000 0900 000 111 a@example.invalid b@example.invalid'
        spans = Evidence(2, 10, 10 + len(text), text)
        reference = Reference(
            'Trần Văn Mẫu', None, None, None, spans, {'name': Evidence(2, 10, 22, 'Trần Văn Mẫu')}
        )
        fields = []
        for key, value in (
            ('phone', '0900 000 000'),
            ('phone', '0900 000 111'),
            ('email', 'a@example.invalid'),
            ('email', 'b@example.invalid'),
        ):
            begin = text.index(value)
            fields.append(
                FieldValue(key, value, Evidence(2, 10 + begin, 10 + begin + len(value), value))
            )
        template = replace(empty_template(), references=(reference,), reference_spans=(spans,))
        payload = body(hand_result(fields, template))
        (row,) = payload['template']['references']
        self.assertEqual((row['phone'], row['email']), ('0900 000 000', 'a@example.invalid'))
        self.assertEqual(payload['personal']['phone'], None)
        self.assertEqual(payload['other'], [])

    def test_reference_span_must_enclose_its_name_or_title_company(self):
        text = 'Trần Văn Mẫu\nTrưởng phòng\nmau@example.invalid ĐT 0900 000 000\n'
        name = Evidence(1, 0, 12, 'Trần Văn Mẫu')
        title = Evidence(1, 13, 25, 'Trưởng phòng')
        start = text.index('mau@')
        span = Evidence(1, start, len(text) - 1, text[start:-1])
        email = FieldValue(
            'email', 'mau@example.invalid', Evidence(1, start, start + 19, 'mau@example.invalid')
        )
        cases = {
            'name outside span': Reference('Trần Văn Mẫu', None, None, None, span, {'name': name}),
            'title outside span, no name': Reference(
                None, 'Trưởng phòng', None, None, span, {'title': title}
            ),
            # A wrong name does not rescue the row even though the title is inside.
            'name outside, title inside': Reference(
                'Trần Văn Mẫu',
                'mau',
                None,
                None,
                span,
                {'name': name, 'title': Evidence(1, start, start + 3, 'mau')},
            ),
        }
        for label, reference in cases.items():
            template = replace(empty_template(), references=(reference,), reference_spans=(span,))
            payload = body(hand_result((email,), template))
            with self.subTest(label):
                self.assertEqual(payload['template']['references'], [])
                self.assertEqual(payload['personal']['email']['value'], 'mau@example.invalid')
        inside_title = Reference(
            None, 'mau', None, None, span, {'title': Evidence(1, start, start + 3, 'mau')}
        )
        template = replace(empty_template(), references=(inside_title,), reference_spans=(span,))
        payload = body(hand_result((email,), template))
        self.assertEqual(len(payload['template']['references']), 1)
        self.assertIsNone(payload['personal']['email'])

    def test_overlapping_reference_spans_assign_a_contact_once(self):
        text = 'Trần Văn Mẫu Lê Thị Mẫu 0900 000 000 hết'
        phone_at = text.index('0900')
        phone = FieldValue(
            'phone', '0900 000 000', Evidence(1, phone_at, phone_at + 12, '0900 000 000')
        )
        first = Evidence(1, 0, 40, text)
        second = Evidence(1, 13, 40, text[13:])
        rows = (
            Reference(
                'Trần Văn Mẫu', None, None, None, first, {'name': Evidence(1, 0, 12, text[:12])}
            ),
            Reference(
                'Lê Thị Mẫu', None, None, None, second, {'name': Evidence(1, 13, 23, text[13:23])}
            ),
        )
        template = replace(empty_template(), references=rows, reference_spans=(first, second))
        payload = body(hand_result((phone,), template))
        sent = payload['template']['references']
        self.assertEqual([row['phone'] for row in sent], ['0900 000 000', None])
        self.assertIsNone(payload['personal']['phone'])

    def test_link_length_limits(self):
        for size, expected in ((2001, 1), (2048, 1), (2049, 0)):
            url = 'https://example.invalid/' + 'a' * (size - len('https://example.invalid/'))
            template = empty_template()
            doc = LinkedDocument((Page(1, 'ok', 'Xem ' + url + ' .'),))
            payload = json.loads(
                compact_result(hand_result((), template), pinned_tf(), PROVENANCE, doc)
            )
            with self.subTest(size=size):
                self.assertEqual(len(payload['template']['links']), expected)

    def test_objective_over_2000_characters_is_not_rejected(self):
        part = Evidence(1, 0, 1900, 'a' * 1900)
        second = Evidence(1, 1901, 3800, 'b' * 1899)
        template = replace(empty_template(), objective=(part, second))
        payload = body(hand_result((), template))
        self.assertEqual(len(payload['template']['objective']['value']), 3800)

    def test_golden_engine_3_bytes(self):
        doc = document()
        result = pipeline(doc)
        data = compact_result(result, pinned_tf(), PROVENANCE, doc)
        # Key order of experience evidence follows a set (pre-existing), so hash canonical JSON.
        canonical = json.dumps(
            json.loads(data), sort_keys=True, ensure_ascii=False, separators=(',', ':')
        )
        self.assertEqual(hashlib.sha256(canonical.encode('utf-8')).hexdigest(), GOLDEN_V3)

    def test_engine_2_body_has_no_template_and_ignores_document(self):
        doc = document()
        result = replace(pipeline(doc), template=None)
        pinned = pinned_v3()
        with_doc = compact_result(result, pinned, PROVENANCE, doc)
        self.assertNotIn(b'"template"', with_doc)
        self.assertEqual(with_doc, compact_result(result, pinned, PROVENANCE))


class AttemptTests(unittest.TestCase):
    def test_run_attempt_puts_template_result(self):
        pinned = pinned_tf()
        client = Mock(spec=BackendClient)

        def request(method, path, token, body=None, **options):
            if path.endswith('/input'):
                return 200, {
                    'pages': [
                        {'page': 1, 'raw_text': PAGE1, 'links': []},
                        {
                            'page': 2,
                            'raw_text': PAGE2,
                            'links': [
                                {'index': 0, 'uri': 'mailto:mau@example.invalid', 'text': None},
                                {'index': 1, 'uri': 'https://example.invalid/p/demo', 'text': 'x'},
                            ],
                        },
                    ]
                }
            if path.endswith('/lease'):
                return 200, {'leaseExpiresAt': pinned['leaseExpiresAt']}
            return 200, {'status': 'ACCEPTED' if path.endswith('/result') else 'FAILED'}

        client.request.side_effect = request
        provider = FakeProvider([tf_response(), HEADER])
        counts = Counter()
        run_attempt(client, tf_settings(), provider, pinned, 'synthetic-lease', PROVENANCE, counts)
        self.assertEqual(counts['accepted'], 1)
        (put,) = [c for c in client.request.call_args_list if c.args[1].endswith('/result')]
        sent = json.loads(put.args[3])
        self.assertEqual(set(sent['template']), {*TEMPLATE, 'referencesOnRequest'})
        self.assertEqual(
            [(row['url'], row['source']) for row in sent['template']['links']],
            [
                ('github.com/ung-vien-demo', 'TEXT'),
                ('https://example.invalid/p/demo', 'ANNOTATION'),
            ],
        )
        self.assertEqual(sent['template']['links'][1]['evidence'], {'page': 2, 'index': 1})

    def test_engine_mismatch_fails_before_input(self):
        for current, pinned in (
            (tf_settings(), pinned_v3()),
            (config('http://127.0.0.1'), pinned_tf()),
        ):
            client = Mock(spec=BackendClient)
            client.request.return_value = (200, {'status': 'FAILED'})
            counts = Counter()
            run_attempt(
                client, current, FakeProvider([]), pinned, 'synthetic-lease', PROVENANCE, counts
            )
            self.assertEqual(counts['failed'], 1)
            self.assertTrue(client.request.call_args.args[1].endswith('/failure'))


class LegacyBytesTests(unittest.TestCase):
    def test_engine_1_claim_is_unchanged(self):
        self.assertEqual(claim()['engineVersion'], 'llm-extraction/1.0')


GOLDEN_V3 = '42cc87eb51a9a900604a0a57244ac02a702f01ed128f8eb0ce6c51bff3ab0660'

if __name__ == '__main__':
    unittest.main()
