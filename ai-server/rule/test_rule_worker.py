"""Worker envelope checks only: no model, external API, DB or paid inference."""
import importlib.util
from pathlib import Path
import sys
import types
import unittest
from unittest.mock import Mock, patch


class RuleWorkerTest(unittest.TestCase):
    def setUp(self):
        self.agent = types.ModuleType('rule.agent')
        self.agent.rag_agent = Mock()
        spec = importlib.util.spec_from_file_location('isolated_rule_worker', Path(__file__).with_name('rule_worker.py'))
        self.worker = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {'rule.agent': self.agent}):
            spec.loader.exec_module(self.worker)

    def test_success_preserves_answer_and_law_references(self):
        answer = {'answer': 'fixture answer', 'laws': [{'no': '제4조', 'title': 'fixture'}]}
        self.agent.rag_agent.return_value = answer
        self.assertEqual(answer, self.worker.ask_rule({'question': 'fixture question'}))
        self.agent.rag_agent.assert_called_once_with('fixture question')

    def test_failure_redacts_question_and_exception_message(self):
        self.agent.rag_agent.side_effect = ValueError('private fixture question')
        with self.assertLogs(self.worker.LOG, level='WARNING') as logs:
            self.assertEqual({'answer': None, 'laws': []}, self.worker.ask_rule({'question': 'private fixture question'}))
        self.assertNotIn('private fixture question', '\n'.join(logs.output))

    def test_missing_question_returns_failure_without_calling_model(self):
        with self.assertLogs(self.worker.LOG, level='WARNING'):
            self.assertEqual({'answer': None, 'laws': []}, self.worker.ask_rule({}))
        self.agent.rag_agent.assert_not_called()
