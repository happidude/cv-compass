"""TF-08 acceptance: extraction 'tf' config, schema, prompt and template validation.

All data is fictional; the provider is an in-memory fake.
"""

import hashlib
import json
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from test_e12_b_prompt_cache import send
from test_o4_quick_wins import settings

from cv_compass_llm.cli import create_provider
from cv_compass_llm.config import PullConfigError, load_config, load_pull_config
from cv_compass_llm.ocr_input import Document, Page
from cv_compass_llm.pipeline import extract
from cv_compass_llm.prompts import (
    TEMPLATE_INSTRUCTIONS_TF,
    build_whole_prompt,
    prompt_version,
    split_static_prefix,
)
from cv_compass_llm.providers import FakeProvider
from cv_compass_llm.providers.anthropic_api import AnthropicProvider
from cv_compass_llm.providers.openai_api import OpenAIProvider
from cv_compass_llm.schema import (
    EXPERIENCE_SCHEMA,
    WHOLE_SCHEMA,
    Issue,
    whole_schema_tf,
    whole_schema_v3,
)
from cv_compass_llm.segmenter import Block, Span
from cv_compass_llm.validate_tf import validate_whole_tf
from cv_compass_llm.validate_v3 import validate_whole_v3

OPTIONS = dict(dates='v3', name_trim='on', quote_match='strict', prompt_rules='v4')
HEADER = {'personal': dict.fromkeys(('fullName', 'gender', 'location', 'dateOfBirth', 'summary'))}
OBJECTIVE_1 = 'Mong muốn trở thành chuyên gia dữ liệu hư cấu'
OBJECTIVE_2 = 'và đóng góp cho Công ty Giả Lập trong 3 năm tới'
LINES = {
    'role': 'Kỹ sư Mẫu - Công ty Giả Lập 2019 - 2021',
    'objective_heading': 'Mục tiêu nghề nghiệp',
    'objective_1': OBJECTIVE_1,
    'objective_2': OBJECTIVE_2,
    'hometown': 'Quê quán: Xã Hư Cấu, tỉnh Giả Lập',
    'reference': (
        'Trần Văn Mẫu – Trưởng phòng Kỹ thuật, Công ty Giả Lập (Quản lý trực tiếp) '
        'ĐT: 0900 000 000 Email: mau@example.invalid'
    ),
    'on_request': 'References available upon request',
    'award': 'Nhân viên xuất sắc - Công ty Giả Lập - 2022',
    'training': 'Khóa Phân tích dữ liệu - Trung tâm Hư Cấu',
    'salary_current': 'Lương hiện tại: 15-18 triệu/tháng (net)',
    'salary_expected': 'Thỏa thuận',
}
TEXT = '\n'.join(LINES.values())
SOURCE = TEXT


def block(text=TEXT):
    return Block((Span(1, 0, len(text), text),))


def tf_response(**template):
    data = {
        'experiences': [
            {
                'title': 'Kỹ sư Mẫu',
                'company': 'Công ty Giả Lập',
                'start': '2019',
                'end': '2021',
                'ongoing': False,
                'quotes': {
                    'title': 'Kỹ sư Mẫu',
                    'company': 'Công ty Giả Lập',
                    'period': '2019 - 2021',
                },
                'products': [],
            }
        ],
        'skills': [],
        'education': [],
        'languages': [],
        'certificates': [],
        'objective': [{'quoteStart': OBJECTIVE_1, 'quoteEnd': OBJECTIVE_2}],
        'hometown': {
            'value': 'Xã Hư Cấu, tỉnh Giả Lập',
            'quote': LINES['hometown'],
        },
        'references': [
            {
                'name': 'Trần Văn Mẫu',
                'title': 'Trưởng phòng Kỹ thuật',
                'company': 'Công ty Giả Lập',
                'relation': 'Quản lý trực tiếp',
                'quote': LINES['reference'],
            }
        ],
        'referencesOnRequest': {'quote': ''},
        'achievements': [
            {
                'kind': 'ACHIEVEMENT',
                'name': 'Nhân viên xuất sắc',
                'organization': 'Công ty Giả Lập',
                'year': '2022',
                'quote': LINES['award'],
            },
            {
                'kind': 'TRAINING',
                'name': 'Khóa Phân tích dữ liệu',
                'organization': 'Trung tâm Hư Cấu',
                'year': '',
                'quote': LINES['training'],
            },
        ],
        'salary': {
            'current': {'value': '15-18 triệu/tháng (net)', 'quote': LINES['salary_current']},
            'expected': {'value': 'Thỏa thuận', 'quote': LINES['salary_expected']},
        },
    }
    data.update(template)
    return data


