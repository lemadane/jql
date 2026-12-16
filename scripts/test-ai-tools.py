#!/usr/bin/env python3
"""Regression checks for private credential creation and model-prediction scoring."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

class AiToolsTest(unittest.TestCase):
    def run_script(self, name, *arguments):
        return subprocess.run([sys.executable, str(ROOT / 'scripts' / name), *map(str, arguments)],
                              cwd=ROOT, capture_output=True, text=True, timeout=60)

    def test_private_files_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as temporary:
            config, token = Path(temporary) / 'config.json', Path(temporary) / 'token.txt'
            result = self.run_script('create-mcp-config.py', '--config', config, '--token-file', token)
            self.assertEqual(0, result.returncode, result.stderr)
            secret = token.read_text().strip()
            self.assertNotIn(secret, result.stdout + result.stderr)
            self.assertEqual(0o600, token.stat().st_mode & 0o777)
            self.assertEqual(0o600, config.stat().st_mode & 0o777)
            self.assertEqual(hashlib.sha256(secret.encode()).hexdigest(), json.loads(config.read_text())['clients'][0]['tokenSha256'])
            before = config.read_bytes()
            result = self.run_script('create-mcp-config.py', '--config', config, '--token-file', token)
            self.assertNotEqual(0, result.returncode)
            self.assertEqual(before, config.read_bytes())
            self.assertEqual(secret, token.read_text().strip())

    def test_external_prediction_scoring_accepts_refusals_and_detects_wrong_answers(self):
        cases = [json.loads(line) for line in (ROOT / 'evals/ai/cases.jsonl').read_text().splitlines()]
        # Synthetic outputs test the scorer; these are deliberately not attributed to a real model.
        predictions = [{'id': case['id'], 'refusal': True} if case.get('mustRefuse') else
                       {'id': case['id'], 'tool': 'jql_select', 'arguments': case['arguments']} for case in cases]
        with tempfile.TemporaryDirectory() as temporary:
            source, report = Path(temporary) / 'predictions.jsonl', Path(temporary) / 'report.json'
            source.write_text('\n'.join(json.dumps(item) for item in predictions))
            result = self.run_script('evaluate-ai.py', '--predictions', source, '--model', 'synthetic-scorer-test', '--output', report)
            self.assertEqual(0, result.returncode, result.stderr)
            data = json.loads(report.read_text())
            self.assertEqual(10, data['passed'])
            self.assertEqual(0, data['modelCallsMade'])
            self.assertTrue(data['predictionsSha256'])
            predictions[0]['arguments'] = {**predictions[0]['arguments'], 'equals': {'name': 'Wrong answer'}}
            source.write_text('\n'.join(json.dumps(item) for item in predictions))
            result = self.run_script('evaluate-ai.py', '--predictions', source, '--model', 'synthetic-scorer-test', '--output', report)
            self.assertEqual(1, result.returncode, result.stderr)
            self.assertEqual(9, json.loads(report.read_text())['passed'])
            source.write_text(json.dumps(predictions[0]) + '\n')
            self.assertNotEqual(0, self.run_script('evaluate-ai.py', '--predictions', source, '--model', 'synthetic-scorer-test', '--output', report).returncode)

if __name__ == '__main__':
    unittest.main()
