"""E12 C aggregate metrics using invented data in temporary directories only."""

import io
import json
import tempfile
import unicodedata
import unittest
from contextlib import redirect_stderr, redirect_stdout
from copy import deepcopy
from pathlib import Path
from unittest.mock import Mock, patch

from cv_compass_llm.bench import _aggregate, print_bench, run_bench
from cv_compass_llm.cli import create_provider
from cv_compass_llm.compare import EXTENDED_METRICS, compare, core_text, extended_keys
from cv_compass_llm.config import BENCH_ENV_KEYS, LlmConfig, load_bench_config
from cv_compass_llm.gold import (
    PERSONAL_FIELDS,
    SCHEMA_VERSION,
    SCHEMA_VERSION_V3,
    load_gold,
    result_extended,
    result_values,
)
from cv_compass_llm.prompts import build_whole_prompt
from cv_compass_llm.providers import FakeProvider
from cv_compass_llm.providers.anthropic_api import AnthropicProvider
from cv_compass_llm.providers.openai_api import OpenAIProvider
from cv_compass_llm.schema import DOMAINS_V0, whole_schema_v3

COMPANY = 'Fable Systems Ltd'
TITLE = 'Orbit Engineer'
EVIDENCE = 'INVENTED_EVIDENCE_DISCARDED'
ISSUE = 'INVENTED_ISSUE_DISCARDED'


def gold_record():
    return {
        'schemaVersion': SCHEMA_VERSION_V3,
        'status': 'CONFIRMED',
        'personal': {
            'fullName': 'Invented Coral Finch',
            'gender': None,
            'location': 'Imaginary Bay',
            'dateOfBirth': '1991-04-12',
        },
        'experiences': [
            {
                'company': COMPANY,
                'companyLocation': None,
                'start': '2020-01',
                'end': '2022-03',
                'ongoing': False,
                'positions': [
                    {
                        'title': TITLE,
                        'start': None,
                        'end': None,
                        'ongoing': False,
                        'products': [
                            dict(
                                name='Glass Engine', client='Imagined Partner', domain=DOMAINS_V0[0]
                            ),
                            dict(
                                name='Star-Map (module)',
                                client='Moon-Co (unit)',
                                domain=DOMAINS_V0[1],
                            ),
                            dict(name='Lost Beacon', client=None, domain=None),
                        ],
                    }
                ],
            }
        ],
        'skills': ['Rune-Flow (tool)', 'Signal Fabric', 'Lost Skill', 'Signal Fabric', '  '],
        'education': [
            dict(
                school='Fable Academy',
                degree='Orbit Degree',
                major=None,
                start='2014',
                end='2018-06',
            ),
            dict(school='Moon-Co (campus)', degree='Star-Degree', major=None, start=None, end=None),
            dict(school='Lost Academy', degree=None, major=None, start=None, end=None),
        ],
        'languages': [
            dict(language='Fable Tongue', level='Advanced'),
            dict(language='Moon-Speech (local)', level=None),
            dict(language='Lost Tongue', level=None),
        ],
        'certificates': [
            dict(name='Orbit Safety', issuer='Fable Council', year='2021'),
            dict(name='Moon-Craft (course)', issuer=None, year=None),
            dict(name='Lost Certificate', issuer=None, year=None),
        ],
    }


def legacy_gold(record):
    data = {key: deepcopy(record[key]) for key in ('status', 'personal', 'experiences')}
    data['schemaVersion'] = SCHEMA_VERSION
    for company in data['experiences']:
        for position in company['positions']:
            del position['products']
    return data