def validate(data, **options):
    return validate_whole_tf(
        json.dumps(data, ensure_ascii=False),
        block(),
        whole_personal=False,
        **OPTIONS,
        **options,
    )


def one_item_per_line(count):
    return '\n'.join(
        ['Kinh nghiệm']
        + [f'Vai trò Mẫu {index}\nCông ty Giả Lập {index}\n2020 - 2022' for index in range(count)]
        + [TEXT]
    )


class ConfigTests(unittest.TestCase):
    def load(self, **options):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'fictional.env'
            path.write_text('', encoding='utf-8')
            env = {'CVC_LLM_PROVIDER': 'ollama', 'CVC_LLM_MODEL': 'fictional-model'}
            return load_config(options, env, path, env_file_explicit=True)

    def test_tf_accepted_with_v3_requirements(self):
        valid = dict(prompt_rules='v4', mode='whole', evidence='quote', name_style='clean')
        self.assertEqual(self.load(extraction='tf', **valid).extraction, 'tf')
        self.assertEqual(self.load(extraction='v3', **valid).extraction, 'v3')
        with self.assertRaisesRegex(ValueError, '^EXTRACTION_V3_REQUIRES_RULES_V4$'):
            self.load(extraction='tf')
        with self.assertRaisesRegex(ValueError, '^INVALID_EXTRACTION$'):
            self.load(extraction='v4')

    def test_prompt_version_suffix(self):
        config = settings(extraction='tf', prompt_rules='v4', name_style='clean')
        self.assertTrue(prompt_version('whole', config).endswith('-r4-x5'))
        self.assertNotIn('x3.1', prompt_version('whole', config))
        v3 = settings(extraction='v3', prompt_rules='v4', name_style='clean')
        self.assertTrue(prompt_version('whole', v3).endswith('-r4-x3.1'))


class SchemaTests(unittest.TestCase):
    def test_tf_keys_and_untouched_older_schemas(self):
        before = json.dumps((WHOLE_SCHEMA, EXPERIENCE_SCHEMA, whole_schema_v3(True)))
        for whole_personal in (True, False):
            schema = whole_schema_tf(whole_personal)
            v3 = whole_schema_v3(whole_personal)
            extra = set(schema['properties']) - set(v3['properties'])
            self.assertEqual(
                extra,
                {
                    'objective',
                    'hometown',
                    'references',
                    'referencesOnRequest',
                    'achievements',
                    'salary',
                },
            )
            self.assertEqual(set(schema['required']), set(schema['properties']))
            kind = schema['properties']['achievements']['items']['properties']['kind']
            self.assertEqual(kind['enum'], ['ACHIEVEMENT', 'TRAINING'])
            self.assertFalse(schema['additionalProperties'])
            for key in v3['properties']:
                self.assertEqual(schema['properties'][key], v3['properties'][key])
        self.assertEqual(
            json.dumps((WHOLE_SCHEMA, EXPERIENCE_SCHEMA, whole_schema_v3(True))), before
        )
        reference = whole_schema_tf(True)['properties']['references']['items']
        self.assertEqual(
            list(reference['properties']), ['name', 'title', 'company', 'relation', 'quote']
        )
        self.assertNotIn('email', reference['properties'])
        self.assertNotIn('phone', reference['properties'])


