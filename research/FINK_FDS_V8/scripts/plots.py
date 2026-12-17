from data import *
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.ticker import PercentFormatter

plt.rcParams.update({'font.family':'Malgun Gothic','axes.unicode_minus':False,
    'axes.spines.top':False,'axes.spines.right':False,'axes.titleweight':'bold',
    'axes.titlepad':12,'font.size':10,'axes.labelcolor':'#263a54','text.color':'#172f49'})
blue,red,green,gold='#27569c','#d44d36','#008579','#be7c1e'
raw,a,b=load()
rates=pd.read_csv(out/'error_rates.csv')
def canvas(title,n=1,size=(10,5)):
    global fig
    fig,ax=plt.subplots(1,n,figsize=size,layout='constrained')
    fig.suptitle(title,fontsize=15,weight='bold',x=.055,ha='left')
    for axis in np.atleast_1d(ax):
        axis.grid(axis='y',alpha=.18)
        axis.set_axisbelow(True)
    return ax


def finish(key):
    fig.savefig(home/'figures'/(key+'.png'),dpi=155)
    plt.close(fig)


for key,title in [('amount','거래 금액 분포'),('hour','시간대 분포')]:
    axes=canvas(title+'  |  클래스별 거래 비중 (%)',2,(12,4.6))
    for ax,(name,d) in zip(axes,[('Train',a),('Validation',b)]):
        for target,g in d.groupby('target'):
            label=('이상' if target else '정상')+f'  n={len(g):,}'
            if key=='amount':
                ax.hist(g.amount,bins=np.geomspace(10000,12e6,44),weights=np.ones(len(g))*100/len(g),
                        histtype='step',lw=2,color=[blue,red][target],label=label)
                ax.set(xscale='log',xlabel='원 · 로그 눈금',xticks=[1e4,1e5,1e6,1e7],
                       xticklabels=['1만','10만','100만','1,000만'])
            else:
                ax.plot(g.hour.value_counts(normalize=True).sort_index()*100,'o-',ms=3,color=[blue,red][target],label=label)
                ax.set(xlabel='거래 시각 (시)',xticks=range(0,24,2))
        ax.set_title(name)
        ax.legend(frameon=False)
    finish(key)

for key,title,y in [('hour','시간대별 오경보율',0),('amount_bin','금액별 오경보율',0),('request_type','거래 유형별 미탐률',1)]:
    sub=rates[(rates.target==y)&(rates.feature==key)]
    ax=canvas(title+'  |  Validation · 각 구간의 '+('이상' if y else '정상')+' 건수가 분모',size=(12,5))
    series=['V2','X3','C3','mlp','ft'] if y else ['V2','five']
    for i,k in enumerate(series):
        g=sub[sub.model==k].copy()
        if key=='amount_bin':
            g=g.set_index('value').loc[['<=100k','100-500k','500k-1M','1-5M','>5M']].reset_index()
        x=np.arange(len(g))
        ax.bar(x+(i-(len(series)-1)/2)*.8/len(series),g.rate*100,.78/len(series),
               color=[blue,red,green,gold,'#6a5099'][i],label='5개 공통' if k=='five' else k)
    ax.set_xticks(x,[f'{v}\n{n:,}' for v,n in zip(g.value,g.n)],fontsize=8)
    ax.set(ylabel='오류율 (%)',xlabel={'hour':'시각 (시)','amount_bin':'금액 (원, k=천, M=백만, 상한 포함)','request_type':'유형 · 입금 양성 없음'}[key]+' / 아래 숫자는 n')
    ax.legend(ncol=len(series),frameon=False)
    finish('rate_'+key)

axes=canvas('7일 이력 분포  |  클래스별 거래 비중 (%)',2,(11,4.6))
for target,ax in enumerate(axes):
    for d,label,c in [(a,'Train',blue),(b,'Validation',red)]:
        s=d.loc[d.target==target,'request_count_7d']
        ax.bar(np.arange(10)+(-.19 if c==blue else .19),100*s.value_counts(normalize=True).reindex(range(10),fill_value=0),.38,color=c,label=f'{label} n={len(s):,}')
    ax.set(title=['정상','이상'][target],xlabel='직전 7일 요청 수 (건)',xticks=range(10))
    ax.legend(frameon=False)
finish('history')
dr=pd.read_csv(out/'drift.csv').pivot(index='feature',columns='target',values='ks')
dr=dr.loc[dr.max(axis=1).nlargest(12).index[::-1]]
ax=canvas('Train → Validation  |  최대 KS 상위 12개 · 결측 제외',size=(11,6))
for y,col in enumerate([blue,red]):
    ax.barh(np.arange(len(dr))+.36*y,dr[y],.34,color=col,label=['정상 189,000 / 44,550','이상 21,000 / 450'][y])
