from generators.account_profile import *
paths=[Path('data/warmup'),Path('data/development/base'),Path('data/validation')]
def tables(name):
    return pd.concat([pd.read_parquet(p/(name+'.parquet')) for p in paths],ignore_index=True)
def primary():
    d=tables('transactions')
    for name in ['audit','split','feedback','confirmed_history','features']:
        a=tables(name)
        assert np.array_equal(d.request,a.request)
        for col in a.columns.difference(d.columns):
            d[col]=a[col]
    return d.sort_values(['account','time']).reset_index(drop=True)