class PromptTests(unittest.TestCase):
    def build(self, **options):
        return build_whole_prompt(
            'Fictional fixed TF-08 fixture',
            extraction='tf',
            name_style='clean',
            prompt_rules='v4',
            **options,
        )

    def test_tf_prompt_snapshot_and_content(self):
        for whole_personal, expected in (
            (True, 'de9d6126c46ae9c3b11283e235e4f696f9a632f324f08625c581544ce9a68a29'),
            (False, 'd52b9975f595d2f682b1c8b3992134d980d5d054e5c013729d0f48391970af30'),
        ):
            prompt = self.build(whole_personal=whole_personal)
            with self.subTest(whole_personal=whole_personal):
                self.assertEqual(hashlib.sha256(prompt.encode('utf-8')).hexdigest(), expected)
                self.assertNotIn('display-only', prompt)
                self.assertNotIn('never for filtering or ranking', prompt)
                self.assertIn(TEMPLATE_INSTRUCTIONS_TF, prompt)
        self.assertIn(
            'display-only',
            build_whole_prompt('x', extraction='v3', name_style='clean', prompt_rules='v4'),
        )

    def test_labels_present(self):
        for label in (
            'Summary, Profile, Tóm tắt or Giới thiệu bản thân',
            'Objective, Career Objective, Mục tiêu nghề nghiệp or Định hướng nghề nghiệp',
            'at most 8 paragraphs and 6000',
            'Quê quán, Nguyên quán, Quê, Hometown, Native place, Nơi sinh or Place of birth',
            'References, Người tham chiếu or Người giới thiệu',
            'Do not return email addresses or phone numbers',
            'referencesOnRequest',
            'Thành tích, Giải thưởng, Awards or Honors',
            'Đào tạo, Khóa học, Training or Courses',
            'explicitly written',
            'never convert',
            'fictional',
        ):
            with self.subTest(label=label):
                self.assertIn(label, TEMPLATE_INSTRUCTIONS_TF)

    def test_older_prompts_unchanged(self):
        v3 = build_whole_prompt(
            'Invented fixed E12.1 fixture', extraction='v3', name_style='clean', prompt_rules='v4'
        )
        self.assertEqual(
            hashlib.sha256(v3.encode('utf-8')).hexdigest(),
            '0e4fcdcffb48d299929e66e94dce48f7e8fc2d6c90a96e15286b60890aee966a',
        )
        self.assertNotIn('Template fields', v3)