ax.set(yticks=np.arange(len(dr))+.18,yticklabels=dr.index,xlabel='KS 거리 (0~1) · 범례는 결측 제거 전 건수')
ax.legend(frameon=False,loc='lower right')
finish('shift')
tab=pd.read_csv(out/'upset.csv',dtype={'mask':str})
fig=plt.figure(figsize=(13,6),layout='constrained')
gs=fig.add_gridspec(2,2,height_ratios=[2,1])
for j in range(2):
    g=tab[(tab.target==j)&(tab['mask']!='00000')].sort_values('n',ascending=False)
    ax=fig.add_subplot(gs[0,j])
    x=np.arange(len(g))
    bars=ax.bar(x,g.n,color=[blue,red][j])
    ax.bar_label(bars,fontsize=8)
    ax.set(xticks=[],title=['오경보 · 정상 44,550건','미탐 · 이상 450건'][j],ylabel='배타적 교집합 (건)',ylim=(0,g.n.max()*1.15))
    mat=fig.add_subplot(gs[1,j],sharex=ax)
    for i,s in enumerate(g['mask']):
        idx=np.flatnonzero(np.array(list(s))=='1')
        mat.scatter([i]*5,range(5),color='#dfe5ed',s=25)
        mat.plot([i]*len(idx),idx,'o-',color=[blue,red][j],ms=6)
    mat.set(yticks=range(5),yticklabels=['V2','X3','C3','MLP','FT'],ylim=(4.6,-.6))
    mat.spines[['bottom','left']].set_visible(False)
fig.suptitle('Validation  |  표시한 모델만 오류인 거래 · 기존 임계값',fontsize=15,weight='bold')
finish('upset')

names=['V2','ML02_transaction_hour_deviation_42','ML03_all_42','ML10_hour_42','ML13_combo_42']
labels=['V2','시간 편차','계좌 피처','시간 가중','결합']
pr=pd.read_csv(out/'pr.csv.gz')
ax=canvas('Precision–Recall  |  Validation 45,000건 · 양성 450건')
for k,label in zip(names,labels):
    g=pr[pr.model==k]
    ax.step(g.recall,g.precision,where='pre',label=label)
ax.set(xlabel='Recall',ylabel='Precision',xlim=(0,1),ylim=(0,1.02))
ax.legend(frameon=False,ncol=3)
finish('pr')
t=pd.read_csv(out/'thresholds.csv')
g=t[t.policy=='R409'].set_index('model').loc[names]
ax=canvas('TP 409건 이상  |  Validation 정상 44,550건 · 동점 포함')
bars=ax.bar(labels,g.fp,color=[blue,green,green,green,red])
ax.bar_label(bars,labels=[f'FP {r.fp:,} · TP {r.tp}' for r in g.itertuples()])
ax.set(ylabel='오경보 (건)',ylim=(0,2700))
finish('matched')
acc=pd.read_csv(out/'accounts.csv')
ax=canvas('계좌별 오경보 누적 점유율  |  정상 44,550건 · 계좌 4,500개')
for k,c in [('V2',blue),('five',red)]:
    s=acc[(acc.target==0)&(acc.model==k)]
    ax.plot(s['rank'],s.errors.cumsum()/s.errors.sum()*100,color=c,label=f'{k} FP {s.errors.sum():,}')
    print(k,len(s),s.errors.max(),(s.errors>0).sum(),s.errors.head(450).sum())
ax.set(xlabel='모델별 오경보가 많은 계좌부터 (순위)',ylabel='누적 비중 (%)')
ax.legend(frameon=False)
finish('accounts')
r=pd.read_csv(out/'rules.csv')
ax=canvas('묶음 길이와 라벨  |  직전 7일 요청 수별 양성률 · 막대 위는 구간 n')
for name,j,c in [('train',0,blue),('validation',1,red)]:
    g=r[(r.feature=='request_count_7d')&(r.split==name)].copy()
    g=g[g.value.astype(float).isin([7,8,9])].sort_values('value')
    bars=ax.bar(g.value.astype(float)+.34*(j-.5),100*g.risk,.33,label=name,color=c)
    ax.bar_label(bars,labels=[f'n={n:,}' for n in g.n])
ax.set(xticks=[7,8,9],xlabel='직전 7일 요청 수 (건)',ylabel='양성률 (%)',ylim=(0,105))
ax.legend(frameon=False)
finish('rules')
