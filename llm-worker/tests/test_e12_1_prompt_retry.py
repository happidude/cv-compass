"""E12.1 acceptance with invented in-memory records and offline providers."""

import hashlib
import io
import unittest
from collections import Counter
from contextlib import redirect_stdout
from dataclasses import replace
from types import SimpleNamespace
from unittest.mock import patch

from test_o4_quick_wins import settings
from test_pull import Backend, backend_server
from test_pull import config as pull_config

from cv_compass_llm.compare import (
    _finish_extended,
    _score_extended,
    core_product,
    core_school,
    extended_keys,
)
from cv_compass_llm.ocr_input import Document, Page
from cv_compass_llm.pipeline import extract
from cv_compass_llm.prompts import EXTENDED_INSTRUCTIONS_V3, build_whole_prompt, prompt_version
from cv_compass_llm.providers import FakeProvider, ProviderError
from cv_compass_llm.pull import _ObservedProvider, run_pull
from cv_compass_llm.schema import PERSONAL_SCHEMA, Issue

HEADINGS = (
    'Skills',
    'Key Skills',
    'Core Skills',
    'Core Expertise',
    'Core Competencies',
    'Competencies',
    'Areas of Expertise',
    'Technical Skills',
    'Computer Skills',
    'Soft Skills',
    'Kỹ năng',
    'Kỹ năng mềm',
    'Tin học',
    'Năng lực',
)
EXAMPLES = (
    'Managed sales of Lotus Grip / Lotus Cargo water filters for hotels',
    'Led the Bluefin CRM rollout project',
    'Responsible for term life and critical illness plans',
    'Fictional Corp is famous for Moonbix biscuits',
    'Organized the year-end party for staff',
    'Bachelor of Lantern Engineering',
)
OLD_EXAMPLES = (
    'Lotus Pay',
    'Bluefin Mutual Bank',
    'Moonstone Atlas',
    'Cloudberry Technical College',
    'Lantern Safety Workshop',
    'Fable Training Guild',
)
SOURCE = '\n'.join(
    ['Experience']
    + [f'Imagined Role {index}\nImagined Quasar Works {index}\n2020 - 2022' for index in range(5)]
    + ['Skills\nAural Weaving\nPrism Tuning']
)
DOCUMENT = Document((Page(1, 'ok', SOURCE),))
HEADER = {'personal': dict.fromkeys(('fullName', 'gender', 'location', 'dateOfBirth', 'summary'))}


def response(lost, count=5, *, v3=False, skill='Aural Weaving'):
    data = {'experiences': []}
    for index in range(count):
        item = dict(
            title=f'Imagined Role {index}',
            company=f'Imagined Quasar Works {index}',
            start='1997' if index < lost else '2020',
            end='2022',
            ongoing=False,
            quotes=dict(
                title=f'Imagined Role {index}',
                company=f'Imagined Quasar Works {index}',
                period='2020 - 2022',
            ),
        )
        if v3:
            item['products'] = []
        data['experiences'].append(item)
    if v3:
        data.update(
            skills=[dict(name=skill, quote=skill)], education=[], languages=[], certificates=[]
        )
    return data


def empty_extended(**sections):
    return dict(products=[], skills=[], education=[], languages=[], certificates=[]) | sections


def score(reference, predicted):
    summary = {}
    _score_extended(summary, reference, predicted)
    _finish_extended(summary)
    return summary['extended']


class PromptTests(unittest.TestCase):
    def test_v3_snapshot(self):
        prompt = build_whole_prompt(
            'Invented fixed E12.1 fixture', extraction='v3', name_style='clean', prompt_rules='v4'
        )
        self.assertEqual(
            hashlib.sha256(prompt.encode('utf-8')).hexdigest(),
            '0e4fcdcffb48d299929e66e94dce48f7e8fc2d6c90a96e15286b60890aee966a',
        )

    def test_approved_rules_examples_and_version(self):
        for value in (
            *HEADINGS,
            *EXAMPLES,
            'HR Manager',
            'company introduction',
            'internal employee events',
            'training topics',
            'factories or locations',
            'generic office tools',
            'degree',
            'major',
        ):
            with self.subTest(rule=value):
                self.assertIn(value, EXTENDED_INSTRUCTIONS_V3)
        for value in OLD_EXAMPLES:
            self.assertNotIn(value, EXTENDED_INSTRUCTIONS_V3)
        self.assertIn('All examples below are entirely fictional', EXTENDED_INSTRUCTIONS_V3)
        self.assertEqual(EXTENDED_INSTRUCTIONS_V3.count(' -> '), 6)
        self.assertTrue(
            prompt_version(
                'whole', settings(extraction='v3', prompt_rules='v4', name_style='clean')
            ).endswith('-r4-x3.1')
        )


