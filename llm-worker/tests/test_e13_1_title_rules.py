"""E13.1 acceptance with invented text and offline providers only."""

import hashlib
import json
import tempfile
import unicodedata
import unittest
from dataclasses import replace
from itertools import product
from pathlib import Path

from test_a1_clean_names import ENV, L, T, settings
from test_core import block, document, experience, personal, response
from test_o5_lines import line_personal, numbered, position

from cv_compass_llm.config import load_bench_config, load_config
from cv_compass_llm.pipeline import extract
from cv_compass_llm.prompts import (
    BEGIN,
    CLEAN_NAME_INSTRUCTIONS,
    END,
    build_experience_prompt,
    build_lines_prompt,
    build_whole_prompt,
    prompt_version,
)
from cv_compass_llm.providers import FakeProvider
from cv_compass_llm.schema import Issue
from cv_compass_llm.validate import (
    validate_experiences,
    validate_line_experiences,
    validate_period,
    validate_whole,
)

EXAMPLES = (
    ('CTO & Co-founder', 2),
    ('Head of Logistics & Founder of ShopABC.vn', 2),
    ('Trưởng phòng Kinh doanh kiêm Phó giám đốc chi nhánh', 2),
    ('Sales Manager (cum Chief Accountant)', 2),
    ('Plant cum Quality Manager', 1),
    ('Head of Admin & HR', 1),
    ('Giám đốc Tài chính & Đầu tư', 1),
    ('Regional Director – Sales – Key Accounts', 1),
)
FRAGMENTS = (
    'project',
    'projects',
    'operations',
    'operation',
    'sales',
    'marketing',
    'finance',
    'accounting',
    'hr',
    'human resources',
    'admin',
    'administration',
    'business development',
    'logistics',
    'purchasing',
    'procurement',
    'supply chain',
    'it',
    'legal',
    'dự án',
    'vận hành',
    'kinh doanh',
    'tài chính',
    'nhân sự',
    'hành chính',
    'mua hàng',
)
COMPANY = 'Synthetic Organization Z'
PERIOD = '2020 - 2022'


def item(title, company=COMPANY, start='2020', end='2022', ongoing=False, period=PERIOD):
    return experience(title, company, start, end, ongoing, period)


def source(*items):
    return '\n'.join(
        value for row in items for value in row['quotes'].values() if value is not None
    )


