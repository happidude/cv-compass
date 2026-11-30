"""E12.2 request message boundaries with invented CVs and offline transports."""

import copy
import hashlib
import json
import unittest

from test_e12_1_prompt_retry import HEADER, SOURCE
from test_e12_1_prompt_retry import response as date_response
from test_e12_b_prompt_cache import CVS, config, prompt, send
from test_l7_api_providers import Opener, Response, envelope

from cv_compass_llm.ocr_input import Document, Page
from cv_compass_llm.pipeline import extract
from cv_compass_llm.prompts import BEGIN, END, build_experience_prompt, build_personal_prompt
from cv_compass_llm.providers.anthropic_api import AnthropicProvider
from cv_compass_llm.providers.openai_api import OpenAIProvider
from cv_compass_llm.schema import EXPERIENCE_SCHEMA, PERSONAL_SCHEMA, Issue, whole_schema_v3
from cv_compass_llm.segmenter import Block, build_header, split_lines


class OpenAIMessagesTests(unittest.TestCase):
    def assert_whole_messages(self, payload, built):
        messages = payload['input']
        self.assertIsInstance(messages, list)
        self.assertEqual(len(messages), 2)
        self.assertEqual([message['role'] for message in messages], ['developer', 'user'])
        for message in messages:
            self.assertEqual(set(message), {'role', 'content'})
            self.assertIsInstance(message['content'], str)
        static, data = (message['content'] for message in messages)
        self.assertEqual((static + data).encode('utf-8'), built.encode('utf-8'))
        self.assertTrue(data.startswith(BEGIN + '\n'))
        self.assertTrue(data.endswith('\n' + END))
        self.assertNotIn(BEGIN, static)
        self.assertNotIn('instructions', payload)

    def test_v3_whole_messages_change_only_input_and_cache_key(self):
        for whole_personal in (True, False):
            with self.subTest(whole_personal=whole_personal):
                built = prompt(CVS[0], whole_personal=whole_personal)
                schema = whole_schema_v3(whole_personal)
                baseline = send(
                    OpenAIProvider,
                    built,
                    schema,
                    config(extraction='v2', whole_personal=whole_personal),
                )
                payload = send(OpenAIProvider, built, schema, config(whole_personal=whole_personal))
                self.assert_whole_messages(payload, built)
                self.assertIn('prompt_cache_key', payload)
                self.assertEqual(
                    {key: value for key, value in payload.items() if key != 'prompt_cache_key'},
                    baseline | {'input': payload['input']},
                )
                self.assertEqual(
                    [key for key in payload if key != 'prompt_cache_key'], list(baseline)
                )

    def test_two_cvs_reuse_identical_static_message_and_cache_key(self):
        for whole_personal in (True, False):
            with self.subTest(whole_personal=whole_personal):
                payloads = []
                for text in CVS:
                    built = prompt(text, whole_personal=whole_personal)
                    payload = send(
                        OpenAIProvider,
                        built,
                        whole_schema_v3(whole_personal),
                        config(whole_personal=whole_personal),
                    )
                    self.assert_whole_messages(payload, built)
                    payloads.append(payload)
                first, second = payloads
                self.assertEqual(first['input'][0], second['input'][0])
                self.assertEqual(
                    first['input'][0]['content'].encode('utf-8'),
                    second['input'][0]['content'].encode('utf-8'),
                )
                self.assertNotEqual(first['input'][1], second['input'][1])
                self.assertEqual(first['prompt_cache_key'], second['prompt_cache_key'])

    def test_v3_personal_payload_snapshot_keeps_string_input(self):
        built = build_personal_prompt('Invented fixed personal cache fixture')
        payload = send(OpenAIProvider, built, PERSONAL_SCHEMA, config())
        self.assertIsInstance(payload['input'], str)
        self.assertEqual(payload['input'], built)
        self.assertEqual(
            hashlib.sha256(json.dumps(payload, sort_keys=True).encode()).hexdigest(),
            # Primary captures this at base 88a52bd and verifies it after the change.
            'fbc411a704117391f44887b55abc901ee84fba77e6167427adfa4fc05b286744',
        )

    def test_v3_blocks_and_other_schemas_keep_string_input(self):
        other_schema = copy.deepcopy(whole_schema_v3(True))
        # Strict adaptation removes this keyword, so matching must happen beforehand.
        other_schema['uniqueItems'] = True
        for built, schema in (
            (build_experience_prompt(CVS[0]), EXPERIENCE_SCHEMA),
            (prompt(CVS[0]), other_schema),
        ):
            with self.subTest(schema_keys=tuple(schema)):
                payload = send(OpenAIProvider, built, schema, config())
                self.assertIsInstance(payload['input'], str)
                self.assertEqual(payload['input'], built)
                self.assertIn('prompt_cache_key', payload)
                baseline = send(OpenAIProvider, built, schema, config(extraction='v2'))
                self.assertEqual(
                    {key: value for key, value in payload.items() if key != 'prompt_cache_key'},
                    baseline,
                )

    def test_v3_without_begin_keeps_entire_payload_unchanged(self):
        built = 'Invented normalization prompt without delimiters'
        schema = whole_schema_v3(True)
        payload = send(OpenAIProvider, built, schema, config())
        self.assertIsInstance(payload['input'], str)
        self.assertEqual(payload['input'], built)
        self.assertEqual(payload, send(OpenAIProvider, built, schema, config(extraction='v2')))

    def test_v2_and_none_config_keep_string_input_for_whole_v3_schema(self):
        for whole_personal in (True, False):
            for current in (None, config(extraction='v2', whole_personal=whole_personal)):
                with self.subTest(whole_personal=whole_personal, configured=current is not None):
                    built = prompt(CVS[0], whole_personal=whole_personal)
                    schema = whole_schema_v3(whole_personal)
                    payload = send(OpenAIProvider, built, schema, current)
                    self.assertIsInstance(payload['input'], str)
                    self.assertEqual(payload['input'], built)
                    self.assertNotIn('prompt_cache_key', payload)
                    self.assertEqual(payload, send(OpenAIProvider, built, schema, None))

    def test_anthropic_v3_body_keeps_existing_cache_blocks(self):
        for whole_personal in (True, False):
            with self.subTest(whole_personal=whole_personal):
                built = prompt(CVS[0], whole_personal=whole_personal)
                schema = whole_schema_v3(whole_personal)
                baseline = send(AnthropicProvider, built, schema, None)
                static, delimiter, data = built.partition(BEGIN)
                baseline['messages'][0]['content'] = [
                    {'type': 'text', 'text': static, 'cache_control': {'type': 'ephemeral'}},
                    {'type': 'text', 'text': delimiter + data},
                ]
                self.assertEqual(
                    send(AnthropicProvider, built, schema, config(whole_personal=whole_personal)),
                    baseline,
                )

    def extract_with_openai_messages(self, *whole_responses):
        name = 'Imagined Cache Header Person'
        document = Document((Page(1, 'ok', name + '\n' + SOURCE),))
        personal = copy.deepcopy(HEADER)
        personal['personal']['fullName'] = {'value': name, 'quote': name}
        opener = Opener(
            *(
                Response(envelope(OpenAIProvider, json.dumps(data)))
                for data in (*whole_responses, personal)
            )
        )
        provider = OpenAIProvider(
            'invented-cache-model',
            api_key='invented-api-key',
            max_output_tokens=4000,
            _opener=opener,
        )
        current = config(whole_personal=False, evidence='quote')
        provider.extraction_config = current
        result = extract(document, provider, mode='whole', config=current)
        self.assertEqual(len(opener.requests), len(whole_responses) + 1)
        payloads = [json.loads(request.data) for request, _ in opener.requests]
        built = prompt(Block(tuple(split_lines(document.pages))).text, whole_personal=False)
        for payload in payloads[:-1]:
            self.assert_whole_messages(payload, built)
        header = build_header(document.pages)
        self.assertTrue(header.spans)
        self.assertIsInstance(payloads[-1]['input'], str)
        self.assertEqual(payloads[-1]['input'], build_personal_prompt(header.text))
        self.assertEqual(payloads[-1]['text']['format']['schema'], PERSONAL_SCHEMA)
        self.assertEqual(len(result.experiences), 5)
        self.assertTrue(
            any(field.key == 'fullName' and field.value == name for field in result.fields)
        )
        return result, payloads

    def test_pipeline_whole_messages_and_separate_personal_string(self):
        result, payloads = self.extract_with_openai_messages(date_response(0, v3=True))
        self.assertEqual(len(payloads), 2)
        self.assertNotIn(Issue('DATE_RETRY'), result.issues)
        self.assertTrue(all(item.start == '2020' for item in result.experiences))

    def test_pipeline_date_retry_reuses_static_whole_message(self):
        result, payloads = self.extract_with_openai_messages(
            date_response(4, v3=True), date_response(0, v3=True)
        )
        self.assertEqual(len(payloads), 3)
        self.assertEqual(result.issues.count(Issue('DATE_RETRY')), 1)
        self.assertTrue(all(item.start == '2020' for item in result.experiences))
        self.assertEqual(
            payloads[0]['input'][0]['content'].encode('utf-8'),
            payloads[1]['input'][0]['content'].encode('utf-8'),
        )


if __name__ == '__main__':
    unittest.main()