class DateRetryTests(unittest.TestCase):
    def run_extract(self, first, second=None, *, metrics=None, **options):
        responses = [first] + ([] if second is None else [second]) + [HEADER]
        provider = FakeProvider(responses, metrics=metrics)
        raw, progress = [], []
        config = settings(
            mode='whole',
            whole_personal=False,
            dates='v3',
            prompt_rules='v4',
            name_style='clean',
            **options,
        )
        result = extract(
            DOCUMENT,
            provider,
            mode='whole',
            config=config,
            on_raw=raw.append,
            on_block=lambda *row: progress.append(row),
        )
        whole = [row for row in raw if row['call'] == 'whole']
        self.assertEqual(len(progress), 2)
        self.assertEqual([row[:2] for row in progress], [(1, 2), (2, 2)])
        self.assertEqual(len(provider.calls), len(raw))
        if len(whole) == 2:
            self.assertEqual(provider.calls[0], provider.calls[1])
            self.assertEqual(provider.prompts[0], provider.prompts[1])
            self.assertEqual(
                [issue for issue in result.issues if issue.code == 'DATE_RETRY'],
                [Issue('DATE_RETRY', None)],
            )
        else:
            self.assertNotIn(Issue('DATE_RETRY'), result.issues)
        return result, whole

    def test_better_retry_replaces_dates_errors_and_truncation(self):
        result, calls = self.run_extract(
            response(4), response(0), metrics=[{'done_reason': 'length'}, {}, {}]
        )
        self.assertEqual(len(calls), 2)
        self.assertEqual(len(result.experiences), 5)
        self.assertTrue(all(item.start == '2020' for item in result.experiences))
        self.assertNotIn(Issue('OUTPUT_TRUNCATED', 'experiences'), result.issues)
        self.assertFalse(any(issue.code == 'QUOTE_NOT_FOUND' for issue in result.issues))

    def test_below_threshold_or_too_few_positions(self):
        for lost, count in ((1, 5), (2, 2)):
            with self.subTest(lost=lost, count=count):
                result, calls = self.run_extract(response(lost, count))
                self.assertEqual(len(calls), 1)
                self.assertEqual(sum(item.start is None for item in result.experiences), lost)

    def test_exactly_half_lost_retries_once(self):
        result, calls = self.run_extract(response(2, 4), response(0, 4))
        self.assertEqual(len(calls), 2)
        self.assertEqual(len(result.experiences), 4)
        self.assertTrue(all(item.start == '2020' for item in result.experiences))

    def test_worse_tie_and_always_bad_keep_first(self):
        for lost in (4, 3):
            with self.subTest(retry_lost=lost):
                result, calls = self.run_extract(
                    response(3), response(lost), metrics=[{}, {'done_reason': 'length'}, {}]
                )
                self.assertEqual(len(calls), 2)
                self.assertEqual(sum(item.start is None for item in result.experiences), 3)
                self.assertNotIn(Issue('OUTPUT_TRUNCATED', 'experiences'), result.issues)

    def test_failed_retry_keeps_first_without_provider_or_json_error(self):
        for failed in (ProviderError('API_TIMEOUT'), '{', {'experiences': 'invalid'}):
            with self.subTest(failure=type(failed).__name__):
                result, calls = self.run_extract(
                    response(4), failed, metrics=[{'done_reason': 'length'}, {}, {}]
                )
                self.assertEqual(len(calls), 2)
                self.assertEqual(sum(item.start is None for item in result.experiences), 4)
                self.assertIn(Issue('OUTPUT_TRUNCATED', 'experiences'), result.issues)
                self.assertFalse(
                    any(
                        issue.code in ('PROVIDER_ERROR', 'LLM_INVALID_JSON')
                        for issue in result.issues
                    )
                )

    def test_v3_replaces_extended_from_selected_call(self):
        result, calls = self.run_extract(
            response(4, v3=True),
            response(0, v3=True, skill='Prism Tuning'),
            extraction='v3',
            metrics=[{}, {'done_reason': 'length'}, {}],
        )
        self.assertEqual(len(calls), 2)
        self.assertEqual([item.name for item in result.extended.skills], ['Prism Tuning'])
        self.assertIn(Issue('OUTPUT_TRUNCATED', 'experiences'), result.issues)

    def test_retry_with_fewer_positions_keeps_first(self):
        result, calls = self.run_extract(response(4), response(0, 4))
        self.assertEqual(len(calls), 2)
        self.assertEqual(len(result.experiences), 5)
        self.assertEqual(sum(item.start is not None for item in result.experiences), 1)
        self.assertEqual(result.issues.count(Issue('QUOTE_NOT_FOUND', 'start')), 4)

    def test_retry_losing_dates_through_other_issues_keeps_first(self):
        for code, field in (('QUOTE_NOT_FOUND', 'period'), ('INVALID_DATE', 'start')):
            with self.subTest(code=code, field=field):
                retry = response(0)
                for item in retry['experiences'][:4]:
                    if field == 'period':
                        item['quotes']['period'] = 'Imagined missing date range'
                    else:
                        item['start'] = 'invalid-date'
                result, calls = self.run_extract(response(4), retry)
                self.assertEqual(len(calls), 2)
                self.assertEqual(len(result.experiences), 5)
                self.assertEqual(sum(item.start is not None for item in result.experiences), 1)
                self.assertEqual(result.issues.count(Issue('QUOTE_NOT_FOUND', 'start')), 4)
                self.assertNotIn(Issue(code, field), result.issues)

    def test_failed_observed_retry_preserves_first_and_allows_personal(self):
        name = 'Imagined Solis Person'
        document = Document((Page(1, 'ok', name + '\n' + SOURCE),))
        header = {'personal': {**HEADER['personal'], 'fullName': {'value': name, 'quote': name}}}
        for code in ('PROVIDER_TIMEOUT', 'OLLAMA_HTTP_500'):
            with self.subTest(code=code):
                provider = FakeProvider([response(4), ProviderError(code), header])
                observed = _ObservedProvider(
                    provider, SimpleNamespace(lost=False, outcome_started=False)
                )
                result = extract(
                    document,
                    observed,
                    mode='whole',
                    config=settings(
                        mode='whole', whole_personal=False, dates='v3', prompt_rules='v4'
                    ),
                )
                self.assertIsNone(observed.failure)
                self.assertEqual(len(provider.calls), 3)
                self.assertEqual(provider.calls[2][0], PERSONAL_SCHEMA)
                self.assertTrue(any(field.key == 'fullName' for field in result.fields))
                self.assertEqual(len(result.experiences), 5)
                self.assertEqual(sum(item.start is not None for item in result.experiences), 1)
                self.assertEqual(result.issues.count(Issue('QUOTE_NOT_FOUND', 'start')), 4)
                self.assertEqual(result.issues.count(Issue('DATE_RETRY')), 1)
                self.assertFalse(any(issue.code == 'PROVIDER_ERROR' for issue in result.issues))

    def test_pull_reports_date_retry_and_accepts_first_after_retry_error(self):
        backend = Backend()
        backend.input = {'pages': [{'page': 1, 'raw_text': SOURCE}]}
        provider = FakeProvider([response(4), ProviderError('PROVIDER_TIMEOUT'), HEADER])
        with (
            backend_server(backend) as url,
            redirect_stdout(io.StringIO()),
            patch('cv_compass_llm.pull.event') as event,
        ):
            config = replace(
                pull_config(url),
                llm=settings(mode='whole', whole_personal=False, dates='v3', prompt_rules='v4'),
            )
            self.assertEqual(run_pull(config, provider, once=True), 0)
        self.assertEqual(len(provider.calls), 3)
        self.assertEqual(len(backend.requests('result')), 1)
        self.assertEqual(len(backend.requests('failure')), 0)
        done = next(
            call.kwargs for call in event.call_args_list if call.args[0] == 'extraction_done'
        )
        self.assertIn('DATE_RETRY:1', done['issues'])

    def test_v3_rejected_retry_keeps_first_extended(self):
        result, calls = self.run_extract(
            response(3, v3=True), response(4, v3=True, skill='Prism Tuning'), extraction='v3'
        )
        self.assertEqual(len(calls), 2)
        self.assertEqual([item.name for item in result.extended.skills], ['Aural Weaving'])

    def test_invalid_first_call_does_not_retry(self):
        for first in ('{', ProviderError('API_TIMEOUT')):
            with self.subTest(failure=type(first).__name__):
                _, calls = self.run_extract(first)
                self.assertEqual(len(calls), 1)

    def test_no_retry_outside_whole_quote_v4(self):
        for rules, evidence, mode in (
            ('v1', 'quote', 'whole'),
            ('v3', 'quote', 'whole'),
            ('v4', 'lines', 'whole'),
            ('v4', 'quote', 'blocks'),
        ):
            with self.subTest(rules=rules, evidence=evidence, mode=mode):
                data = response(4)
                if evidence == 'lines':
                    data = {
                        'experiences': [
                            dict(
                                title=dict(line=2 + index * 3, value=item['title']),
                                company=dict(line=3 + index * 3, value=item['company']),
                                period=dict(line=4 + index * 3, text='2020 - 2022'),
                                ongoing=False,
                            )
                            for index, item in enumerate(data['experiences'])
                        ]
                    }
                provider = FakeProvider([data] * 20)
                raw = []
                result = extract(
                    DOCUMENT,
                    provider,
                    mode=mode,
                    on_raw=raw.append,
                    config=settings(
                        prompt_rules=rules, evidence=evidence, dates='v3', whole_personal=False
                    ),
                )
                self.assertLessEqual(sum(row['call'] == 'whole' for row in raw), 1)
                self.assertNotIn(Issue('DATE_RETRY'), result.issues)
                self.assertEqual(len(result.experiences), 5)
                if evidence == 'quote':
                    self.assertEqual(sum(item.start is None for item in result.experiences), 4)