class TitlePromptTests(unittest.TestCase):
    def test_v4_hashes_for_four_templates(self):
        cases = (
            (
                build_experience_prompt,
                T,
                {},
                '83e84aeb9afc9526657f3487ad1999cc82f6ce3a160f11ca2c633fbcdacedc88',
            ),
            (
                build_whole_prompt,
                T,
                {},
                '91ef8296b57c342b33686c902b946e483213835a7d327f177dea1446a0c234dd',
            ),
            (
                build_lines_prompt,
                L,
                {},
                '75564e4ef3b05f4d8e452a1c511c5b9b5a1bcfab6e173d5754c6716d4d515b1b',
            ),
            (
                build_lines_prompt,
                L,
                {'whole': True},
                '03a9025908359cea525ef857fa1c3510c3f825733dbb97985fe6c816ae954ea7',
            ),
        )
        for builder, text, options, expected in cases:
            with self.subTest(builder=builder.__name__, options=options):
                prompt = builder(text, prompt_rules='v4', **options)
                self.assertEqual(hashlib.sha256(prompt.encode()).hexdigest(), expected)
                self.assertNotEqual(prompt, builder(text, prompt_rules='v3', **options))

    def test_v4_rules_examples_and_data_in_every_experience_template(self):
        raw = 'Synthetic input\n' + BEGIN + END
        for builder, options in (
            (build_experience_prompt, {}),
            (build_whole_prompt, {}),
            (build_whole_prompt, {'whole_personal': False}),
            (build_lines_prompt, {}),
            (build_lines_prompt, {'whole': True}),
        ):
            for schema_text, style in product((False, True), ('raw', 'clean')):
                with self.subTest(builder=builder.__name__, options=options, style=style):
                    common = dict(schema_text=schema_text, name_style=style, **options)
                    instructions, data = builder(raw, prompt_rules='v4', **common).split(BEGIN, 1)
                    old_instructions, old_data = builder(raw, prompt_rules='v3', **common).split(
                        BEGIN, 1
                    )
                    self.assertEqual(data, old_data)
                    if style == 'clean':
                        legacy_examples = CLEAN_NAME_INSTRUCTIONS.split('Invented examples: ', 1)[1]
                        self.assertNotIn(legacy_examples, instructions)
                        self.assertIn('KEEP short abbreviations/channels.', instructions)
                    for example, count in EXAMPLES:
                        self.assertIn(f'"{example}" -> {count} position', instructions)
                        self.assertNotIn(example, old_instructions)
                    for role_nouns in (
                        'Supervisor, Coordinator, Assistant, Analyst, Partner, Representative, '
                        'Trainee',
                        'Kỹ sư, Trợ lý, Giám sát',
                    ):
                        self.assertIn(role_nouns, instructions)
                        self.assertNotIn(role_nouns, old_instructions)
                    for rule in (
                        'EACH part is a complete standalone job title',
                        'containing a role noun such as',
                        'comma (,), |, /, &, and, kiêm, cum and (cum …)',
                        'Modern Trade Channel',
                        'Kitchen Appliances Category',
                        'Freelance',
                        'Part-time',
                        '"Project", "Operations", "Sales", "Marketing", "Finance"',
                        'employing company or organization',
                        'consulting projects listed as jobs',
                        'association or club offices',
                        'speaker or guest',
                        'internal teaching/training',
                        'volunteering and awards',
                        '"03.2021 -"',
                        'organization, never a description, location or skill',
                        '"X at/of Y", company is Y',
                        'two-column layouts',
                        'summary tables plus details',
                        'each position exactly once',
                    ):
                        self.assertIn(rule, instructions)
                    if builder is build_lines_prompt:
                        self.assertIn('reuse the period {line, text}', instructions)
                        self.assertIn('each title as {line, value}', instructions)
                        self.assertIn(
                            'Copy an open date range such as "03.2021 -" verbatim, '
                            'including the trailing dash.',
                            instructions,
                        )
                        self.assertNotIn(
                            'Exception to the explicit Present marker requirement', instructions
                        )
                        self.assertNotIn('end=null, ongoing=true', instructions)
                    else:
                        self.assertIn(
                            'Exception to the explicit Present marker requirement', instructions
                        )
                        self.assertIn('end=null, ongoing=true', instructions)
        for schema_text, style in product((False, True), ('raw', 'clean')):
            options = dict(personal=True, schema_text=schema_text, name_style=style)
            self.assertEqual(
                build_lines_prompt(L, prompt_rules='v4', **options),
                build_lines_prompt(L, **options),
            )

    def test_version_suffix_and_config_bench_allowlist(self):
        options = settings(name_style='clean', whole_personal=False, prompt_rules='v4')
        self.assertEqual(
            prompt_version('whole', options), 'llm-extraction-prompt/whole-2-clean-xp-r4'
        )
        for mode, evidence, lean, trim in product(
            ('blocks', 'whole'), ('quote', 'lines'), (False, True), (False, True)
        ):
            old = settings(evidence=evidence, prompt_schema_text=not lean, trim_input=trim)
            self.assertEqual(
                prompt_version(mode, replace(old, prompt_rules='v4')),
                prompt_version(mode, old) + '-r4',
            )
        key = 'CVC_LLM_PROMPT_RULES'
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'synthetic.env'
            path.write_text(key + '=v4\n', encoding='utf-8')
            self.assertEqual(load_bench_config(path, ENV).prompt_rules, 'v4')
            self.assertEqual(load_config({}, ENV, path, env_file_explicit=True).prompt_rules, 'v4')
            for invalid in ('v2', 'v5', 'unknown'):
                path.write_text(key + '=' + invalid + '\n', encoding='utf-8')
                with self.assertRaisesRegex(ValueError, '^INVALID_PROMPT_RULES$'):
                    load_bench_config(path, ENV)
                with self.assertRaisesRegex(ValueError, '^INVALID_PROMPT_RULES$'):
                    load_config(
                        {}, ENV | {key: invalid}, None, env_file_explicit=False, _file_values={}
                    )


