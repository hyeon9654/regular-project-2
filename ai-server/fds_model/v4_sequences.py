"""Export one V4 cohort (or a paired Train and development cohort) for FdsDataset."""
import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from fds_model.deep_data import FdsDataset, PERSONAL
from fds_model.personal import GROUPS, generate


def export(frame, output):
    if not frame.index.is_unique or not frame.split.isin(["warmup", "train", "validation"]).all():
        raise ValueError("Expected unique development event IDs without Test")
    spans = frame.groupby("account_id").split.unique()
    if any("train" in splits and "validation" in splits for splits in spans):
        raise ValueError("V4 sequence export requires disjoint Train and development accounts")
    personal, ordered, starts, stops, peer = generate(frame)
    all_amount, *_ = generate(frame,same_type=False)
    extra = GROUPS["amount"][2:]
    personal = personal.join(all_amount[extra].add_prefix("all_"))
    time = ordered.created_at.array.asi8
    gap = np.full(len(ordered),np.nan)
    available = stops>starts
    gap[available]=(time[available]-time[stops[available]-1])/1e9
    events = pd.DataFrame(dict(amount=ordered.amount.to_numpy(),event_time_ns=time,
        request_type=ordered.request_type.to_numpy(),gap_seconds=gap,same_recipient_prior_position=peer,
        account_start=starts,history_stop=stops,split=ordered.split.to_numpy()))
    include=ordered.split.ne("warmup").to_numpy()
    labels=ordered.iloc[np.flatnonzero(include)]
    queries=pd.DataFrame(dict(event_position=np.flatnonzero(include),split=labels.split.to_numpy(),
                              target=labels.target.to_numpy()))
    queries=queries.join(personal.loc[labels.index,PERSONAL].reset_index(drop=True))
    ids=queries[["event_position","split"]].assign(request_id=labels.index.to_numpy())
    output.mkdir(exist_ok=False)
    events.to_parquet(output/"sequence_events.parquet",index=False)
    queries.to_parquet(output/"sequence_queries.parquet",index=False)
    ids.to_csv(output/"development_identity.csv",index=False)
    loader=FdsDataset(output,output/"development_identity.csv")
    for split in ("train","validation"):
        indices=loader.rows(split)
        if len(indices):
            loader.batch(indices[:32],16)
    return len(events),len(queries)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--train",type=Path,required=True)
    p.add_argument("--dev",type=Path)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    train=pd.read_parquet(a.train)
    if not train.split.isin(["warmup","train"]).all():
        p.error("Expected V4 training cohort with Warm-up")
    if a.dev is not None:
        dev=pd.read_parquet(a.dev)
        if not dev.split.isin(["warmup","validation"]).all():
            p.error("Expected development cohort with Warm-up")
        train=pd.concat([train,dev])
    print(export(train,a.output))


if __name__=="__main__":
    main()
