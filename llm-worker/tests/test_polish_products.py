import hashlib
import json
import unittest

from cv_compass_llm.prompts import (
    EXTENDED_INSTRUCTIONS_V3,
    TEMPLATE_INSTRUCTIONS_TF,
    build_whole_prompt,
)
from cv_compass_llm.pull_payload import V3_WORKER_ISSUES
from cv_compass_llm.schema import Issue
from cv_compass_llm.segmenter import Block, Span
from cv_compass_llm.validate_v3 import GENERIC_PRODUCTS, _fold_name, validate_whole_v3

OPTIONS = dict(dates='v3', name_trim='on', quote_match='strict', prompt_rules='v4')
PAGE1 = (
    'Luma Orin\n'
    'Platform Engineer\nOrivex Labs\n2020 - 2022\nSold Nebula Loom\n'
    'Senior Analyst\nKestrel Works\n2022 - 2023\nSold central products\n'
    'Lead Designer\nMarlow Group\n2023 - 2024'
)
# The third position's description block continues after a page break.
PAGE2 = 'Description of details\nBuilt Harbor Lantern for hotels'
V3_PROMPT_SHA256 = '224bef5d0261a3c58820394c784bb1b99bb641164170045541c78386f4ef88b0'


def experience(title, company, period, products):
    return {
        'title': title,
        'company': company,
        'start': period[:4],
        'end': period[-4:],
        'ongoing': False,
        'quotes': {'title': title, 'company': company, 'period': period},
        'products': [
            {'name': name, 'client': '', 'domain': 'Khác: Thiết bị', 'quote': quote}
            for name, quote in products
        ],
    }


def response(third):
    return {
        'personal': {
            **dict.fromkeys(('fullName', 'gender', 'location', 'dateOfBirth', 'summary')),
            'fullName': {'value': 'Luma Orin', 'quote': 'Luma Orin'},
        },
        'experiences': [
            experience(
                'Platform Engineer',
                'Orivex Labs',
                '2020 - 2022',
                [('Nebula Loom', 'Sold Nebula Loom')],
            ),
            experience(
                'Senior Analyst',
                'Kestrel Works',
                '2022 - 2023',
                [('central products', 'Sold central products')],
            ),
            experience('Lead Designer', 'Marlow Group', '2023 - 2024', third),
        ],
        'skills': [],
        'education': [],
        'languages': [],
        'certificates': [],
    }


def run(third):
    block = Block((Span(1, 0, len(PAGE1), PAGE1), Span(2, 0, len(PAGE2), PAGE2)))
    return validate_whole_v3(json.dumps(response(third)), block, **OPTIONS)


class ProductQualityTests(unittest.TestCase):
    def test_generic_phrase_is_dropped_with_issue(self):
        _, _, extended, issues = run([])
        self.assertEqual([row.name for row in extended.products], ['Nebula Loom'])
        self.assertIn(Issue('PRODUCT_GENERIC', 'products'), issues)

    def test_generic_phrase_matches_after_fold(self):
        self.assertEqual(_fold_name('  Sản   Phẩm  Mới '), 'san pham moi')
        self.assertIn(_fold_name('Sản phẩm mới'), GENERIC_PRODUCTS)
        self.assertIn(_fold_name('Central Products'), GENERIC_PRODUCTS)
        self.assertNotIn(_fold_name('Nebula Loom'), GENERIC_PRODUCTS)

    def test_product_in_last_block_without_own_evidence_is_dropped(self):
        wrong = [('Harbor Lantern', 'Built Harbor Lantern')]
        data = response([])
        data['experiences'][0]['products'] += [
            {
                'name': 'Harbor Lantern',
                'client': '',
                'domain': 'Khác: Thiết bị',
                'quote': wrong[0][1],
            }
        ]
        block = Block((Span(1, 0, len(PAGE1), PAGE1), Span(2, 0, len(PAGE2), PAGE2)))
        _, _, extended, issues = validate_whole_v3(json.dumps(data), block, **OPTIONS)
        owners = {row.name: (row.experience, row.company) for row in extended.products}
        self.assertEqual(owners['Nebula Loom'], (0, 'Orivex Labs'))
        # Outside the claimed block with no safe owner: dropped, not guessed.
        self.assertNotIn('Harbor Lantern', owners)
        self.assertIn(Issue('PRODUCT_UNLINKED', 'products'), issues)

    def test_correctly_linked_product_is_unchanged(self):
        _, _, extended, issues = run([('Harbor Lantern', 'Built Harbor Lantern')])
        owners = {row.name: row.experience for row in extended.products}
        self.assertEqual(owners, {'Nebula Loom': 0, 'Harbor Lantern': 2})
        self.assertNotIn(Issue('PRODUCT_UNLINKED', 'products'), issues)

    def test_issue_code_is_reported_to_backend(self):
        self.assertIn('PRODUCT_GENERIC', V3_WORKER_ISSUES)