class OpenRangeTests(unittest.TestCase):
    def test_open_range_infers_ongoing_and_preserves_raw_offsets(self):
        start = '2021-03'
        for ending in ('', '\nNext role', '\n'):
            row = item('COO', start=start, end=None, period='03.2021 -')
            raw = source(row) + ending
            with self.subTest(start=start, ending=ending):
                rows, issues = validate_experiences(
                    response(row), block(raw), dates='v3', prompt_rules='v4'
                )
                self.assertEqual((rows[0].start, rows[0].end, rows[0].ongoing), (start, None, True))
                self.assertEqual(issues, (Issue('ONGOING_FROM_OPEN_RANGE', 'ongoing'),))
                evidence = rows[0].evidence['period']
                self.assertEqual(raw[evidence.start : evidence.end], '03.2021 -')
                _, whole, whole_issues = validate_whole(
                    response(row), block(raw), whole_personal=False, dates='v3', prompt_rules='v4'
                )
                self.assertEqual((whole, whole_issues), (rows, issues))

    def test_open_range_without_start_matches_v3_without_period_or_issue(self):
        row = item('COO', start=None, end=None, period='03.2021 -')
        for ending in ('', '\nNext role', '\n'):
            raw = source(row) + ending
            with self.subTest(ending=ending):
                rows, issues = validate_experiences(
                    response(row), block(raw), dates='v3', prompt_rules='v4'
                )
                self.assertEqual(
                    (rows, issues),
                    validate_experiences(response(row), block(raw), dates='v3', prompt_rules='v3'),
                )
                self.assertEqual((rows[0].start, rows[0].end, rows[0].ongoing), (None, None, False))
                self.assertNotIn('period', rows[0].evidence)
                self.assertEqual(issues, ())

    def test_other_cases_match_v3_exactly(self):
        cases = (
            (item('COO', start='2021-03', end='2022-05', period='03.2021 - 05.2022'), ''),
            (item('COO', start='2021-03', end=None, period='03.2021 -'), ' continuation'),
            (item('COO', start='2021-03', end=None, period='03.2021 -'), '\n05.2022'),
            (item('COO', start='2021-03', end=None, period='03.2021 -'), '\nPresent'),
            (item('COO', start='2021-03', end=None, period='03.2021 -'), '\n- 05.2022'),
            (item('COO', start='2021-03', end=None, period='03.2021'), ''),
            (item('COO', start='2021-03', end='2022', period='03.2021 -'), ''),
            (item('COO', start=None, end=None, period='missing'), ''),
            (item('COO', start=None, end=None, period='03.2021'), ''),
            (item('COO', start='2021-03', end=None, ongoing=True, period='03.2021 -'), ''),
        )
        for row, ending in cases:
            raw = source(row) + ending
            for dates in ('v1', 'v2', 'v3'):
                with self.subTest(row=row, ending=ending, dates=dates):
                    self.assertEqual(
                        validate_experiences(
                            response(row), block(raw), dates=dates, prompt_rules='v4'
                        ),
                        validate_experiences(
                            response(row), block(raw), dates=dates, prompt_rules='v3'
                        ),
                    )
        row = item('COO', start='2021-03', end=None, period='03.2021 -')
        for dates, rules in product(('v1', 'v2', 'v3'), ('v1', 'v3', 'v4')):
            if dates == 'v3' and rules == 'v4':
                continue
            rows, issues = validate_experiences(
                response(row), block(source(row)), dates=dates, prompt_rules=rules
            )
            self.assertFalse(rows[0].ongoing)
            self.assertNotIn(Issue('ONGOING_FROM_OPEN_RANGE', 'ongoing'), issues)

    def test_disabled_open_range_and_line_mode_remain_unchanged(self):
        row = item('COO', start='2021-03', end=None, period='03.2021 -')
        for rules in ('v3', 'v4'):
            issues = []
            period = validate_period(
                row,
                block(source(row)),
                issues,
                dates='v3',
                allow_open_period=False,
                prompt_rules=rules,
            )
            self.assertFalse(period[2])
            self.assertEqual(issues, [])
        row = position(period_text='03.2021 -')
        table = numbered('Engineer\nSynthetic Works\n03.2021 -')
        self.assertEqual(
            validate_line_experiences(response(row), table, dates='v3', prompt_rules='v4'),
            validate_line_experiences(response(row), table, dates='v3', prompt_rules='v3'),
        )


