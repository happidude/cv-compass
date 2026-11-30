"""E12 slice A acceptance using invented records and offline factories only."""

import importlib
import io
import json
import os
import tempfile
import unicodedata
import unittest
from contextlib import redirect_stdout
from copy import deepcopy
from dataclasses import FrozenInstanceError, replace
from itertools import product
from pathlib import Path
from unittest.mock import patch

from cv_compass_llm.cli import create_provider, main
from cv_compass_llm.config import (
    BENCH_ENV_KEYS,
    ENV_KEYS,
    PullConfigError,
    load_config,
    load_pull_config,
)
from cv_compass_llm.providers.anthropic_api import _reduce_schema
from cv_compass_llm.schema import (
    DOMAIN_OTHER_PREFIX,
    DOMAINS_V0,
    EXPERIENCE_SCHEMA,
    WHOLE_SCHEMA,
    Extended,
    ExtractionResult,
    Issue,
    whole_schema_v3,
)
from cv_compass_llm.segmenter import Block, Span
from cv_compass_llm.validate import validate_whole
from cv_compass_llm.validate_v3 import validate_whole_v3

OPTIONS = dict(dates='v3', name_trim='on', quote_match='strict', prompt_rules='v4')
LINES = {
    'person': 'Luma Orin',
    'title': 'Platform Engineer',
    'company': 'Orivex Labs',
    'period': '2020 - 2022',
    'product': 'Nebula Loom for client Velora Guild',
    'skills': 'FluxWeave, fluxweave, Rúnica, Ru\u0301nica',
    'education': 'Asterfell Academy | Bachelor of Starlight | Orbit Systems | 09/2014 - 06/2018',
    'language': 'Lunari | Advanced',
    'certificate': 'Orbit Safety | Vellum Council | 2021',
}
TEXT = '\n'.join(LINES.values())
FIELDS = {
    None,
    'fullName',
    'gender',
    'location',
    'dateOfBirth',
    'summary',
    'title',
    'company',
    'period',
    'ongoing',
    'products',
    'products.name',
    'products.client',
    'products.domain',
    'skills',
    'education',
    'education.school',
    'education.degree',
    'education.major',
    'education.start',
    'education.end',
    'languages',
    'languages.language',
    'languages.level',
    'certificates',
    'certificates.name',
    'certificates.issuer',
    'certificates.year',
}


def source(text=TEXT):
    return Block((Span(3, 71, 71 + len(text), text),))


def legacy_response(whole_personal=True):
    data = {
        'experiences': [
            {
                'title': LINES['title'],
                'company': LINES['company'],
                'start': '2020',
                'end': '2022',
                'ongoing': False,
                'quotes': {key: LINES[key] for key in ('title', 'company', 'period')},
            },
        ],
    }
    if whole_personal:
        data['personal'] = dict.fromkeys(
            ('fullName', 'gender', 'location', 'dateOfBirth', 'summary')
        )
        data['personal']['fullName'] = {'value': LINES['person'], 'quote': LINES['person']}
    return data


def extended_response(whole_personal=True):
    data = legacy_response(whole_personal)
    data['experiences'][0]['products'] = [
        {
            'name': 'Nebula Loom',
            'client': 'Velora Guild',
            'domain': 'Dữ liệu / AI',
            'quote': LINES['product'],
        },
    ]
    data['skills'] = [{'name': 'FluxWeave', 'quote': LINES['skills']}]
    data['education'] = [
        {
            'school': 'Asterfell Academy',
            'degree': 'Bachelor of Starlight',
            'major': 'Orbit Systems',
            'start': '2014-09',
            'end': '2018-06',
            'quote': LINES['education'],
        },
    ]
    data['languages'] = [{'language': 'Lunari', 'level': 'Advanced', 'quote': LINES['language']}]
    data['certificates'] = [
        {
            'name': 'Orbit Safety',
            'issuer': 'Vellum Council',
            'year': '2021',
            'quote': LINES['certificate'],
        },
    ]
    return data


class ExtractionConfigTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name) / 'invented.env'
        self.path.write_text('', encoding='utf-8')
        self.env = {'CVC_LLM_PROVIDER': 'ollama', 'CVC_LLM_MODEL': 'invented-model'}

    def load(self, **options):
        return load_config(options, self.env, self.path, env_file_explicit=True)

    def test_default_blank_v2_and_bench_allowlist(self):
        baseline = self.load()
        self.assertEqual(baseline.extraction, 'v2')
        self.assertEqual(self.load(extraction='v2'), baseline)
        self.assertEqual(self.load(extraction='   '), baseline)
        self.assertIn('CVC_LLM_EXTRACTION', BENCH_ENV_KEYS)
        self.assertEqual(ENV_KEYS['extraction'], 'CVC_LLM_EXTRACTION')

    def test_invalid_and_v3_requirements_in_order(self):
        for options, code in (
            ({'extraction': 'v9'}, 'INVALID_EXTRACTION'),
            ({'extraction': 'v3'}, 'EXTRACTION_V3_REQUIRES_RULES_V4'),
            ({'extraction': 'v3', 'prompt_rules': 'v3'}, 'EXTRACTION_V3_REQUIRES_RULES_V4'),
        ):
            with (
                self.subTest(options=options),
                self.assertRaisesRegex(ValueError, '^' + code + '$'),
            ):
                self.load(**options)
        valid = dict(
            extraction='v3', prompt_rules='v4', mode='whole', evidence='quote', name_style='clean'
        )
        for override in ({'mode': 'blocks'}, {'evidence': 'lines'}, {'name_style': 'raw'}):
            with self.subTest(override=override):
                with self.assertRaisesRegex(
                    ValueError, '^EXTRACTION_V3_REQUIRES_WHOLE_QUOTE_CLEAN$'
                ):
                    self.load(**(valid | override))
        self.assertEqual(self.load(**valid).extraction, 'v3')

    def test_extraction_environment_and_file_precedence(self):
        self.path.write_text('CVC_LLM_EXTRACTION=v3\n', encoding='utf-8')
        valid = dict(prompt_rules='v4', mode='whole', name_style='clean')
        self.assertEqual(self.load(**valid).extraction, 'v3')
        self.env['CVC_LLM_EXTRACTION'] = 'v2'
        self.assertEqual(self.load().extraction, 'v2')
        self.assertEqual(self.load(extraction='v3', **valid).extraction, 'v3')

    def test_pull_validates_requirements_before_provider_and_backend_and_keeps_v2(self):
        env = self.env | {
            'CVC_LLM_BACKEND_URL': 'http://127.0.0.1',
            'CVC_LLM_WORKER_TOKEN': 'invented_worker_credential_' + 'x' * 32,
        }
        for extraction, code in (
            ('v3', 'EXTRACTION_V3_REQUIRES_RULES_V4'),
            ('v9', 'INVALID_EXTRACTION'),
        ):
            rejected = env | {'CVC_LLM_EXTRACTION': extraction}
            with self.subTest(extraction=extraction):
                with self.assertRaisesRegex(PullConfigError, '^CVC_LLM_EXTRACTION ' + code + '$'):
                    load_pull_config(rejected, self.path, env_file_explicit=True)
            out = io.StringIO()
            with (
                patch.dict(os.environ, rejected, clear=True),
                redirect_stdout(out),
                patch('cv_compass_llm.cli.create_provider') as factory,
                patch('cv_compass_llm.cli.run_pull') as pull,
                patch('cv_compass_llm.pull.BackendClient') as backend,
            ):
                self.assertEqual(main(['pull', '--once', '--env-file', str(self.path)]), 2)
            factory.assert_not_called()
            pull.assert_not_called()
            backend.assert_not_called()
            self.assertEqual(out.getvalue(), f'CVC_LLM_EXTRACTION {code}\n')
        baseline = load_pull_config(env, self.path, env_file_explicit=True)
        for extraction in ('v2', ''):
            current = load_pull_config(
                env | {'CVC_LLM_EXTRACTION': extraction}, self.path, env_file_explicit=True
            )
            self.assertEqual(current, baseline)
        with (
            patch.dict(os.environ, env | {'CVC_LLM_EXTRACTION': 'v2'}, clear=True),
            patch('cv_compass_llm.cli.create_provider') as factory,
            patch('cv_compass_llm.cli.run_pull', return_value=0) as pull,
        ):
            self.assertEqual(main(['pull', '--once', '--env-file', str(self.path)]), 0)
        factory.assert_called_once()
        pull.assert_called_once()

    def test_api_factory_defaults_and_explicit_limits(self):
        baseline = self.load()
        for provider in ('openai', 'anthropic'):
            for extraction in ('v2', 'v3'):
                config = replace(
                    baseline,
                    provider=provider,
                    extraction=extraction,
                    api_key='invented-api-key',
                    reasoning_effort='',
                )
                with self.subTest(provider=provider, extraction=extraction):
                    self.assertEqual(
                        create_provider(config).max_output_tokens,
                        6000 if extraction == 'v3' else 4000,
                    )
                    self.assertEqual(
                        create_provider(config, default_max_output_tokens=2000).max_output_tokens,
                        2000,
                    )
                    self.assertEqual(
                        create_provider(replace(config, max_output_tokens=7123)).max_output_tokens,
                        7123,
                    )