class PromptTests(unittest.TestCase):
    def test_v3_instructions_hash_is_unchanged(self):
        digest = hashlib.sha256(EXTENDED_INSTRUCTIONS_V3.encode()).hexdigest()
        self.assertEqual(digest, V3_PROMPT_SHA256)

    def test_v3_whole_prompt_build_is_unchanged(self):
        # Hashes computed on base 8f140aa for a synthetic text.
        expected = {
            (True, 'v1'): '91c28ce2a9839b59f36c9b3a83876b8eb3182ab3d20b8ef89de5d37c38aca009',
            (True, 'v4'): '4ec76e3f7faa1316088182a7f7043c2264e86236cc56ee07f2906c56ee222af3',
            (False, 'v1'): 'e04ca4aa8363d408f8e05a7e40e74d9794ac7fc9f346fc2d935071944d450f75',
            (False, 'v4'): '5efb2d0b43d71a6bfc28f6bb1edae3df3b4374059a410327270797c46b4261a5',
        }
        for (personal, rules), digest in expected.items():
            prompt = build_whole_prompt(
                'Sample CV text\nLine two',
                extraction='v3',
                whole_personal=personal,
                prompt_rules=rules,
            )
            self.assertEqual(hashlib.sha256(prompt.encode()).hexdigest(), digest)

    def test_tf_instructions_forbid_generic_names_and_cross_linking(self):
        self.assertIn('central products', TEMPLATE_INSTRUCTIONS_TF)
        self.assertIn('proper name', TEMPLATE_INSTRUCTIONS_TF)
        self.assertIn('never to a neighbouring position', TEMPLATE_INSTRUCTIONS_TF)


def run_custom(pages, positions):
    """positions: (title, company, period, products); pages: list of page texts."""
    data = response([])
    data['experiences'] = [experience(*row) for row in positions]
    block = Block(tuple(Span(number + 1, 0, len(text), text) for number, text in enumerate(pages)))
    return validate_whole_v3(json.dumps(data), block, **OPTIONS)


def owners_of(result):
    return {row.name: row.experience for row in result[2].products}