class ValidateTests(unittest.TestCase):
    def template(self, data=None, **options):
        *_, template, issues = validate(data or tf_response(), **options)
        return template, issues

    def test_positive_case(self):
        template, issues = self.template()
        self.assertEqual(issues, ())
        self.assertTrue(template.objective[0].text.startswith(OBJECTIVE_1))
        self.assertTrue(template.objective[-1].text.endswith('trong 3 năm tới'))
        self.assertEqual(template.hometown.value, 'Xã Hư Cấu, tỉnh Giả Lập')
        reference = template.references[0]
        self.assertEqual(reference.name, 'Trần Văn Mẫu')
        self.assertEqual(reference.relation, 'Quản lý trực tiếp')
        self.assertEqual(reference.span.text, LINES['reference'])
        self.assertFalse(hasattr(reference, 'email') or hasattr(reference, 'phone'))
        self.assertTrue(
            all(
                reference.span.start <= item.start and item.end <= reference.span.end
                for item in reference.evidence.values()
            )
        )
        self.assertEqual(
            [(item.kind, item.name, item.year) for item in template.achievements],
            [
                ('ACHIEVEMENT', 'Nhân viên xuất sắc', '2022'),
                ('TRAINING', 'Khóa Phân tích dữ liệu', None),
            ],
        )
        self.assertEqual(template.salary_current.value, '15-18 triệu/tháng (net)')
        self.assertEqual(template.salary_expected.value, 'Thỏa thuận')
        self.assertIsNone(template.references_on_request)
        for source in (template.hometown, template.salary_current):
            self.assertEqual(
                TEXT[source.evidence.start : source.evidence.end], source.evidence.text
            )

    def test_shared_part_matches_v3(self):
        data = tf_response()
        shared = {
            key: value
            for key, value in data.items()
            if key
            not in (
                'objective',
                'hometown',
                'references',
                'referencesOnRequest',
                'achievements',
                'salary',
            )
        }
        expected = validate_whole_v3(
            json.dumps(shared, ensure_ascii=False), block(), whole_personal=False, **OPTIONS
        )
        actual = validate(data)
        self.assertEqual((actual[0], actual[1], actual[2]), expected[:3])

    def test_empty_template_and_on_request(self):
        data = tf_response(
            objective=[],
            hometown={'value': '', 'quote': ''},
            references=[],
            referencesOnRequest={'quote': LINES['on_request']},
            achievements=[],
            salary={'current': {'value': '', 'quote': ''}, 'expected': {'value': '', 'quote': ''}},
        )
        template, issues = self.template(data)
        self.assertEqual(issues, ())
        self.assertIsNone(template.objective)
        self.assertIsNone(template.hometown)
        self.assertEqual(template.references, ())
        self.assertEqual(template.references_on_request.text, LINES['on_request'])
        self.assertIsNone(template.salary_current)

    def test_value_outside_quote_or_quote_missing_dropped(self):
        data = tf_response(
            hometown={'value': 'Tỉnh Khác', 'quote': LINES['hometown']},
            salary={
                'current': {'value': '15-18 triệu/tháng (net)', 'quote': 'Câu không tồn tại'},
                'expected': {'value': 'Thỏa thuận', 'quote': LINES['salary_expected']},
            },
        )
        template, issues = self.template(data)
        self.assertIsNone(template.hometown)
        self.assertIsNone(template.salary_current)
        self.assertEqual(template.salary_expected.value, 'Thỏa thuận')
        self.assertEqual(
            {(issue.code, issue.field) for issue in issues},
            {('QUOTE_NOT_FOUND', 'hometown'), ('QUOTE_NOT_FOUND', 'salary.current')},
        )

    def test_reference_rules(self):
        data = tf_response()
        data['references'][0]['quote'] = 'Người không có trong CV'
        template, issues = self.template(data)
        self.assertEqual(template.references, ())
        self.assertIn(Issue('QUOTE_NOT_FOUND', 'references'), issues)
        data = tf_response()
        data['references'][0]['relation'] = 'Đồng nghiệp'
        template, issues = self.template(data)
        self.assertIsNone(template.references[0].relation)
        self.assertNotIn('relation', template.references[0].evidence)
        self.assertIn(Issue('QUOTE_NOT_FOUND', 'references.relation'), issues)

    def test_reference_spans_and_nameless_items(self):
        data = tf_response()
        base = data['references'][0]
        nameless = dict(base, name='', title='Trưởng phòng Kỹ thuật', company='', relation='')
        empty = dict(base, name='', title='', company='', relation='')
        lost = dict(base, quote='Người không có trong CV')
        data['references'] = [nameless, empty, lost, base]
        template, _ = self.template(data, max_references=2)
        self.assertEqual(len(template.references), 1)
        self.assertIsNone(template.references[0].name)
        self.assertEqual(template.references[0].title, 'Trưởng phòng Kỹ thuật')
        # Spans come from every locatable quote, before filtering and truncation.
        self.assertEqual([span.text for span in template.reference_spans], [LINES['reference']] * 3)

    def test_reference_extra_contact_keys_reject_response(self):
        for key in ('email', 'phone'):
            data = tf_response()
            data['references'][0][key] = 'fictional-value'
            template, issues = self.template(data)
            self.assertIsNone(template)
            self.assertEqual(issues, (Issue('LLM_INVALID_JSON'),))

    def test_unlocatable_references_on_request_is_none(self):
        template, _ = self.template(tf_response(referencesOnRequest={'quote': 'Câu không có'}))
        self.assertIsNone(template.references_on_request)

    def test_year_and_kind_rules(self):
        for year, code in (
            ('1949', 'INVALID_DATE'),
            ('2101', 'INVALID_DATE'),
            ('22', 'INVALID_DATE'),
            ('1950', 'QUOTE_NOT_FOUND'),  # in range but absent from the quote
            ('2100', 'QUOTE_NOT_FOUND'),
        ):
            with self.subTest(year=year):
                data = tf_response()
                data['achievements'][0]['year'] = year
                template, issues = self.template(data)
                self.assertEqual(len(template.achievements), 2)
                self.assertIsNone(template.achievements[0].year)
                self.assertIn(Issue(code, 'achievements.year'), issues)
        data = tf_response()
        data['achievements'][0]['year'] = '2022'
        self.assertEqual(self.template(data)[0].achievements[0].year, '2022')
        data = tf_response()
        data['achievements'][0]['kind'] = 'AWARD'
        template, issues = self.template(data)
        self.assertIsNone(template)
        self.assertEqual(issues, (Issue('LLM_INVALID_JSON'),))

    def test_limits(self):
        data = tf_response()
        data['references'] = data['references'] * 3
        template, issues = self.template(data, max_references=2)
        self.assertEqual(len(template.references), 2)
        self.assertIn(Issue('V3_LIMIT_EXCEEDED', 'references'), issues)
        template, issues = self.template(tf_response(), max_achievements=1)
        self.assertEqual(len(template.achievements), 1)
        self.assertIn(Issue('V3_LIMIT_EXCEEDED', 'achievements'), issues)

    def test_objective_more_than_eight_paragraphs_dropped(self):
        text = '\n'.join(f'Đoạn {index} của mục tiêu hư cấu' for index in range(9))
        items = [
            {'quoteStart': f'Đoạn {index} của mục tiêu', 'quoteEnd': f'{index} của mục tiêu hư cấu'}
            for index in range(9)
        ]
        *_, template, issues = validate_whole_tf(
            json.dumps(tf_response(objective=items), ensure_ascii=False),
            block(text),
            whole_personal=False,
            **OPTIONS,
        )
        self.assertIsNone(template.objective)
        self.assertIn(Issue('V3_LIMIT_EXCEEDED', 'objective'), issues)
        *_, template, issues = validate_whole_tf(
            json.dumps(tf_response(objective=items[:8]), ensure_ascii=False),
            block(text),
            whole_personal=False,
            **OPTIONS,
        )
        self.assertEqual(len(template.objective), 8)

    def test_invalid_json_and_missing_key(self):
        *_, template, issues = validate_whole_tf('not json', block(), whole_personal=False)
        self.assertIsNone(template)
        self.assertEqual(issues, (Issue('LLM_INVALID_JSON'),))
        data = tf_response()
        del data['salary']
        *_, template, issues = validate(data)
        self.assertIsNone(template)
        self.assertEqual(issues, (Issue('LLM_INVALID_JSON'),))


