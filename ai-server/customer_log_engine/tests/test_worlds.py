from datetime import timedelta
import inspect
import math
from unittest import TestCase

import numpy as np
import pandas as pd

from ..log_filter import filter_logs
from ..personal_study.features import BEHAVIOUR, TX, behaviour, rule_results
from ..customer_profile import build_profile
from ..policy_study import worlds
from ..policy_study.measure_worlds import CONFIG, POLICY, event, prepare, v2_inputs, view
from ..rule_engine import RuleEngine
from ..validators import validate

SMALL = {**worlds.SETTINGS, "customers": 60, "transfer_anomaly_share": .3}
USUAL, MIXED = worlds.world(5, 0, settings=SMALL), worlds.world(5, .5, settings=SMALL)


class Labels(TestCase):
    def test_conditions_change_the_time_of_anomalous_episodes_only(self):
        a, b = (w[w.scenario.eq("normal")].drop(columns="unusual_time").reset_index(drop=True) for w in (USUAL, MIXED))
        pd.testing.assert_frame_equal(a, b)
        a, b = (w[w.scenario.ne("normal")].sort_values(["customer", "amount"]) for w in (USUAL, MIXED))
        self.assertEqual(a.amount.tolist(), b.amount.tolist())
        same = (a.created_at.to_numpy() == b.created_at.to_numpy())
        self.assertTrue((same == ~b.unusual_time.to_numpy(bool)).all())
        self.assertFalse(USUAL.unusual_time.any())
        self.assertTrue(b.unusual_time.any() and not b.unusual_time.all())

    def test_neutral_recipients_remove_the_link_with_the_label(self):
        neutral = worlds.world(5, 0, peer_neutral=True, settings=SMALL)
        share = lambda w: w[w.target.eq(1)].to_account_no.str.split("-").str[1].astype(int).ge(100).mean()
        self.assertGreater(share(USUAL), .6)
        self.assertLess(share(neutral), .3)
        a, b = (w[w.scenario.eq("normal")].reset_index(drop=True) for w in (USUAL, neutral))
        pd.testing.assert_frame_equal(a, b)

    def test_every_customer_can_pay_at_any_hour(self):
        for seed in range(20):
            c = worlds.Customer(np.random.default_rng(seed), 0, SMALL["unusual_normal_share"])
            self.assertTrue(all((c.density(day) > 0).all() for day in range(14)))

    def test_generator_does_not_know_the_rules(self):
        source = inspect.getsource(worlds)
        for word in ("from ..", "from .", "TX0", "experimental", "fds_model"):
            self.assertNotIn(word, source)


class Inputs(TestCase):
    def setUp(self):
        ready = prepare(MIXED, 90)
        self.group = next(g for _, g in ready.groupby("customer") if g["query"].sum() > 5 and g.account.nunique() > 1)
        self.rows = list(self.group.itertuples())
        self.queries = [i for i, x in enumerate(self.rows) if x.query]

    def measured(self, rows, i):
        inputs = filter_logs(validate(view(rows, [event(r) for r in rows], i), rows[i].at, POLICY), POLICY["history_days"])
        return inputs, build_profile(inputs, POLICY)

    def test_rules_match_the_engine_and_use_all_accounts(self):
        accounts = set()
        for i in self.queries:
            data = view(self.rows, [event(r) for r in self.rows], i)
            accounts |= {e["account_id"] for e in data["history"]["events"]}
            report = {r["rule_id"]: r["status"] for r in RuleEngine().inspect(data, now=self.rows[i].at)["rules"]}
            found = rule_results(*self.measured(self.rows, i), CONFIG)
            self.assertEqual(found, {k: {"FAIL": 1, "PASS": 0}.get(report[k], -1) for k in TX})
        self.assertGreater(len(accounts), 1)

    def test_later_and_unfinished_requests_change_nothing(self):
        i = self.queries[len(self.queries) // 2]
        x = self.rows[i]
        before = behaviour(*self.measured(self.rows, i))
        pending = x._replace(Index="pending", at=x.at - timedelta(minutes=1), done=x.at + timedelta(minutes=1), amount=10**9)
        refused = x._replace(Index="refused", at=x.at - timedelta(minutes=1), done=x.at - timedelta(seconds=1), status="거절", amount=10**9)
        rows = [*self.rows[:i], pending, refused, x, x._replace(Index="later", at=x.at + timedelta(seconds=1), amount=10**9)]
        after = behaviour(*self.measured(rows, i + 2))
        self.assertEqual(list(before), BEHAVIOUR)
        np.testing.assert_array_equal(list(before.values()), list(after.values()))

    def test_no_history_gives_neutral_values(self):
        first = self.rows[0]._replace(request_type="이체", peer="cp_" + "0" * 16)
        values = behaviour(*self.measured([first], 0))
        self.assertEqual((values["profile_confidence"], values["history_log"]), (0, 0))
        self.assertAlmostEqual(values["hour_share"], 3 / 24)
        self.assertTrue(math.isnan(values["amount_to_median_log"]))


class SavedModel(TestCase):
    def test_live_input_equals_the_batch_calculation(self):
        """Delays, refusals and equal request times included. The service sends one account at a time."""
        from fds.detection import build_feature_row
        from fds.model import load_model
        from fds.schemas import PredictionRequest
        raw = MIXED[MIXED.account_id.isin(MIXED[MIXED.target.eq(1)].account_id)].copy()
        raw[["created_at", "processed_at"]] = raw[["created_at", "processed_at"]].apply(lambda s: s.dt.floor("s"))
        ids = {name: i + 1 for i, name in enumerate(raw.index)}
        batch, model, checked = v2_inputs(raw).v2, load_model(), 0
        for account, group in raw.groupby("account_id"):
            rows = list(group.itertuples())
            for i in range(len(rows) - 1, 0, -7):
                x = rows[i]

                def item(r):
                    done = r.processed_at if r.processed_at < x.created_at and r is not x else None
                    return dict(request_id=ids[r.Index], account_id=1, request_type=r.request_type, amount=r.amount,
                                to_account_no=r.to_account_no if r.request_type == "이체" else None, created_at=r.created_at.to_pydatetime(),
                                processed_at=done and done.to_pydatetime(), status=r.status if done else "처리중")

                old = [r for r in rows if r.created_at < x.created_at]
                recent = [r for r in old if r.created_at >= x.created_at - pd.DateOffset(months=3)]
                history = recent + [r for r in old if r not in recent][-1:]
                request = PredictionRequest(requestNo="r", current=item(x), history=[item(r) for r in history])
                self.assertAlmostEqual(model.score(build_feature_row(request)), batch[x.Index], places=12)
                checked += 1
        self.assertGreater(checked, 100)
