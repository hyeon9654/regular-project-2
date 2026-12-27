"""Synthetic customers whose labels do not depend on any rule of the engine.

Normal and anomalous requests draw their time from the same personal clock. A chosen share of the
anomalous episodes moves to an hour that is rare for that customer. Nothing here imports the rules,
their thresholds or an earlier generator.
"""
import json
from pathlib import Path

import numpy as np
import pandas as pd

SETTINGS = json.loads(Path(__file__).with_name("worlds.json").read_text(encoding="utf-8"))
START = pd.Timestamp("2027-01-04")  # a Monday
HOURS = np.arange(24)
POPULATION = np.array([3, 1.5, 1, .7, .7, 1, 2, 4, 6, 7, 7, 7, 8, 7, 7, 7, 7, 7, 7, 7, 7, 6, 5, 4.])
POPULATION /= POPULATION.sum()
CLOCKS = {"one_peak": .40, "two_peaks": .25, "spread": .15, "rotating_shift": .10, "weekend_differs": .10}
FAMILIES = {"drain": .30, "personal_jump": .20, "relay": .20, "quiet_new_peer": .15, "known_peer": .15}


def peak(centre, width):
    distance = np.abs((HOURS + .5 - centre + 12) % 24 - 12)
    density = np.exp(-.5 * (distance / width) ** 2)
    return density / density.sum()


class Customer:
    """Latent habits. Labels never read them, except to place the chosen share of unusual hours."""

    def __init__(self, rng, routine_change, unusual):
        self.clock = rng.choice(list(CLOCKS), p=list(CLOCKS.values()))
        self.centre, self.width = rng.choice(24, p=POPULATION) + rng.random(), rng.uniform(1, 3)
        self.other = self.centre + rng.uniform(5, 12)
        # Both draws always happen, so the same seed gives the same people under every condition.
        moves, move = rng.random(), rng.uniform(4, 10)
        self.move = move if moves < routine_change else 0
        self.unusual = unusual
        self.scale = rng.lognormal(np.log(60_000), .9)
        self.rate = rng.lognormal(np.log(.45), .6)
        self.joined = 0 if rng.random() < .8 else rng.uniform(30, 115)
        self.accounts = rng.choice([1, 2, 3], p=[.6, .3, .1])
        k = rng.integers(3, 13)
        self.peers = rng.lognormal(0, .8, k)
        weight = 1 / np.arange(1, k + 1)
        self.weight = weight / weight.sum()

    def density(self, day):
        move = self.move if day >= SETTINGS["evaluate_from_day"] else 0
        first, second = peak(self.centre + move, self.width), peak(self.other + move, self.width)
        if self.clock == "one_peak":
            habit = first
        elif self.clock == "two_peaks":
            habit = .6 * first + .4 * second
        elif self.clock == "spread":
            habit = np.where((HOURS >= 7) & (HOURS < 23), 1 / 16, 0)
        else:
            switched = day // 7 % 2 if self.clock == "rotating_shift" else day % 7 >= 5
            habit = second if switched else first
        return (1 - self.unusual) * habit + self.unusual * POPULATION

    def moment(self, rng, day):
        return day + (rng.choice(24, p=self.density(day)) + rng.random()) / 24

    def rare_moment(self, rng, day):
        """An hour in which this customer is less than half as active as with an even spread."""
        rare = self.density(day) < .5 / 24
        return day + (rng.choice(HOURS[rare]) + rng.random()) / 24


def normal_rows(rng, c, days, new_peer):
    count = rng.poisson(c.rate * (days - c.joined))
    rows = []

    def transfer(at):
        if rng.random() < .10:
            peer, factor = new_peer(), rng.lognormal(0, .8)
        else:
            peer = rng.choice(len(c.peers), p=c.weight)
            factor = c.peers[peer]
        large = rng.uniform(5, 20) if rng.random() < .02 else 1
        rows.append((at, "이체", c.scale * factor * rng.lognormal(0, .35) * large, peer))

    for day in np.floor(rng.uniform(c.joined, days, count)).astype(int):
        at = c.moment(rng, day)
        kind = rng.choice(["입금", "출금", "이체"], p=[.25, .33, .42])
        if kind == "이체":
            transfer(at)
        else:
            amount = c.scale * rng.lognormal(.3, 1) if kind == "입금" else c.scale * rng.lognormal(-.5, .8)
            rows.append((at, kind, amount, -1))
        # Ordinary people also repeat payments within minutes and pass money on after it arrives.
        if rng.random() < (.15 if kind == "입금" else .08):
            for _ in range(rng.integers(1, 3)):
                at += rng.uniform(1, 25) / 1440
                transfer(at)
    payday, rent = rng.integers(0, 28), rng.integers(0, 28)
    for day in range(int(np.ceil(c.joined)), days):
        if day % 30 == payday:
            rows.append((c.moment(rng, day), "입금", c.scale * rng.uniform(20, 35), -1))
        if day % 30 == rent:
            rows.append((c.moment(rng, day), "이체", c.scale * 6 * rng.lognormal(0, .05), 0))
    return rows