class MetricTests(unittest.TestCase):
    def test_product_core_removes_only_generic_suffixes_and_parentheses(self):
        for name in (
            'X project',
            'X (beta)',
            'X SYSTEM project',
            'X dự án hệ thống',
            'X program implementation software',
        ):
            with self.subTest(name=name):
                self.assertEqual(core_product(name), 'x')
                product = dict(
                    company='Imagined Quasar',
                    title='Invented Lead',
                    client='Imagined Client',
                    domain='Khác: Testing',
                )
                predicted = empty_extended(products=[dict(product, name=name)])
                gold = empty_extended(products=[dict(product, name='X')])
                counts = score(gold, predicted)
                for kind in ('products.name', 'products.client', 'products.domain'):
                    self.assertEqual(counts[kind]['matched'], 0)
                    self.assertEqual(counts[kind]['core']['matched'], 1)
        self.assertEqual(core_product('Ecosystem'), 'ecosystem')
        self.assertEqual(core_product('project'), 'project')
        self.assertIsNone(core_product(None))

    def test_school_metric_normalization_and_shape(self):
        for suffix in (' – Branch', ' - Branch', ', Branch', ' (Branch)'):
            with self.subTest(suffix=suffix):
                self.assertEqual(core_school('Quasar College' + suffix), 'quasarcollege')
                counts = score(
                    empty_extended(education=[dict(school='Quasar College', degree=None)]),
                    empty_extended(
                        education=[dict(school='Quasar College' + suffix, degree='Bachelor')]
                    ),
                )['education.school']
                self.assertEqual(counts['matched'], 0)
                self.assertEqual(counts['core']['matched'], 1)
                self.assertEqual(
                    set(counts),
                    {'matched', 'predicted', 'gold', 'precision', 'recall', 'f1', 'core'},
                )
                self.assertEqual(counts['core']['f1'], 1.0)
                self.assertEqual(
                    score(
                        empty_extended(education=[dict(school='Quasar College', degree=None)]),
                        empty_extended(
                            education=[dict(school='Quasar College' + suffix, degree=None)]
                        ),
                    )['education']['core']['matched'],
                    1,
                )
        self.assertEqual(
            extended_keys(
                {'education': [dict(school=' QUASAR COLLEGE ', degree=None)]}, 'education.school'
            ),
            Counter({'quasar college': 1}),
        )
        self.assertIsNone(core_school(None))

    def test_education_core_missing_degree_matches_without_inflating_duplicates(self):
        def education(*degrees):
            return empty_extended(
                education=[dict(school='Quasar College', degree=degree) for degree in degrees]
            )

        for gold, predicted, matched in (
            (education('Bachelor'), education(None), 1),
            (education(None), education('Bachelor'), 1),
            (education('Bachelor'), education('Master'), 0),
            (education(None), education(None, None, None), 1),
            (education('Bachelor', None), education(None, 'Bachelor'), 2),
            (education(None, 'Bachelor'), education('Master', None), 2),
            (education('Bachelor', 'Master', None), education('Bachelor', 'Bachelor', None), 3),
        ):
            with self.subTest(matched=matched):
                counts = score(gold, predicted)['education']
                self.assertEqual(counts['core']['matched'], matched)
                self.assertEqual(counts['core']['predicted'], len(predicted['education']))
                self.assertEqual(counts['core']['gold'], len(gold['education']))

    def test_education_requires_same_school_and_normal_level_keeps_degree(self):
        gold = empty_extended(education=[dict(school='Quasar College', degree='Bachelor')])
        predicted = empty_extended(education=[dict(school='Quasar College', degree=None)])
        counts = score(gold, predicted)['education']
        self.assertEqual(counts['matched'], 0)
        self.assertEqual(counts['core']['matched'], 1)
        predicted['education'][0]['school'] = 'Other Imagined College'
        self.assertEqual(score(gold, predicted)['education']['core']['matched'], 0)


if __name__ == '__main__':
    unittest.main()