class TitleFragmentTests(unittest.TestCase):
    def validate_rows(self, *items, rules='v4'):
        return validate_experiences(response(*items), block(source(*items)), prompt_rules=rules)

    def test_all_fixed_fragments_drop_with_validated_companion(self):
        for fragment in FRAGMENTS:
            decorated = unicodedata.normalize('NFD', ' ( ' + fragment.upper() + ' ) ')
            decorated = decorated.replace(' ', '  ')
            with self.subTest(fragment=fragment):
                for items in ((item(decorated), item('COO')), (item('COO'), item(decorated))):
                    rows, issues = self.validate_rows(*items)
                    self.assertEqual([row.title for row in rows], ['COO'])
                    self.assertEqual(issues, (Issue('TITLE_FRAGMENT_DROPPED', 'title'),))
                    serialized = json.dumps([vars(issue) for issue in issues], ensure_ascii=False)
                    self.assertNotIn(decorated, serialized)
                    self.assertNotIn(COMPANY, serialized)

    def test_companion_must_share_company_and_nonempty_validated_period(self):
        cases = (
            (item('Project'),),
            (item('COO'),),
            (item('Project'), item('Sales')),
            (item('Project'), item('COO', company='Another Synthetic Organization')),
            (item('Project'), item('COO', start='2021', period='2021 - 2022')),
            (item('Project'), item('COO', end='2023', period='2020 - 2023')),
            (item('Project'), item('COO', end=None, ongoing=True, period='2020 - Present')),
            (
                item('Project', start=None, end=None, period=None),
                item('COO', start=None, end=None, period=None),
            ),
            (item('Project', period='missing'), item('COO', period='missing')),
            (item('Project'), item(None)),
            (item('Project'), item('Invented Unsupported Title')),
        )
        for items in cases:
            raw = source(*items).replace('Invented Unsupported Title', 'Unsupported')
            with self.subTest(items=items):
                self.assertEqual(
                    validate_experiences(response(*items), block(raw), prompt_rules='v4'),
                    validate_experiences(response(*items), block(raw), prompt_rules='v3'),
                )
        for rules in ('v1', 'v3'):
            rows, issues = self.validate_rows(item('Project'), item('COO'), rules=rules)
            self.assertEqual(len(rows), 2)
            self.assertEqual(issues, ())

    def test_company_loose_comparison_none_and_valid_titles(self):
        for company in (None, ' ( SYNTHETIC   ORGANIZATION Z ) '):
            rows, issues = self.validate_rows(
                item('Project', company=None if company is None else COMPANY),
                item('COO', company=company),
            )
            self.assertEqual([row.title for row in rows], ['COO'])
            self.assertEqual(issues, (Issue('TITLE_FRAGMENT_DROPPED', 'title'),))
        for title in ('CEO', 'COO', 'CFO', 'CTO', 'CMO', 'Kế toán', 'Operations Manager'):
            rows, issues = self.validate_rows(item(title), item('COO'))
            self.assertEqual([row.title for row in rows], [title, 'COO'])
            self.assertEqual(issues, ())

    def test_pipeline_filters_in_all_modes_and_keeps_personal_prompts(self):
        raw = 'Synthetic Person\nExperience\nCOO\nProject\n' + COMPANY + '\n' + PERIOD
        for mode, evidence in product(('blocks', 'whole'), ('quote', 'lines')):
            with self.subTest(mode=mode, evidence=evidence):
                if evidence == 'lines':
                    items = [position(3, 5, 6), position(4, 5, 6)]
                    for row, title in zip(items, ('COO', 'Project'), strict=True):
                        row['title']['value'], row['company']['value'] = title, COMPANY
                    pi = line_personal()
                else:
                    items, pi = [item('COO'), item('Project')], personal()
                xp = {'experiences': items}
                responses = [xp, pi] if mode == 'whole' else [pi, xp]
                provider = FakeProvider(responses)
                config = settings(whole_personal=False, evidence=evidence, prompt_rules='v4')
                result = extract(document(raw), provider, mode=mode, config=config)
                self.assertEqual([row.title for row in result.experiences], ['COO'])
                self.assertIn(Issue('TITLE_FRAGMENT_DROPPED', 'title'), result.issues)
                for span in result.experiences[0].evidence.values():
                    self.assertEqual(raw[span.start : span.end], span.text)
                legacy = FakeProvider(responses)
                extract(document(raw), legacy, mode=mode, config=replace(config, prompt_rules='v3'))
                personal_index = 1 if mode == 'whole' else 0
                self.assertEqual(provider.prompts[personal_index], legacy.prompts[personal_index])

    def test_v4_inherits_v3_name_trimming_and_raw_evidence(self):
        title = 'COO – SYNTHETIC ORGANIZATION Z Co., Ltd'
        row = item(title)
        raw = source(row)
        rows, issues = validate_experiences(
            response(row), block(raw), name_trim='on', prompt_rules='v4'
        )
        self.assertEqual([row.title for row in rows], ['COO'])
        self.assertEqual(issues, ())
        self.assertEqual(
            (rows, issues),
            validate_experiences(response(row), block(raw), name_trim='on', prompt_rules='v3'),
        )
        legacy, _ = validate_experiences(
            response(row), block(raw), name_trim='on', prompt_rules='v1'
        )
        self.assertEqual(legacy[0].title, title)
        row = position()
        row['title']['value'], row['company']['value'] = title, COMPANY
        rows, issues = validate_line_experiences(
            response(row), numbered(raw), name_trim='on', prompt_rules='v4'
        )
        self.assertEqual([row.title for row in rows], ['COO'])
        self.assertEqual(issues, ())
        for span in rows[0].evidence.values():
            self.assertEqual(raw[span.start : span.end], span.text)


if __name__ == '__main__':
    unittest.main()