class RelinkSafetyTests(unittest.TestCase):
    def test_substring_title_keeps_claim(self):
        page = (
            'Luma Orin\nSenior Sales Manager\nOrivex Labs\n2020 - 2022\nSold Nebula Loom\n'
            'Sales Manager\nKestrel Works\n2022 - 2023\nSold Harbor Lantern'
        )
        result = run_custom(
            [page],
            [
                (
                    'Senior Sales Manager',
                    'Orivex Labs',
                    '2020 - 2022',
                    [
                        ('Nebula Loom', 'Sold Nebula Loom'),
                        ('Harbor Lantern', 'Sold Harbor Lantern'),
                    ],
                ),
                ('Sales Manager', 'Kestrel Works', '2022 - 2023', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0, 'Harbor Lantern': 0})

    def test_same_title_at_first_and_third_position_keeps_claim(self):
        page = (
            'Luma Orin\nAnalyst\nOrivex Labs\n2018 - 2019\nSold Nebula Loom\n'
            'Designer\nKestrel Works\n2019 - 2020\n'
            'Analyst\nMarlow Group\n2020 - 2021\nSold Harbor Lantern'
        )
        result = run_custom(
            [page],
            [
                (
                    'Analyst',
                    'Orivex Labs',
                    '2018 - 2019',
                    [
                        ('Nebula Loom', 'Sold Nebula Loom'),
                        ('Harbor Lantern', 'Sold Harbor Lantern'),
                    ],
                ),
                ('Designer', 'Kestrel Works', '2019 - 2020', []),
                ('Analyst', 'Marlow Group', '2020 - 2021', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0, 'Harbor Lantern': 0})

    def test_title_mentioned_in_summary_keeps_claim(self):
        page = (
            'Luma Orin\nSummary: grown from Designer into Lead Designer roles\n'
            'Designer\nOrivex Labs\n2018 - 2019\nSold Nebula Loom\n'
            'Lead Designer\nKestrel Works\n2019 - 2020\nSold Harbor Lantern'
        )
        result = run_custom(
            [page],
            [
                (
                    'Designer',
                    'Orivex Labs',
                    '2018 - 2019',
                    [
                        ('Nebula Loom', 'Sold Nebula Loom'),
                        ('Harbor Lantern', 'Sold Harbor Lantern'),
                    ],
                ),
                ('Lead Designer', 'Kestrel Works', '2019 - 2020', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0, 'Harbor Lantern': 0})

    def test_untitled_position_is_not_an_anchor(self):
        page = (
            'Luma Orin\nPlatform Engineer\nOrivex Labs\n2018 - 2019\nSold Nebula Loom\n'
            'Kestrel Works\n2019 - 2020\nSold Harbor Lantern\n'
            'Marlow Group\n2020 - 2021\nSold Quartz Beacon'
        )
        result = run_custom(
            [page],
            [
                (
                    'Platform Engineer',
                    'Orivex Labs',
                    '2018 - 2019',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
                ('', 'Kestrel Works', '2019 - 2020', [('Harbor Lantern', 'Sold Harbor Lantern')]),
                ('', 'Marlow Group', '2020 - 2021', [('Quartz Beacon', 'Sold Quartz Beacon')]),
            ],
        )
        self.assertEqual(
            owners_of(result), {'Nebula Loom': 0, 'Harbor Lantern': 1, 'Quartz Beacon': 2}
        )

    def test_product_before_first_heading_keeps_claim(self):
        page = (
            'Luma Orin\nSold Nebula Loom\nPlatform Engineer\nOrivex Labs\n2018 - 2019\n'
            'Lead Designer\nKestrel Works\n2019 - 2020'
        )
        result = run_custom(
            [page],
            [
                ('Platform Engineer', 'Orivex Labs', '2018 - 2019', []),
                (
                    'Lead Designer',
                    'Kestrel Works',
                    '2019 - 2020',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 1})

    def test_page_break_after_last_position_is_dropped(self):
        data = response([])
        data['experiences'][0]['products'].append(
            {
                'name': 'Harbor Lantern',
                'client': '',
                'domain': 'Khác: Thiết bị',
                'quote': 'Built Harbor Lantern',
            }
        )
        block = Block((Span(1, 0, len(PAGE1), PAGE1), Span(2, 0, len(PAGE2), PAGE2)))
        result = validate_whole_v3(json.dumps(data), block, **OPTIONS)
        self.assertEqual(owners_of(result), {'Nebula Loom': 0})
        self.assertIn(Issue('PRODUCT_UNLINKED', 'products'), result[3])

    def test_end_to_end_generic_product_issue(self):
        _, _, _, issues = run([])
        self.assertIn(Issue('PRODUCT_GENERIC', 'products'), issues)

    def test_projects_section_after_last_position_is_dropped(self):
        page = (
            'Luma Orin\nPlatform Engineer\nOrivex Labs\n2018 - 2019\n'
            'Lead Designer\nKestrel Works\n2019 - 2020\n'
            'Projects\nSold Nebula Loom'
        )
        result = run_custom(
            [page],
            [
                (
                    'Platform Engineer',
                    'Orivex Labs',
                    '2018 - 2019',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
                ('Lead Designer', 'Kestrel Works', '2019 - 2020', []),
            ],
        )
        self.assertEqual(owners_of(result), {})
        self.assertIn(Issue('PRODUCT_UNLINKED', 'products'), result[3])

    def test_non_increasing_anchors_disable_relinking(self):
        page = (
            'Luma Orin\nLead Designer\nKestrel Works\n2019 - 2020\n'
            'Platform Engineer\nOrivex Labs\n2018 - 2019\nSold Nebula Loom\n'
            'Senior Analyst\nMarlow Group\n2017 - 2018'
        )
        result = run_custom(
            [page],
            [
                ('Platform Engineer', 'Orivex Labs', '2018 - 2019', []),
                ('Lead Designer', 'Kestrel Works', '2019 - 2020', []),
                (
                    'Senior Analyst',
                    'Marlow Group',
                    '2017 - 2018',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 2})

    def test_repeated_title_with_different_spacing_disables_relinking(self):
        page = (
            'Luma Orin\nLead  Designer\nOrivex Labs\n2018 - 2019\nSold Nebula Loom\n'
            'Analyst\nKestrel Works\n2019 - 2020\n'
            'Lead Designer\nMarlow Group\n2020 - 2021'
        )
        result = run_custom(
            [page],
            [
                (
                    'Lead Designer',
                    'Orivex Labs',
                    '2018 - 2019',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
                ('Analyst', 'Kestrel Works', '2019 - 2020', []),
                ('Lead Designer', 'Marlow Group', '2020 - 2021', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0})

    def test_engineer_inside_engineering_disables_relinking(self):
        page = (
            'Luma Orin\nEngineer\nOrivex Labs\n2018 - 2019\n'
            'Engineering Lead\nKestrel Works\n2019 - 2020\nSold Nebula Loom\n'
            'Analyst\nMarlow Group\n2020 - 2021'
        )
        result = run_custom(
            [page],
            [
                ('Engineer', 'Orivex Labs', '2018 - 2019', [('Nebula Loom', 'Sold Nebula Loom')]),
                ('Engineering Lead', 'Kestrel Works', '2019 - 2020', []),
                ('Analyst', 'Marlow Group', '2020 - 2021', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0})

    def test_three_positions_on_one_page_relink_to_middle_owner(self):
        page = (
            'Luma Orin\nPlatform Engineer\nOrivex Labs\n2018 - 2019\n'
            'Senior Analyst\nKestrel Works\n2019 - 2020\nSold Nebula Loom\n'
            'Lead Designer\nMarlow Group\n2020 - 2021'
        )
        result = run_custom(
            [page],
            [
                (
                    'Platform Engineer',
                    'Orivex Labs',
                    '2018 - 2019',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
                ('Senior Analyst', 'Kestrel Works', '2019 - 2020', []),
                ('Lead Designer', 'Marlow Group', '2020 - 2021', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 1})

    def test_one_untitled_position_disables_relinking_for_whole_cv(self):
        page = (
            'Luma Orin\nPlatform Engineer\nOrivex Labs\n2017 - 2018\n'
            'Senior Analyst\nKestrel Works\n2018 - 2019\n'
            'Marlow Group\n2019 - 2020\nSold Nebula Loom\n'
            'Lead Designer\nHarlow Inc\n2020 - 2021'
        )
        result = run_custom(
            [page],
            [
                (
                    'Platform Engineer',
                    'Orivex Labs',
                    '2017 - 2018',
                    [('Nebula Loom', 'Sold Nebula Loom')],
                ),
                ('Senior Analyst', 'Kestrel Works', '2018 - 2019', []),
                ('', 'Marlow Group', '2019 - 2020', []),
                ('Lead Designer', 'Harlow Inc', '2020 - 2021', []),
            ],
        )
        self.assertEqual(owners_of(result), {'Nebula Loom': 0})
        self.assertNotIn(Issue('PRODUCT_UNLINKED', 'products'), result[3])


if __name__ == '__main__':
    unittest.main()
