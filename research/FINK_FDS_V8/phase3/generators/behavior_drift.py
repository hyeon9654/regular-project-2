from .account_profile import *

def calendar(d,a,seed,role):
    # Drift is fixed before any label draw.
    n=len(d)
    c=a.account.to_numpy()
    env=a.env.to_numpy()
    d['env']=env
    idx=rng(seed,'changes').integers(0,5,int(c.max())+1)[c]
    drift=np.select([env=='one_off_high',env=='normal_shift',env=='long_shift'],
        ['return','abrupt',np.array(['growth','more','less','clock','payee'])[idx]],default='stable')
    if role!='comparison': drift[:]='stable'
    d['drift']=drift
    f=d.frac.to_numpy()
    f=np.where(drift=='more',np.sqrt(f),np.where(drift=='less',f**2,f))
    day=(d.lo+np.floor((d.hi-d.lo)*f)).astype(int).to_numpy()
    period=a.frequency.to_numpy()
    regular=(a.base.to_numpy()==5000000)&(d['rank'].to_numpy()%3==0)
    scheduled=day-((day-a.weekday.to_numpy())%period)
    use=regular&(scheduled>=d.lo.to_numpy())
    day[use]=scheduled[use]
    habit=(day%7==a.weekday.to_numpy())
    h=a.mu.to_numpy()+np.where(habit,0,1)+rng(seed,role,'clock').normal(size=n)*a.spread.to_numpy()
    h=np.where(use,a.mu.to_numpy()+rng(seed,role,'scheduled').normal(0,.25,n),h)
    delta=np.clip((day-127)/30,0,1)
    h+=np.where((drift=='clock')&(day>=127),9,0)+np.where((drift=='abrupt')&(day>=127),12,0)
    d['time']=day*DAY+(h%24*3600).astype(int)
    d['regular']=use
    d['change_at']=np.where(drift=='stable',-999,127)*DAY
    d['duration']=np.select([drift=='stable',drift=='return',drift=='growth'],[0,1,30],default=53)
    d['phase']=np.select([drift=='stable',day<127,day>=127+d.duration],['none','before','after'],default='during')
    d['factor']=np.select([drift=='growth',(drift=='abrupt')&(day>=127)],[1+5*delta,6.],default=1.)
    return d
