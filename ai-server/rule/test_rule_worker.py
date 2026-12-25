"""Worker envelope checks only: no model, external API, DB or paid inference."""
import importlib.util
from pathlib import Path
import sys
import types
import unittest
from unittest.mock import Mock, patch


class RuleWorkerTest(unittest.TestCase):
    def setUp(self):
        # 가짜 rule.chat 만들기 (진짜를 부르면 DB1에 연결됨)
        self.chat = types.ModuleType('rule.chat')
        self.chat.rag_pointer = Mock()
        self.chat.history_pointer = Mock()
        self.chat.delete_pointer = Mock()
        spec = importlib.util.spec_from_file_location('isolated_rule_worker', Path(__file__).with_name('rule_worker.py'))
        self.worker = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {'rule.chat': self.chat}):
            spec.loader.exec_module(self.worker)

    def test_success_preserves_answer_and_law_references(self):
        answer = {'answer': 'fixture answer', 'laws': [{'no': '제4조', 'title': 'fixture'}]}
        self.chat.rag_pointer.return_value = answer
        self.assertEqual(answer, self.worker.ask_rule({'question': 'fixture question', 'room': '12:'}))
        self.chat.rag_pointer.assert_called_once_with('fixture question', 'AUTO',
                                                      {'case_facts': None, 'case_reason': None, 'case_trades': None, 'my_cases': None}, '12:')

    # 서버1이 보낸 사건 숫자, 소명, 거래 목록, 내 사건 목록이 맞는 이름으로 묶이고, 대화방 번호도 같이 넘어가는지
    def test_case_values_are_passed_with_right_names(self):
        facts, reason = {'amount': 1}, {'relation': '친구', 'reason': '빌린 돈'}
        trades = {'dayTrades': [], 'sentTrades': None}
        cases = [{'caseNo': 'CASE-1', 'stage': '소명도착'}]
        self.worker.ask_rule({'question': 'q', 'kind': 'AUTO', 'caseFacts': facts, 'caseReason': reason,
                              'caseTrades': trades, 'myCases': cases, 'room': '12:CASE-1'})
        self.chat.rag_pointer.assert_called_once_with('q', 'AUTO',
                                                      {'case_facts': facts, 'case_reason': reason, 'case_trades': trades,
                                                       'my_cases': cases}, '12:CASE-1')

    def test_failure_redacts_question_and_exception_message(self):
        self.chat.rag_pointer.side_effect = ValueError('private fixture question')
        with self.assertLogs(self.worker.LOG, level='WARNING') as logs:
            self.assertEqual({'answer': None, 'laws': []}, self.worker.ask_rule({'question': 'private fixture question', 'room': '12:'}))
        self.assertNotIn('private fixture question', '\n'.join(logs.output))

    def test_missing_question_returns_failure_without_calling_model(self):
        with self.assertLogs(self.worker.LOG, level='WARNING'):
            self.assertEqual({'answer': None, 'laws': []}, self.worker.ask_rule({'room': '12:'}))
        self.chat.rag_pointer.assert_not_called()

    # 대화방 번호가 없으면 묻지 않고 실패로 답하는지 (방을 모르면 대화가 섞일 수 있음)
    def test_missing_room_returns_failure_without_calling_model(self):
        with self.assertLogs(self.worker.LOG, level='WARNING'):
            self.assertEqual({'answer': None, 'laws': []}, self.worker.ask_rule({'question': 'q'}))
        self.chat.rag_pointer.assert_not_called()

    # 불러오기 일감이면 그 방의 대화만 불러오고, 묻거나 지우지 않는지
    def test_read_job_only_reads_the_room(self):
        talks = {'talks': [{'role': 'user', 'text': 'q', 'laws': []}]}
        self.chat.history_pointer.return_value = talks
        self.assertEqual(talks, self.worker.do_job({'work': 'READ', 'room': '12:CASE-1'}))
        self.chat.history_pointer.assert_called_once_with('12:CASE-1')
        self.chat.rag_pointer.assert_not_called()
        self.chat.delete_pointer.assert_not_called()

    # 지우기 일감이면 그 방만 지우고, 묻거나 불러오지 않는지
    def test_delete_job_only_deletes_the_room(self):
        self.chat.delete_pointer.return_value = {'talks': []}
        self.assertEqual({'talks': []}, self.worker.do_job({'work': 'DELETE', 'room': '12:CASE-1'}))
        self.chat.delete_pointer.assert_called_once_with('12:CASE-1')
        self.chat.rag_pointer.assert_not_called()
        self.chat.history_pointer.assert_not_called()

    # 할 일이 안 적힌 질문 일감이면 지금처럼 답하는지
    def test_question_job_still_answers(self):
        answer = {'answer': 'fixture answer', 'laws': []}
        self.chat.rag_pointer.return_value = answer
        self.assertEqual(answer, self.worker.do_job({'question': 'q', 'kind': 'LAW', 'room': '12:'}))
        self.chat.rag_pointer.assert_called_once()
        self.chat.history_pointer.assert_not_called()
        self.chat.delete_pointer.assert_not_called()