DOCUMENT = Document((Page(1, 'ok', SOURCE),))


class RetryTests(unittest.TestCase):
    def test_accepted_retry_supplies_template(self):
        count = 4
        document = Document((Page(1, 'ok', one_item_per_line(count)),))

        def answer(start, hometown):
            data = tf_response(hometown=hometown)
            data['experiences'] = [
                {
                    'title': f'Vai trò Mẫu {index}',
                    'company': f'Công ty Giả Lập {index}',
                    'start': start,
                    'end': '2022',
                    'ongoing': False,
                    'quotes': {
                        'title': f'Vai trò Mẫu {index}',
                        'company': f'Công ty Giả Lập {index}',
                        'period': '2020 - 2022',
                    },
                    'products': [],
                }
                for index in range(count)
            ]
            return data

        first = answer('1997', {'value': '', 'quote': ''})
        retry = answer('2020', tf_response()['hometown'])
        provider = FakeProvider([first, retry, HEADER])
        config = settings(
            mode='whole',
            whole_personal=False,
            dates='v3',
            prompt_rules='v4',
            name_style='clean',
            extraction='tf',
        )
        result = extract(document, provider, mode='whole', config=config)
        self.assertIn(Issue('DATE_RETRY'), result.issues)
        self.assertTrue(all(item.start == '2020' for item in result.experiences))
        self.assertEqual(result.template.hometown.value, 'Xã Hư Cấu, tỉnh Giả Lập')


