import hashlib
import json
import unittest

from cv_compass_llm.prompts import EXTENDED_INSTRUCTIONS_V3, TEMPLATE_INSTRUCTIONS_TF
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

    def test_product_in_other_position_block_is_relinked(self):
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
        _, _, extended, _ = validate_whole_v3(json.dumps(data), block, **OPTIONS)
        owners = {row.name: (row.experience, row.company) for row in extended.products}
        self.assertEqual(owners['Nebula Loom'], (0, 'Orivex Labs'))
        self.assertEqual(owners['Harbor Lantern'], (2, 'Marlow Group'))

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

    def test_tf_instructions_forbid_generic_names_and_cross_linking(self):
        self.assertIn('central products', TEMPLATE_INSTRUCTIONS_TF)
        self.assertIn('proper name', TEMPLATE_INSTRUCTIONS_TF)
        self.assertIn('never to a neighbouring position', TEMPLATE_INSTRUCTIONS_TF)


if __name__ == '__main__':
    unittest.main()