class ExtendedValidationTests(unittest.TestCase):
    def validate(self, data=None, block=None, **options):
        result = validate_whole_v3(
            json.dumps(extended_response() if data is None else data),
            source() if block is None else block,
            **(OPTIONS | options),
        )
        self.assertTrue(all(issue.field in FIELDS for issue in result[3]))
        return result

    def test_v2_serialization_has_exact_legacy_structure(self):
        result = ExtractionResult((), (), (), 'invented-version', 'invented-provider')
        expected = {
            'fields': (),
            'experiences': (),
            'issues': (),
            'prompt_version': 'invented-version',
            'provider_name': 'invented-provider',
        }
        self.assertEqual(result.to_dict(), expected)
        self.assertEqual(replace(result, extended=None).to_dict(), expected)
        with self.assertRaises(FrozenInstanceError):
            result.extended = Extended((), (), (), (), ())
        fields, experiences, extended, issues = self.validate()
        encoded = json.loads(
            json.dumps(
                ExtractionResult(
                    fields, experiences, issues, 'invented-v3', 'invented-provider', extended
                ).to_dict()
            )
        )
        self.assertEqual(encoded['extended']['products'][0]['name'], 'Nebula Loom')
        self.assertEqual(encoded['extended']['skills'][0]['name'], 'FluxWeave')

    def test_old_fields_experiences_and_issues_equal_v4(self):
        for whole_personal, quote_match in product((True, False), ('strict', 'tolerant')):
            for variant in ('valid', 'missing', 'relaxed', 'fragments'):
                old = legacy_response(whole_personal)
                if variant == 'missing':
                    old['experiences'][0]['company'] = 'Absent Invented Company'
                    if whole_personal:
                        old['personal']['fullName']['value'] = 'Absent Invented Person'
                elif variant == 'relaxed':
                    old['experiences'][0]['quotes']['title'] = 'Platform—Engineer'
                elif variant == 'fragments':
                    fragment = deepcopy(old['experiences'][0])
                    fragment['title'] = 'Operations'
                    fragment['quotes']['title'] = 'Operations'
                    old['experiences'].append(fragment)
                block = source(TEXT + '\nOperations')
                new = deepcopy(old)
                additions = extended_response(whole_personal)
                for row in new['experiences']:
                    row['products'] = deepcopy(additions['experiences'][0]['products'])
                for section in ('skills', 'education', 'languages', 'certificates'):
                    new[section] = additions[section]
                options = OPTIONS | dict(whole_personal=whole_personal, quote_match=quote_match)
                with self.subTest(personal=whole_personal, quote=quote_match, variant=variant):
                    expected = validate_whole(json.dumps(old), block, **options)
                    fields, experiences, extended, issues = self.validate(new, block, **options)
                    expected_issues = expected[2]
                    if variant == 'fragments':
                        expected_issues += (Issue('PRODUCT_UNLINKED', 'products'),)
                    self.assertEqual(
                        (fields, experiences, issues), (*expected[:2], expected_issues)
                    )
                    self.assertEqual(len(extended.products), len(experiences))
                    self.assertEqual(len(extended.education), 1)

    def test_new_values_and_source_offsets(self):
        _, experiences, extended, issues = self.validate()
        self.assertEqual(issues, ())
        item = extended.products[0]
        self.assertEqual((item.title, item.company), (experiences[0].title, experiences[0].company))
        self.assertEqual(
            (item.name, item.client, item.domain), ('Nebula Loom', 'Velora Guild', 'Dữ liệu / AI')
        )
        self.assertEqual(extended.education[0].start, '2014-09')
        self.assertEqual(extended.education[0].end, '2018-06')
        self.assertEqual(extended.languages[0].level, 'Advanced')
        self.assertEqual(extended.certificates[0].year, '2021')
        for record in (item, *extended.education, *extended.languages, *extended.certificates):
            for evidence in record.evidence.values():
                self.assertEqual(evidence.page, 3)
                self.assertEqual(TEXT[evidence.start - 71 : evidence.end - 71], evidence.text)
        evidence = extended.skills[0].evidence
        self.assertEqual(evidence.start, 71 + TEXT.index(LINES['skills']))
        self.assertEqual(evidence.end, evidence.start + len(LINES['skills']))

    def test_missing_required_values_drop_entries_with_fixed_issues(self):
        for section, key, field in (
            ('products', 'name', 'products.name'),
            ('skills', 'name', 'skills'),
            ('languages', 'language', 'languages.language'),
            ('certificates', 'name', 'certificates.name'),
        ):
            for bad in ('value', 'quote'):
                data = extended_response()
                items = (
                    data['experiences'][0]['products'] if section == 'products' else data[section]
                )
                items[0][key if bad == 'value' else 'quote'] = 'Invented Missing Token'
                with self.subTest(section=section, bad=bad):
                    _, _, extended, issues = self.validate(data)
                    self.assertEqual(getattr(extended, section), ())
                    self.assertEqual(issues, (Issue('QUOTE_NOT_FOUND', field),))

    def test_missing_optional_evidence_keeps_entry(self):
        data = extended_response()
        data['experiences'][0]['products'][0]['client'] = 'Absent Client'
        data['education'][0].update(degree='Absent Degree', major='Absent Major')
        data['languages'][0]['level'] = 'Absent Level'
        data['certificates'][0]['issuer'] = 'Absent Issuer'
        _, _, extended, issues = self.validate(data)
        self.assertIsNone(extended.products[0].client)
        self.assertIsNone(extended.education[0].degree)
        self.assertIsNone(extended.education[0].major)
        self.assertIsNone(extended.languages[0].level)
        self.assertIsNone(extended.certificates[0].issuer)
        self.assertEqual(
            set(issues),
            {
                Issue('QUOTE_NOT_FOUND', key)
                for key in (
                    'products.client',
                    'education.degree',
                    'education.major',
                    'languages.level',
                    'certificates.issuer',
                )
            },
        )

    def test_blank_optional_values_become_none_without_issues(self):
        for blank in ('', ' \t '):
            data = extended_response()
            data['experiences'][0]['products'][0].update(client=blank, domain=blank)
            data['education'][0].update(degree=blank, major=blank, start=blank, end=blank)
            data['languages'][0]['level'] = blank
            data['certificates'][0].update(issuer=blank, year=blank)
            _, _, extended, issues = self.validate(data)
            self.assertEqual(issues, ())
            self.assertIsNone(extended.products[0].client)
            self.assertIsNone(extended.products[0].domain)
            self.assertEqual(
                (
                    extended.education[0].degree,
                    extended.education[0].major,
                    extended.education[0].start,
                    extended.education[0].end,
                ),
                (None,) * 4,
            )
            self.assertIsNone(extended.languages[0].level)
            self.assertIsNone(extended.certificates[0].issuer)
            self.assertIsNone(extended.certificates[0].year)

    def test_blank_required_entries_drop_silently(self):
        for blank in ('', ' \n\t '):
            data = extended_response()
            data['experiences'][0]['products'][0].update(name=blank, client='Missing')
            data['skills'][0]['name'] = blank
            data['education'][0].update(school=blank, degree=blank, major='Missing')
            data['languages'][0].update(language=blank, level='Missing')
            data['certificates'][0].update(name=blank, issuer='Missing')
            _, _, extended, issues = self.validate(data)
            self.assertEqual(issues, ())
            self.assertEqual(extended, Extended((), (), (), (), ()))

    def test_domain_table_nfc_and_other_rules(self):
        self.assertEqual(len(DOMAINS_V0), 26)
        for domain, expected, code in (
            *((label, label, None) for label in DOMAINS_V0),
            (unicodedata.normalize('NFD', 'Ngân hàng'), 'Ngân hàng', None),
            ('  Orbital Weaving  ', 'Khác: Orbital Weaving', 'DOMAIN_NOT_IN_TABLE'),
            ('Khác: X', 'Khác: X', None),
            ('Khác:   X ', 'Khác: X', None),
            ('Khác:', None, 'DOMAIN_INVALID'),
            ('Khác:   ', None, 'DOMAIN_INVALID'),
            ('x' * 40, DOMAIN_OTHER_PREFIX + 'x' * 40, 'DOMAIN_NOT_IN_TABLE'),
            ('x' * 41, None, 'DOMAIN_INVALID'),
            ('Khác: ' + 'x' * 41, None, 'DOMAIN_INVALID'),
            ('Orbital\nWeaving', None, 'DOMAIN_INVALID'),
            ('Khác: A\rB', None, 'DOMAIN_INVALID'),
        ):
            data = extended_response()
            data['experiences'][0]['products'][0]['domain'] = domain
            with self.subTest(domain=domain):
                _, _, extended, issues = self.validate(data)
                self.assertEqual(extended.products[0].domain, expected)
                self.assertEqual(issues, () if code is None else (Issue(code, 'products.domain'),))

    def test_other_prefix_with_table_domain_returns_canonical_label(self):
        for label in DOMAINS_V0:
            data = extended_response()
            data['experiences'][0]['products'][0]['domain'] = DOMAIN_OTHER_PREFIX + label
            with self.subTest(domain=label):
                _, _, extended, issues = self.validate(data)
                self.assertEqual(extended.products[0].domain, label)
                self.assertEqual(issues, ())

    def test_products_require_their_own_validated_parent(self):
        data = extended_response()
        orphan = deepcopy(data['experiences'][0])
        orphan.update(title=None, company=None)
        data['experiences'].insert(0, orphan)
        _, _, extended, issues = self.validate(data)
        self.assertEqual(len(extended.products), 1)
        self.assertEqual(extended.products[0].company, 'Orivex Labs')
        self.assertEqual(
            issues,
            (Issue('EXPERIENCE_WITHOUT_ROLE'), Issue('PRODUCT_UNLINKED', 'products')),
        )

    def test_products_follow_source_positions_after_fragment_filter(self):
        data = extended_response()
        fragment = deepcopy(data['experiences'][0])
        fragment['title'] = 'Operations'
        fragment['quotes']['title'] = 'Operations'
        data['experiences'].insert(0, fragment)
        _, experiences, extended, issues = self.validate(data, source(TEXT + '\nOperations'))
        self.assertEqual([row.title for row in experiences], ['Platform Engineer'])
        self.assertEqual([row.title for row in extended.products], ['Platform Engineer'])
        self.assertEqual(extended.products[0].experience, 0)
        self.assertEqual(
            issues,
            (Issue('TITLE_FRAGMENT_DROPPED', 'title'), Issue('PRODUCT_UNLINKED', 'products')),
        )

    def test_parent_names_are_validated(self):
        data = extended_response()
        data['experiences'][0]['company'] = 'Absent Company'
        _, experiences, extended, issues = self.validate(data)
        self.assertIsNone(extended.products[0].company)
        self.assertEqual(extended.products[0].title, experiences[0].title)
        self.assertEqual(issues, (Issue('QUOTE_NOT_FOUND', 'company'),))

    def test_products_use_trimmed_parent_names(self):
        data = extended_response()
        row = data['experiences'][0]
        row['title'] = 'Position: Platform Engineer'
        row['company'] = 'Company: Orivex Labs'
        row['quotes'].update(title=row['title'], company=row['company'])
        block = source(TEXT + '\n' + row['title'] + '\n' + row['company'])
        _, experiences, extended, issues = self.validate(data, block)
        self.assertEqual(issues, ())
        self.assertEqual(
            (experiences[0].title, experiences[0].company), ('Platform Engineer', 'Orivex Labs')
        )
        self.assertEqual(
            (extended.products[0].title, extended.products[0].company),
            ('Platform Engineer', 'Orivex Labs'),
        )

    def test_skills_deduplicate_nfc_casefold_keep_first_evidence(self):
        data = extended_response()
        data['skills'] = [
            {'name': name, 'quote': LINES['skills']}
            for name in ('FluxWeave', 'fluxweave', 'Rúnica', 'Ru\u0301nica')
        ]
        _, _, extended, issues = self.validate(data)
        self.assertEqual(issues, ())
        self.assertEqual([skill.name for skill in extended.skills], ['FluxWeave', 'Rúnica'])

    def test_education_requires_supported_school_or_degree(self):
        data = extended_response()
        data['education'][0].update(school='Absent School', degree='Absent Degree')
        _, _, extended, issues = self.validate(data)
        self.assertEqual(extended.education, ())
        self.assertEqual(
            issues,
            (
                Issue('QUOTE_NOT_FOUND', 'education.school'),
                Issue('QUOTE_NOT_FOUND', 'education.degree'),
                Issue('EDUCATION_EMPTY', 'education'),
            ),
        )
        data['education'][0]['degree'] = 'Bachelor of Starlight'
        _, _, extended, issues = self.validate(data)
        self.assertIsNone(extended.education[0].school)
        self.assertEqual(extended.education[0].degree, 'Bachelor of Starlight')
        self.assertEqual(issues, (Issue('QUOTE_NOT_FOUND', 'education.school'),))

    def test_education_dates_require_format_and_date_tokens_in_quote(self):
        for key in ('start', 'end'):
            for value, code in (
                ('2014-13', 'INVALID_DATE'),
                ('2014-00', 'INVALID_DATE'),
                ('14', 'INVALID_DATE'),
                ('2014-09-01', 'INVALID_DATE'),
                ('1999', 'QUOTE_NOT_FOUND'),
                ('2014-08', 'QUOTE_NOT_FOUND'),
            ):
                data = extended_response()
                data['education'][0][key] = value
                with self.subTest(key=key, value=value):
                    _, _, extended, issues = self.validate(data)
                    self.assertIsNone(getattr(extended.education[0], key))
                    self.assertEqual(issues, (Issue(code, f'education.{key}'),))
        data = extended_response()
        data['education'][0].update(start='2014', end='2018')
        _, _, extended, issues = self.validate(data)
        self.assertEqual((extended.education[0].start, extended.education[0].end), ('2014', '2018'))
        self.assertEqual(issues, ())
        data['education'][0].update(start='2014', end='')
        data['education'][0]['quote'] = 'Asterfell Academy | item2014suffix'
        data['education'][0].update(degree='', major='')
        _, _, extended, issues = self.validate(
            data, source(TEXT + '\n' + data['education'][0]['quote'])
        )
        self.assertIsNone(extended.education[0].start)
        self.assertEqual(issues, (Issue('QUOTE_NOT_FOUND', 'education.start'),))

    def test_certificate_year_requires_format_and_quote_support(self):
        for year, code in (
            ('21', 'INVALID_DATE'),
            ('2021-01', 'INVALID_DATE'),
            ('1998', 'QUOTE_NOT_FOUND'),
        ):
            data = extended_response()
            data['certificates'][0]['year'] = year
            _, _, extended, issues = self.validate(data)
            self.assertIsNone(extended.certificates[0].year)
            self.assertEqual(issues, (Issue(code, 'certificates.year'),))

    def test_extended_dates_strip_outer_whitespace(self):
        for padding in (' {}', '{} \t', ' \n{}\t '):
            data = extended_response()
            data['education'][0].update(
                start=padding.format('2014-09'), end=padding.format('2018-06')
            )
            data['certificates'][0]['year'] = padding.format('2021')
            with self.subTest(padding=padding):
                _, _, extended, issues = self.validate(data)
                education = extended.education[0]
                certificate = extended.certificates[0]
                self.assertEqual((education.start, education.end), ('2014-09', '2018-06'))
                self.assertEqual(certificate.year, '2021')
                self.assertEqual(education.evidence['start'].text, LINES['education'])
                self.assertEqual(education.evidence['end'].text, LINES['education'])
                self.assertEqual(certificate.evidence['year'].text, LINES['certificate'])
                self.assertEqual(issues, ())

    def test_trimmed_dates_still_require_quote_support(self):
        data = extended_response()
        data['education'][0].update(start=' 1991 ', end=' 1992 ')
        data['certificates'][0]['year'] = ' 1993 '
        _, _, extended, issues = self.validate(data)
        self.assertIsNone(extended.education[0].start)
        self.assertIsNone(extended.education[0].end)
        self.assertIsNone(extended.certificates[0].year)
        self.assertEqual(
            issues,
            (
                Issue('QUOTE_NOT_FOUND', 'education.start'),
                Issue('QUOTE_NOT_FOUND', 'education.end'),
                Issue('QUOTE_NOT_FOUND', 'certificates.year'),
            ),
        )

    def test_extended_fields_stay_strict_with_tolerant_parent_matching(self):
        data = extended_response()
        data['experiences'][0]['products'][0]['quote'] = 'Nebula—Loom for client Velora Guild'
        data['languages'][0]['quote'] = 'Lunari — Advanced'
        _, _, extended, issues = self.validate(data, quote_match='tolerant')
        self.assertEqual(extended.products, ())
        self.assertEqual(extended.languages, ())
        self.assertEqual(
            issues,
            (
                Issue('QUOTE_NOT_FOUND', 'products.name'),
                Issue('QUOTE_NOT_FOUND', 'languages.language'),
            ),
        )

    def test_limits_truncate_raw_items_in_source_order(self):
        data = extended_response()
        data['experiences'][0]['products'] *= 31
        second = deepcopy(data['experiences'][0])
        data['experiences'].append(second)
        data['education'] *= 31
        data['languages'] *= 31
        data['certificates'] *= 31
        names = [f'InventedSkill{index:03}' for index in range(101)]
        text = TEXT + '\n' + ', '.join(names)
        data['skills'] = [{'name': name, 'quote': name} for name in names]
        _, _, extended, issues = self.validate(data, source(text))
        self.assertEqual(len(extended.products), 60)
        self.assertEqual([skill.name for skill in extended.skills], names[:100])
        for key in ('education', 'languages', 'certificates'):
            self.assertEqual(len(getattr(extended, key)), 30)
        self.assertEqual(
            issues,
            tuple(
                Issue('V3_LIMIT_EXCEEDED', field)
                for field in (
                    'products',
                    'products',
                    'skills',
                    'education',
                    'languages',
                    'certificates',
                )
            ),
        )

    def test_invalid_json_and_schema_return_only_fixed_issue(self):
        data = extended_response()
        invalid = [None, '', '{', '{}', json.dumps(data) + ' trailing']
        for mutate in (
            lambda value: value['skills'][0].update(name=None),
            lambda value: value['experiences'][0].pop('products'),
            lambda value: value['education'][0].update(extra='not allowed'),
            lambda value: value.pop('languages'),
        ):
            candidate = deepcopy(data)
            mutate(candidate)
            invalid.append(json.dumps(candidate))
        for text in invalid:
            with self.subTest(text_type=type(text).__name__):
                self.assertEqual(
                    validate_whole_v3(text, source(), **OPTIONS),
                    ((), (), None, (Issue('LLM_INVALID_JSON'),)),
                )