class ProviderAndPullTests(unittest.TestCase):
    def test_tf_provider_payloads_cache_and_tokens(self):
        for provider_type in (OpenAIProvider, AnthropicProvider):
            for whole_personal in (True, False):
                config = settings(
                    mode='whole',
                    extraction='tf',
                    dates='v3',
                    prompt_rules='v4',
                    name_style='clean',
                    whole_personal=whole_personal,
                )
                prompt = build_whole_prompt(
                    'Fictional CV text',
                    extraction='tf',
                    name_style='clean',
                    prompt_rules='v4',
                    whole_personal=whole_personal,
                )
                static, data = split_static_prefix(prompt)
                payload = send(provider_type, prompt, whole_schema_tf(whole_personal), config)
                with self.subTest(provider=provider_type.__name__, whole=whole_personal):
                    if provider_type is OpenAIProvider:
                        self.assertEqual(
                            payload['input'],
                            [
                                {'role': 'developer', 'content': static},
                                {'role': 'user', 'content': data},
                            ],
                        )
                        self.assertRegex(payload['prompt_cache_key'], r'^cvc-x3:[0-9a-f]{32}$')
                        v3 = replace(config, extraction='v3')
                        v3_key = send(provider_type, prompt, whole_schema_v3(whole_personal), v3)
                        self.assertNotEqual(payload['prompt_cache_key'], v3_key['prompt_cache_key'])
                    else:
                        content = payload['messages'][0]['content']
                        self.assertEqual([part['text'] for part in content], [static, data])
                        self.assertIn('cache_control', content[0])
        self.assertTrue(prompt_version('whole', config).endswith('-x5'))

    def test_api_factory_default_tokens_for_tf(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'fictional.env'
            path.write_text('', encoding='utf-8')
            env = {'CVC_LLM_PROVIDER': 'ollama', 'CVC_LLM_MODEL': 'fictional-model'}
            baseline = load_config({}, env, path, env_file_explicit=True)
        for provider in ('openai', 'anthropic'):
            config = replace(
                baseline,
                provider=provider,
                extraction='tf',
                api_key='fictional-api-key',
                reasoning_effort='',
            )
            self.assertEqual(create_provider(config).max_output_tokens, 6000)

    def test_pull_config_accepts_tf(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'fictional.env'
            path.write_text('', encoding='utf-8')
            env = {
                'CVC_LLM_PROVIDER': 'ollama',
                'CVC_LLM_MODEL': 'fictional-model',
                'CVC_LLM_BACKEND_URL': 'http://127.0.0.1',
                'CVC_LLM_WORKER_TOKEN': 'fictional_worker_credential_' + 'x' * 32,
                'CVC_LLM_EXTRACTION': 'tf',
            }
            with self.assertRaisesRegex(
                PullConfigError, '^CVC_LLM_EXTRACTION EXTRACTION_V3_REQUIRES_RULES_V4$'
            ):
                load_pull_config(env, path, env_file_explicit=True)
            env.update(
                CVC_LLM_PROMPT_RULES='v4',
                CVC_LLM_MODE='whole',
                CVC_LLM_EVIDENCE='quote',
                CVC_LLM_NAME_STYLE='clean',
            )
            self.assertEqual(
                load_pull_config(env, path, env_file_explicit=True).llm.extraction, 'tf'
            )


class PipelineTests(unittest.TestCase):
    def run_extract(self, extraction, response):
        provider = FakeProvider([response, HEADER])
        config = settings(
            mode='whole',
            whole_personal=False,
            dates='v3',
            prompt_rules='v4',
            name_style='clean',
            extraction=extraction,
        )
        return extract(DOCUMENT, provider, mode='whole', config=config), provider

    def test_tf_result_carries_template(self):
        result, provider = self.run_extract('tf', tf_response())
        self.assertIsNotNone(result.extended)
        self.assertEqual(result.template.hometown.value, 'Xã Hư Cấu, tỉnh Giả Lập')
        self.assertEqual(result.template.references[0].name, 'Trần Văn Mẫu')
        self.assertTrue(result.prompt_version.endswith('-x5'))
        self.assertEqual(provider.calls[0][0], whole_schema_tf(False))
        self.assertNotIn('display-only', provider.prompts[0])
        self.assertIn('template', result.to_dict())
        self.assertEqual(len(result.experiences), 1)

    def test_v3_output_unchanged(self):
        response = {
            key: value
            for key, value in tf_response().items()
            if key
            not in (
                'objective',
                'hometown',
                'references',
                'referencesOnRequest',
                'achievements',
                'salary',
            )
        }
        result, provider = self.run_extract('v3', response)
        self.assertIsNone(result.template)
        self.assertNotIn('template', result.to_dict())
        self.assertEqual(provider.calls[0][0], whole_schema_v3(False))
        self.assertTrue(result.prompt_version.endswith('-x3.1'))
        # A TF-shaped answer is not valid for v3: the strict schema rejects extra keys.
        invalid, _ = self.run_extract('v3', tf_response())
        self.assertIn(Issue('LLM_INVALID_JSON'), invalid.issues)


if __name__ == '__main__':
    unittest.main()