def anomaly_rows(rng, c, days, time_share, new_peer, peer_neutral):
    """One episode. Every transfer in it is labelled."""
    if peer_neutral:
        # New recipients become as common as in normal behaviour, so their label link disappears.
        fresh = new_peer
        new_peer = lambda: fresh() if rng.random() < .10 else rng.choice(len(c.peers), p=c.weight)
    day = int(rng.integers(max(SETTINGS["anomalies_from_day"], int(np.ceil(c.joined))), days))
    usual, rare, unusual = c.moment(rng, day), c.rare_moment(rng, day), rng.random() < time_share
    at = rare if unusual else usual
    family = rng.choice(list(FAMILIES), p=list(FAMILIES.values()))
    rows = []
    if family == "drain":
        amount = rng.lognormal(np.log(900_000), 1)
        for _ in range(rng.integers(1, 5)):
            rows.append((at, "이체", amount * rng.lognormal(0, .3), new_peer(), 1))
            at += rng.uniform(.5, 5) / 1440
    elif family == "personal_jump":
        rows.append((at, "이체", c.scale * rng.lognormal(np.log(5), .6), new_peer(), 1))
    elif family == "relay":
        amount = c.scale * rng.lognormal(1.2, .8)
        rows.append((at, "입금", amount, -1, 0))
        rows.append((at + rng.uniform(1, 30) / 1440, "이체", amount * rng.uniform(.6, 1), new_peer(), 1))
    elif family == "quiet_new_peer":
        rows.append((at, "이체", c.scale * rng.lognormal(0, .8), new_peer(), 1))
    else:
        peer = rng.choice(len(c.peers), p=c.weight)
        rows.append((at, "이체", c.scale * c.peers[peer] * rng.lognormal(np.log(2), .5), peer, 1))
    return [(*row, family, unusual) for row in rows]


def world(seed, time_share, routine_change=0.0, peer_neutral=False, settings=SETTINGS):
    """All requests of one population. Conditions with the same seed share people and normal behaviour."""
    days, parts, people = settings["days"], [], []
    wanted = settings["transfer_anomaly_share"]
    for i, child in enumerate(np.random.SeedSequence(seed).spawn(settings["customers"])):
        habits, normal, bad, system = (np.random.default_rng(s) for s in child.spawn(4))
        c = Customer(habits, routine_change, settings["unusual_normal_share"])
        fresh = iter(range(100, 10**6))
        new_peer = lambda: next(fresh)
        rows = [(*r, 0, "normal", False) for r in normal_rows(normal, c, days, new_peer)]
        # Expected labelled transfers per episode: .3 * 2.5 + .7. Episodes follow the activity of the customer.
        span = days - max(settings["anomalies_from_day"], c.joined)
        if bad.random() < wanted * c.rate * .55 * span / 1.45:
            rows += anomaly_rows(bad, c, days, time_share, new_peer, peer_neutral)
        frame = pd.DataFrame(rows, columns=["day", "request_type", "amount", "peer", "target", "scenario", "unusual_time"])
        frame = frame[frame.day < days].reset_index(drop=True)
        n = len(frame)
        frame["account"] = np.where(system.random(n) < .7, 0, system.integers(0, c.accounts, n))
        frame["delay"] = np.where(system.random(n) < .85, system.uniform(.2, 5, n), system.uniform(60, 1800, n))
        frame["status"] = np.where(system.random(n) < .02, "거절", "완료")
        parts.append(frame.assign(customer=i))
        people.append({"customer": i, "clock": c.clock, "joined_day": c.joined, "accounts": c.accounts,
                       "routine_changed": c.move > 0})
    out = pd.concat([p for p in parts if len(p)], ignore_index=True)
    out["created_at"] = (START + pd.to_timedelta(out.day, unit="D")).dt.floor("ms")
    out["processed_at"] = (out.created_at + pd.to_timedelta(out.delay, unit="s")).dt.floor("ms")
    out["amount"] = out.amount.round().clip(100, 50_000_000).astype("int64")
    out["account_id"] = "A" + out.customer.astype(str) + "-" + out.account.astype(str)
    out["to_account_no"] = ("P" + out.customer.astype(str) + "-" + out.peer.astype(str)).where(out.request_type.eq("이체"))
    out = out.merge(pd.DataFrame(people), on="customer").sort_values(["customer", "created_at"], kind="stable")
    out["request_id"] = [f"{seed}-{i}" for i in range(len(out))]
    out["opened_at"] = START + pd.to_timedelta(np.floor(out.joined_day), unit="D")
    columns = ["customer", "account_id", "request_type", "amount", "to_account_no", "created_at", "processed_at", "status",
               "target", "scenario", "unusual_time", "clock", "joined_day", "opened_at", "accounts", "routine_changed", "day"]
    return out.set_index("request_id")[columns]