class ExtendedSchemaTests(unittest.TestCase):
    def test_schema_union_budget_and_legacy_immutability(self):
        def unions(node):
            if isinstance(node, dict):
                return int('anyOf' in node or isinstance(node.get('type'), list)) + sum(
                    unions(child) for child in node.values()
                )
            return sum(map(unions, node)) if isinstance(node, list) else 0

        before = json.dumps((WHOLE_SCHEMA, EXPERIENCE_SCHEMA), ensure_ascii=False)
        import cv_compass_llm.validate_v3 as module

        importlib.reload(module)
        for whole_personal, baseline in ((True, WHOLE_SCHEMA), (False, EXPERIENCE_SCHEMA)):
            v3 = whole_schema_v3(whole_personal)
            original = deepcopy(baseline)
            _reduce_schema(v3)
            _reduce_schema(original)
            self.assertEqual(unions(v3), unions(original))
            self.assertLessEqual(unions(v3), 16)
            self.assertEqual(unions(v3), 12 if whole_personal else 7)
        self.assertEqual(json.dumps((WHOLE_SCHEMA, EXPERIENCE_SCHEMA), ensure_ascii=False), before)
        private = whole_schema_v3(True)
        properties = private['properties']['experiences']['items']['properties']
        properties['title']['type'].append('integer')
        self.assertEqual(json.dumps((WHOLE_SCHEMA, EXPERIENCE_SCHEMA), ensure_ascii=False), before)


if __name__ == '__main__':
    unittest.main()