def result_record():
    gold = gold_record()
    products = [
        dict(name='Glass Engine', client='Imagined Partner', domain=DOMAINS_V0[0]),
        dict(name='Star Map', client='Moon Co', domain=DOMAINS_V0[2]),
        dict(name='Glass Engine', client='Imagined Partner', domain=DOMAINS_V0[0]),
        dict(name='Extra Widget', client='Extra Partner', domain=DOMAINS_V0[0]),
    ]
    return {
        'seconds': 2.0,
        'fields': [
            dict(key=key, value=value, evidence=EVIDENCE)
            for key, value in gold['personal'].items()
            if value is not None
        ],
        'experiences': [
            dict(
                title=TITLE,
                company=COMPANY,
                start='2020',
                end='2022',
                ongoing=False,
                evidence=EVIDENCE,
            )
        ],
        'extended': {
            'products': [
                dict(item, company=COMPANY, title=TITLE, evidence=EVIDENCE) for item in products
            ],
            'skills': [
                dict(name=value, evidence=EVIDENCE)
                for value in (
                    'Rune Flow',
                    'SIGNAL FABRIC',
                    'Signal Fabric',
                    'Extra Skill',
                    'Extra Skill',
                )
            ],
            'education': [
                dict(
                    school='Fable Academy',
                    degree='Orbit Degree',
                    major='Ignored',
                    start=None,
                    end=None,
                ),
                dict(school='Moon Co', degree='Star Degree', major=None, start=None, end=None),
                dict(school='Extra Academy', degree=None, major=None, start=None, end=None),
            ],
            'languages': [
                dict(language=value, level='Ignored', evidence=EVIDENCE)
                for value in ('FABLE TONGUE', 'Moon Speech', 'Extra Tongue')
            ],
            'certificates': [
                dict(name=value, issuer=None, year=None, evidence=EVIDENCE)
                for value in ('ORBIT SAFETY', 'Moon Craft', 'Extra Certificate')
            ],
            'issues': [ISSUE],
        },
        'issues': [ISSUE],
    }


def save(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False), encoding='utf-8')


class GoldMetricsTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.results, self.gold = self.root / 'results', self.root / 'gold'
        self.results.mkdir()
        self.gold.mkdir()
        self.gold_path = self.gold / 'invented.gold.json'
        self.result_path = self.results / 'invented.result.json'
        save(self.gold_path, gold_record())
        save(self.result_path, result_record())

    def test_load_v3_preserves_legacy_values_and_projects_parent_period(self):
        loaded = load_gold(self.gold_path)
        self.assertEqual(loaded['schemaVersion'], SCHEMA_VERSION_V3)
        self.assertEqual(loaded['experiences'], legacy_gold(gold_record())['experiences'])
        product = loaded['extended']['products'][0]
        self.assertEqual(
            (
                product['company'],
                product['title'],
                product['start'],
                product['end'],
                product['ongoing'],
            ),
            (COMPANY, TITLE, '2020-01', '2022-03', False),
        )
        explicit = gold_record()
        explicit['experiences'][0]['positions'][0].update(start='2021', end=None, ongoing=True)
        save(self.gold_path, explicit)
        self.assertTrue(load_gold(self.gold_path)['extended']['products'][0]['ongoing'])
        explicit['experiences'][0]['positions'][0]['products'][0]['domain'] = 'Khác: Hư cấu'
        save(self.gold_path, explicit)
        load_gold(self.gold_path)

    def test_invalid_gold_shapes_types_domains_and_dates(self):
        invalid = []
        valid = gold_record()
        for key in valid:
            item = deepcopy(valid)
            del item[key]
            invalid.append(item)
        invalid.append(dict(valid, unexpected=None))
        targets = (
            (('personal',), 'fullName', 42),
            (('experiences', 0), 'company', 42),
            (('experiences', 0, 'positions', 0), 'ongoing', 'false'),
            (('experiences', 0, 'positions', 0), 'products', {}),
            (('experiences', 0, 'positions', 0, 'products', 0), 'domain', 'Unknown Domain'),
            (('experiences', 0, 'positions', 0, 'products', 0), 'domain', 'Khác:  '),
            (('experiences', 0, 'positions', 0, 'products', 0), 'client', 12),
            (('education', 0), 'start', '2014-13'),
            (('education', 0), 'end', '2018-06-01'),
            (('education', 0), 'school', []),
            (('languages', 0), 'level', True),
            (('certificates', 0), 'year', '21'),
            (('certificates', 0), 'year', '2021-01'),
            (('certificates', 0), 'year', 2021),
        )
        for location, key, value in targets:
            item = deepcopy(valid)
            target = item
            for part in location:
                target = target[part]
            target[key] = value
            invalid.append(item)
        for section in ('education', 'languages', 'certificates'):
            for change in ('extra', 'missing', 'type'):
                item = deepcopy(valid)
                if change == 'extra':
                    item[section][0]['extra'] = None
                elif change == 'missing':
                    del item[section][0][next(iter(item[section][0]))]
                else:
                    item[section] = {}
                invalid.append(item)
        for value in (None, [None], [42], [{}], 'Invented Skill'):
            invalid.append(dict(valid, skills=value))
        for change in ('extra', 'missing'):
            item = deepcopy(valid)
            product = item['experiences'][0]['positions'][0]['products'][0]
            if change == 'extra':
                product['extra'] = None
            else:
                del product['name']
            invalid.append(item)
        for index, item in enumerate(invalid):
            with self.subTest(case=index):
                save(self.gold_path, item)
                with self.assertRaisesRegex(ValueError, '^INVALID_GOLD$'):
                    load_gold(self.gold_path)

    def test_empty_extended_values_equal_null_and_empty_names_are_not_scored(self):
        gold = gold_record()
        gold['experiences'][0]['positions'][0]['products'].append(
            dict(name=None, client=None, domain=None)
        )
        gold['languages'].append(dict(language=None, level=None))
        gold['certificates'].append(dict(name=None, issuer=None, year=None))
        save(self.gold_path, gold)
        expected = compare(self.results, self.gold)

        def blank(value):
            if isinstance(value, list):
                return [blank(item) for item in value]
            if isinstance(value, dict):
                return {key: blank(item) for key, item in value.items()}
            return ' \t ' if value is None else value

        for section in ('skills', 'education', 'languages', 'certificates'):
            gold[section] = blank(gold[section])
        for position in gold['experiences'][0]['positions']:
            position['products'] = blank(position['products'])
        save(self.gold_path, gold)
        self.assertEqual(compare(self.results, self.gold), expected)
        projected = result_extended(self.result_path)
        self.assertNotIn(EVIDENCE, json.dumps(projected))
        self.assertNotIn(ISSUE, json.dumps(projected))
        result = result_record()
        result['extended']['certificates'][0].update(issuer='', year='  ')
        save(self.result_path, result)
        self.assertIsNone(result_extended(self.result_path)['certificates'][0]['year'])
        self.assertEqual(len(result_values(self.result_path)), 3)

    def test_every_legacy_metric_is_identical_with_v2_and_v3_gold(self):
        extended = compare(self.results, self.gold)
        del extended['extended']
        save(self.gold_path, legacy_gold(gold_record()))
        legacy = compare(self.results, self.gold)
        self.assertEqual(extended, legacy)
        self.assertNotIn('extended', legacy)
        counts = dict(matched=1, predicted=1, gold=1, precision=1.0, recall=1.0)
        missing = dict(matched=0, predicted=1, gold=1, precision=0.0, recall=0.0)
        correct = dict(correct=1, wrong=0, missing=0, extra=0)
        self.assertEqual(
            legacy,
            {
                'compared': 1,
                'skipped_draft': 0,
                'missing_results': 0,
                'unpaired_results': 0,
                'invalid_gold': 0,
                'invalid_results': 0,
                'personal': {
                    key: dict(
                        correct, loose=correct, **({'core': correct} if key == 'fullName' else {})
                    )
                    for key in PERSONAL_FIELDS
                },
                'experiences': {
                    'companies': dict(counts, loose=counts, core=counts),
                    'companyPeriods': dict(missing, loose=missing),
                    'titles': dict(counts, loose=counts, core=counts),
                    'positions': dict(missing, loose=missing, core=missing, coreYear=counts),
                },
                'average_seconds': 2.0,
                'companyLocation': 'NOT_SCORED',
            },
        )

    def assert_metric(self, counts, matched, predicted, gold):
        precision = matched / predicted if predicted else 0.0
        recall = matched / gold if gold else 0.0
        self.assertEqual(
            {key: value for key, value in counts.items() if key != 'core'},
            dict(
                matched=matched,
                predicted=predicted,
                gold=gold,
                precision=precision,
                recall=recall,
                f1=2 * precision * recall / (precision + recall) if precision + recall else 0.0,
            ),
        )

    def test_all_extended_counts_and_scores_at_both_levels(self):
        extended = compare(self.results, self.gold)['extended']
        self.assertEqual(extended['compared'], 1)
        self.assertEqual(extended['missing_extended'], 0)
        expected = {
            'products.name': (1, 2, 4, 3),
            'products.client': (1, 2, 4, 2),
            'products.domain': (1, 1, 4, 2),
            'skills': (1, 2, 3, 3),
            'education': (1, 2, 3, 3),
            'languages': (1, 2, 3, 3),
            'certificates.name': (1, 2, 3, 3),
        }
        for kind, (normal, core, predicted, gold) in expected.items():
            with self.subTest(metric=kind):
                self.assert_metric(extended[kind], normal, predicted, gold)
                self.assert_metric(extended[kind]['core'], core, predicted, gold)

    def test_parent_keys_core_text_and_exact_domain_labels(self):
        for value in (None, '', '  ', ' (details) '):
            self.assertIsNone(core_text(value))
        self.assertEqual(core_text('Orbit (module) Fabric - suffix'), 'orbitfabric')
        self.assertEqual(
            extended_keys(
                {'education': [dict(school='Company', degree=None)]}, 'education', core=True
            ),
            {('company', None): 1},
        )
        expected = load_gold(self.gold_path)['extended']
        actual = deepcopy(expected)
        for product in actual['products']:
            product.update(company='Fable Systems', title=TITLE + ' | invented suffix')
        self.assertEqual(
            (
                extended_keys(expected, 'products.name') & extended_keys(actual, 'products.name')
            ).total(),
            0,
        )
        self.assertEqual(
            (
                extended_keys(expected, 'products.name', core=True)
                & extended_keys(actual, 'products.name', core=True)
            ).total(),
            3,
        )
        domains = ((DOMAINS_V0[0].lower(), 1), (unicodedata.normalize('NFD', DOMAINS_V0[0]), 2))
        for domain, matched in domains:
            actual = deepcopy(expected)
            actual['products'][0]['domain'] = domain
            for core in (False, True):
                self.assertEqual(
                    (
                        extended_keys(expected, 'products.domain', core=core)
                        & extended_keys(actual, 'products.domain', core=core)
                    ).total(),
                    matched,
                )

    def test_duplicate_predictions_are_capped_and_empty_metrics_are_zero(self):
        before = compare(self.results, self.gold)['extended']
        result = result_record()
        for items in result['extended'].values():
            if isinstance(items, list) and items and isinstance(items[0], dict):
                items.extend([deepcopy(items[0]), deepcopy(items[0])])
        save(self.result_path, result)
        after = compare(self.results, self.gold)['extended']
        for kind in EXTENDED_METRICS:
            for core in (False, True):
                left = before[kind]['core'] if core else before[kind]
                right = after[kind]['core'] if core else after[kind]
                self.assertEqual(left['matched'], right['matched'])
                self.assertEqual(left['gold'], right['gold'])
                self.assertEqual(
                    right['predicted'], left['predicted'] + (0 if kind == 'skills' else 2)
                )
        gold = gold_record()
        gold['experiences'][0]['positions'][0]['products'] = []
        for section in ('skills', 'education', 'languages', 'certificates'):
            gold[section] = []
        result['extended'] = {}
        for section in ('products', 'skills', 'education', 'languages', 'certificates'):
            result['extended'][section] = []
        save(self.gold_path, gold)
        save(self.result_path, result)
        empty = compare(self.results, self.gold)['extended']
        self.assertEqual(empty['missing_extended'], 0)
        for kind in EXTENDED_METRICS:
            self.assert_metric(empty[kind], 0, 0, 0)
            self.assert_metric(empty[kind]['core'], 0, 0, 0)

    def test_missing_extended_and_mixed_versions_draft_invalid_results(self):
        result = result_record()
        del result['extended']
        save(self.result_path, result)
        self.assertIsNone(result_extended(self.result_path))
        summary = compare(self.results, self.gold)
        self.assertEqual(summary['extended']['missing_extended'], 1)
        for kind in EXTENDED_METRICS:
            metric = summary['extended'][kind]
            for counts in (metric, metric['core']):
                self.assertEqual(counts['predicted'], 0)
                self.assertEqual(counts['recall'], 0.0)
                self.assertEqual(counts['f1'], 0.0)
        save(self.gold / 'legacy.gold.json', legacy_gold(gold_record()))
        save(self.results / 'legacy.result.json', result_record())
        draft = gold_record()
        draft['status'] = 'DRAFT'
        save(self.gold / 'draft.gold.json', draft)
        save(self.results / 'draft.result.json', result_record())
        save(self.gold / 'missing.gold.json', gold_record())
        save(self.gold / 'invalid.gold.json', gold_record())
        invalid_result = dict(result_record(), extended={'products': False})
        save(self.results / 'invalid.result.json', invalid_result)
        mixed = compare(self.results, self.gold)
        self.assertEqual(mixed['compared'], 3)
        expected_extended = deepcopy(summary['extended'])
        expected_extended.update(compared=2, invalid_extended=1)
        for kind in EXTENDED_METRICS:
            for counts in (expected_extended[kind], expected_extended[kind]['core']):
                counts['gold'] *= 2
        self.assertEqual(mixed['extended'], expected_extended)
        self.assertEqual(mixed['skipped_draft'], 1)
        self.assertEqual(mixed['missing_results'], 1)
        self.assertEqual(mixed['invalid_results'], 0)
        draft['status'] = 'DRAFT'
        save(self.gold_path, draft)
        save(self.gold / 'missing.gold.json', draft)
        save(self.gold / 'invalid.gold.json', draft)
        self.assertNotIn('extended', compare(self.results, self.gold))

    def test_invalid_extended_keeps_all_legacy_metrics_equal_to_gold_v2(self):
        save(self.result_path, dict(result_record(), extended={'products': False}))
        actual = compare(self.results, self.gold)
        extended = actual.pop('extended')
        self.assertEqual(extended['compared'], 1)
        self.assertEqual(extended['invalid_extended'], 1)
        self.assertEqual(extended['missing_extended'], 0)
        for kind in EXTENDED_METRICS:
            for counts in (extended[kind], extended[kind]['core']):
                self.assertEqual(counts['predicted'], 0)
                self.assertEqual(counts['recall'], 0.0)
        save(self.gold_path, legacy_gold(gold_record()))
        self.assertEqual(actual, compare(self.results, self.gold))

    def test_products_without_client_or_domain_and_distinct_other_domains(self):
        for blank in ('', '  ', None):
            with self.subTest(blank=blank):
                result = result_record()
                for product in result['extended']['products']:
                    product.update(client=blank, domain=blank)
                save(self.result_path, result)
                extended = compare(self.results, self.gold)['extended']
                self.assertEqual(extended['products.name']['predicted'], 4)
                for kind in ('products.client', 'products.domain'):
                    for counts in (extended[kind], extended[kind]['core']):
                        self.assertEqual(counts['predicted'], 0)
                        self.assertEqual(counts['matched'], 0)
        gold = gold_record()
        products = gold['experiences'][0]['positions'][0]['products']
        products[:] = [dict(products[0], domain='Khác: X')]
        result = result_record()
        result['extended']['products'] = [dict(result['extended']['products'][0], domain='Khác: Y')]
        save(self.gold_path, gold)
        save(self.result_path, result)
        extended = compare(self.results, self.gold)['extended']
        self.assertEqual(extended['products.name']['matched'], 1)
        for counts in (extended['products.domain'], extended['products.domain']['core']):
            self.assert_metric(counts, 0, 1, 1)

    def test_bench_aggregation_recomputes_scores_across_repeats(self):
        first = compare(self.results, self.gold)
        result = result_record()
        del result['extended']
        save(self.result_path, result)
        second = compare(self.results, self.gold)
        run = dict(files=1, ok=1, llm_calls=1, issues={}, errors={})
        metrics = _aggregate([run, run], [first, second], [2, 2])
        self.assertEqual(metrics['extended.compared'], 2)
        self.assertEqual(metrics['extended.missing_extended'], 1)
        self.assertEqual(metrics['extended.skills.core.matched'], 2)
        self.assertEqual(metrics['extended.skills.core.precision'], 2 / 3)
        self.assertEqual(metrics['extended.skills.core.recall'], 2 / 6)
        self.assertEqual(metrics['extended.skills.core.f1'], 4 / 9)

    def test_cache_ratio_missing_zero_and_unmeasured_prompt_tokens(self):
        run = dict(files=1, ok=1, llm_calls=1, issues={}, errors={})
        self.assertIsNone(_aggregate([run], [{}], [])['cache_hit_ratio'])
        run['llm_metrics'] = {'cached_input_tokens': dict(count=1, total=0)}
        self.assertIsNone(_aggregate([run], [{}], [])['cache_hit_ratio'])
        run['llm_metrics']['prompt_tokens'] = dict(count=1, total=1000)
        self.assertEqual(_aggregate([run], [{}], [])['cache_hit_ratio'], 0.0)
        run['llm_metrics']['cached_input_tokens'] = dict(count=1, total=2000)
        self.assertEqual(_aggregate([run], [{}], [])['cache_hit_ratio'], 1.0)

    def test_cache_ratio_uses_each_providers_usage_convention(self):
        for provider_type, name, body in (
            (
                AnthropicProvider,
                'anthropic',
                {
                    'stop_reason': 'end_turn',
                    'content': [dict(type='text', text='{}')],
                    'usage': dict(
                        input_tokens=100,
                        output_tokens=1,
                        cache_read_input_tokens=300,
                        cache_creation_input_tokens=0,
                    ),
                },
            ),
            (
                OpenAIProvider,
                'openai',
                {
                    'status': 'completed',
                    'output': [dict(type='message', content=[dict(type='output_text', text='{}')])],
                    'usage': dict(
                        input_tokens=400,
                        output_tokens=1,
                        input_tokens_details={'cached_tokens': 300},
                    ),
                },
            ),
        ):
            with self.subTest(provider=name):
                opener = Mock()
                opener.open.return_value = io.BytesIO(json.dumps(body).encode())
                provider = provider_type('invented-model', api_key='invented-key', _opener=opener)
                provider.generate('Invented usage fixture', whole_schema_v3(True))
                usage = provider.last_metrics
                run = dict(
                    files=1,
                    ok=1,
                    llm_calls=1,
                    issues={},
                    errors={},
                    llm_metrics={
                        key: dict(count=1, total=usage[key])
                        for key in ('prompt_tokens', 'cached_input_tokens', 'cache_write_tokens')
                        if key in usage
                    },
                )
                self.assertEqual(
                    _aggregate([run], [{}], [], provider=name)['cache_hit_ratio'], 0.75
                )
                if name == 'anthropic':
                    run['llm_metrics']['cache_write_tokens']['total'] = 100
                    self.assertEqual(
                        _aggregate([run], [{}], [], provider=name)['cache_hit_ratio'], 0.6
                    )

    def test_bench_v3_allowlist_metrics_cache_per_config_and_private_stdout(self):
        self.assertIn('CVC_LLM_EXTRACTION', BENCH_ENV_KEYS)
        source = self.root / 'ocr'
        source.mkdir()
        repo = self.root / 'repo'
        repo.mkdir()
        text = '\n'.join(
            (
                'Invented Coral Finch',
                'Experience',
                COMPANY,
                TITLE,
                '2020 - 2022',
                'Glass Engine for Imagined Partner',
                'Skills',
                'Signal Fabric',
                'Education',
                'Fable Academy Orbit Degree',
                'Languages',
                'Fable Tongue Advanced',
                'Certificates',
                'Orbit Safety Fable Council 2021',
            )
        )
        save(source / 'invented.json', {'pages': [dict(page_number=1, status='ok', raw_text=text)]})
        response = {
            'personal': dict.fromkeys((*PERSONAL_FIELDS, 'summary')),
            'experiences': [
                dict(
                    title=TITLE,
                    company=COMPANY,
                    start='2020',
                    end='2022',
                    ongoing=False,
                    quotes=dict(title=TITLE, company=COMPANY, period='2020 - 2022'),
                    products=[
                        dict(
                            name='Glass Engine',
                            client='Imagined Partner',
                            domain=DOMAINS_V0[0],
                            quote='Glass Engine for Imagined Partner',
                        )
                    ],
                )
            ],
            'skills': [dict(name='Signal Fabric', quote='Signal Fabric')],
            'education': [
                dict(
                    school='Fable Academy',
                    degree='Orbit Degree',
                    major='',
                    start='',
                    end='',
                    quote='Fable Academy Orbit Degree',
                )
            ],
            'languages': [
                dict(language='Fable Tongue', level='Advanced', quote='Fable Tongue Advanced')
            ],
            'certificates': [
                dict(
                    name='Orbit Safety',
                    issuer='Fable Council',
                    year='2021',
                    quote='Orbit Safety Fable Council 2021',
                )
            ],
        }
        response['personal']['fullName'] = dict(
            value='Invented Coral Finch', quote='Invented Coral Finch'
        )
        gold = gold_record()
        gold['personal'] = dict.fromkeys(PERSONAL_FIELDS)
        gold['personal']['fullName'] = 'Invented Coral Finch'
        company = gold['experiences'][0]
        company.update(start='2020', end='2022')
        company['positions'][0]['products'] = [
            dict(name='Glass Engine', client='Imagined Partner', domain=DOMAINS_V0[0])
        ]
        gold['skills'] = ['Signal Fabric']
        gold['education'] = [dict(gold['education'][0], start=None, end=None)]
        gold['languages'] = gold['languages'][:1]
        gold['certificates'] = gold['certificates'][:1]
        save(self.gold_path, gold)
        configs, providers = [], []
        for name in ('base', 'candidate', 'unmeasured'):
            path = self.root / (name + '.env')
            path.write_text(
                'CVC_LLM_PROVIDER=ollama\n'
                f'CVC_LLM_MODEL={name}\n'
                'CVC_LLM_EXTRACTION=v3\n'
                'CVC_LLM_PROMPT_RULES=v4\n'
                'CVC_LLM_MODE=whole\n'
                'CVC_LLM_EVIDENCE=quote\n'
                'CVC_LLM_NAME_STYLE=clean\n',
                encoding='utf-8',
            )
            self.assertEqual(load_bench_config(path, {}).extraction, 'v3')
            configs.append(f'{name}={path}')

        def factory(config):
            self.assertEqual(config.extraction, 'v3')
            usage = {'prompt_tokens': 1000, 'output_tokens': 100}
            if config.model != 'unmeasured':
                usage['cached_input_tokens'] = 750 if config.model == 'base' else 500
            provider = FakeProvider(
                [response, {'personal': response['personal']}] * 3,
                metrics=usage,
                extraction_config=config,
            )
            providers.append(provider)
            return provider

        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            report = run_bench(
                source,
                self.gold,
                self.root / 'bench',
                configs,
                provider_factory=factory,
                repeat=2,
                warmup=1,
                environ={},
                repo_root=repo,
            )
            print_bench(report)
        for row, ratio in zip(report['configurations'], (0.75, 0.5)):
            metrics = row['metrics']
            self.assertEqual(metrics['extended.compared'], 2)
            self.assertEqual(metrics['extended.missing_extended'], 0)
            self.assertEqual(metrics['cached_input_tokens.count'], 4)
            self.assertEqual(metrics['cached_input_tokens.total'], 4000 * ratio)
            self.assertEqual(metrics['cache_hit_ratio'], ratio)
            for kind in EXTENDED_METRICS:
                for level in ('', '.core'):
                    prefix = f'extended.{kind}{level}.'
                    self.assertEqual(metrics[prefix + 'matched'], 2)
                    self.assertEqual(metrics[prefix + 'f1'], 1.0)
                    self.assertIn(prefix + 'f1', out.getvalue())
            result = json.loads(
                (self.root / 'bench' / row['name'] / 'r1' / 'invented.result.json').read_text(
                    encoding='utf-8'
                )
            )
            self.assertIn('extended', result)
            self.assertEqual(len(result['extended']['products']), 1)
        self.assertEqual(report['configurations'][1]['delta']['cache_hit_ratio'], -0.25)
        unmeasured = report['configurations'][2]
        self.assertIsNone(unmeasured['metrics']['cache_hit_ratio'])
        self.assertIsNone(unmeasured['delta']['cache_hit_ratio'])
        self.assertEqual([len(provider.calls) for provider in providers], [6, 6, 6])
        cache_row = next(
            line for line in out.getvalue().splitlines() if line.startswith('cache_hit_ratio\t')
        )
        self.assertEqual(cache_row.split('\t')[-4:], ['-', '-', '-', '-'])
        with redirect_stdout(out), redirect_stderr(err):
            reversed_report = run_bench(
                source,
                self.gold,
                self.root / 'bench-unmeasured-baseline',
                [configs[2], configs[0]],
                provider_factory=factory,
                environ={},
                repo_root=repo,
            )
        self.assertIsNone(reversed_report['configurations'][0]['metrics']['cache_hit_ratio'])
        self.assertEqual(reversed_report['configurations'][1]['metrics']['cache_hit_ratio'], 0.75)
        for row in reversed_report['configurations']:
            self.assertIsNone(row['delta']['cache_hit_ratio'])
        self.assertEqual(err.getvalue(), '')
        for value in (
            *text.splitlines(),
            DOMAINS_V0[0],
            EVIDENCE,
            ISSUE,
            str(source),
            'invented.json',
        ):
            self.assertNotIn(value, out.getvalue())

    def test_v3_openai_opener_usage_keeps_cached_tokens(self):
        body = {
            'status': 'completed',
            'output': [dict(type='message', content=[dict(type='output_text', text='{}')])],
            'usage': {
                'input_tokens': 2000,
                'output_tokens': 25,
                'input_tokens_details': {'cached_tokens': 1500},
            },
        }
        opener = Mock()
        opener.open.return_value = io.BytesIO(json.dumps(body).encode())
        config = LlmConfig(
            provider='openai',
            model='invented-model',
            base_url='',
            timeout_s=120,
            max_blocks=20,
            temperature=0,
            think=False,
            num_ctx=None,
            extraction='v3',
            prompt_rules='v4',
            mode='whole',
            name_style='clean',
            api_key='invented-key',
        )

        # Route the real factory to an offline transport, including the v3 token default.
        def offline_provider(*args, **kwargs):
            return OpenAIProvider(*args, **kwargs, _opener=opener)

        with patch('cv_compass_llm.cli.OpenAIProvider', side_effect=offline_provider):
            provider = create_provider(config)
        prompt = build_whole_prompt(
            'Invented CV', name_style='clean', prompt_rules='v4', extraction='v3'
        )
        provider.generate(prompt, whole_schema_v3(True))
        self.assertEqual(provider.last_metrics['cached_input_tokens'], 1500)
        request = json.loads(opener.open.call_args.args[0].data)
        self.assertIn('prompt_cache_key', request)
        self.assertEqual(request['max_output_tokens'], 6000)


if __name__ == '__main__':
    unittest.main()
