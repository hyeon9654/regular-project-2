from scripts.load import *
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt

plt.rcParams.update({'font.family':'Malgun Gothic','axes.spines.top':False,'axes.spines.right':False,
 'axes.unicode_minus':False,'axes.titleweight':'bold','font.size':10,'text.color':'#193249',
 'axes.labelcolor':'#193249','axes.edgecolor':'#a7b6bd','savefig.dpi':140})
blue,teal,red,gold='#23539a','#0b8879','#d64a37','#cf8625'
d=primary()
g1=pd.read_parquet('data/development/G1_82031.parquet')
g=d[d.role=='comparison'].copy()
a=g1[g1.role=='comparison']
b=d[d.role=='fit']
fit=g1[g1.role=='fit']
prefix='results/main_82031_G2_'
titles={}
def canvas(key,title,desc,ylabel,cols=1):
    global fig,out
    fig,ax=plt.subplots(1,cols,figsize=(10.5,5.3))
    fig.subplots_adjust(left=.115,right=.96,top=.78,bottom=.19,wspace=.3)
    fig.text(.045,.905,title,fontsize=16,weight='bold')
    fig.text(.045,.838,'FINK   /   합성 연구   ·   '+desc,fontsize=10,color='#526577')
    for item in np.atleast_1d(ax):
        item.set_ylabel(ylabel)
        item.grid(axis='y',alpha=.18)
        item.set_axisbelow(True)
    out=Path('figures')/(key+'.png')
    titles[key]=title
    return ax

def end():
    fig.savefig(out)
    plt.close(fig)

def bars(ax,labels,v,color=blue):
    bb=ax.bar(labels,v,color=color,width=.65)
    ax.bar_label(bb,labels=[f'{k:,.2f}' if isinstance(k,float) else f'{k:,}' for k in v],padding=3,fontsize=9)
    ax.margins(y=.17)

blocks=pd.read_csv('../results/blocks.csv')
r=blocks[(blocks.split=='validation')&(blocks.key=='terminal')]
r0=r[(r.target==1)&(r.value=='True')].n.sum()/r[r.target==1].n.sum()
ax=canvas('01_generation','마지막 위치에 놓인 양성 거래','G0 검증 양성 450건 · G1/G2 비교 양성 각 900건 · G2는 개입 전 배정 위치','양성 중 마지막 위치 (%)')
bars(ax,['G0','G1','G2'],[100*r0,100*a.loc[a.target==1,'last'].mean(),100*(g[g.target==1].pos==g[g.target==1].length-1).mean()],[red,blue,teal])
end()
for i,(col,label) in enumerate([('length','묶음 길이 (건)'),('pos','배정 순서 (0부터)')],2):
    ax=canvas(f'{i:02d}_slot',label+'별 양성률','G1/G2 비교 각 90,000건 · 기준선 1% · 개입 전 묶음','양성률 (%)')
    for data,name,c in [(a,'G1',blue),(g,'G2',teal)]:
        s=data.groupby(col).target.mean()*100
        ax.plot(s.index,s,'o-',label=name,color=c)
    ax.axhline(1,color='grey',ls='--')
    ax.set(xlabel=label,ylim=(0,None))
    ax.legend()
    end()
ax=canvas('04_prior','양성 거래 직전 7일 요청 수','G0 Validation n=450 · G1/G2 비교 각 n=900 · 15 이상 통합','양성 거래 비중 (%)')
for v,name,c in [(np.full(450,9),'G0',red),(a.prior7[a.target==1],'G1',blue),(g.n_10080m[g.target==1].fillna(-1),'G2',teal)]:
    t=pd.Series(v).clip(upper=15).value_counts(normalize=True).sort_index()
    ax.plot(t.index,100*t,'o-',label=name,color=c)
ax.set_xlabel('거래 수 (건) · -1은 관찰 기간 미달')
ax.legend()
end()
for key,label in [('05_amount','금액'),('06_clock','시간대')]:
    ax=canvas(key,'정상·이상 거래의 '+label+' 분포','G2 비교 · 정상 89,100건 / 이상 900건','집단별 비중 (%)')
    for y,t in g.groupby('target'):
        kw=dict(label=['정상','이상'][y],color=[blue,red][y])
        if key=='05_amount':
            ax.hist(t.amount,bins=np.geomspace(100,2e8,50),weights=np.full(len(t),100/len(t)),histtype='step',lw=2,**kw)
            ax.set(xscale='log',xlabel='거래 금액 (원, 로그 눈금)')
        else:
            s=t.hour.value_counts(normalize=True).sort_index()
            ax.plot(s.index,100*s,'o-',**kw)
            ax.set(xlabel='시각 (시)',xticks=range(0,24,2))
    ax.legend()
    end()
summary=pd.read_csv(prefix+'accounts.csv').query('account<5000')
for key,col,label,unit in [('07_account_amount','median','계좌별 금액 중앙값','원 · 로그 눈금'),('09_frequency','n','계좌별 거래 횟수','건'),('10_span','days','계좌별 첫 거래부터 마지막 거래까지','일')]:
    ax=canvas(key,label,'G2 주 계좌 5,000개 · Warm-up 포함 264,000건','계좌 수 (개)')
    bins=32
    if col=='median':
        bins=np.geomspace(summary[col].min(),summary[col].max(),40)
        ax.set_xscale('log')
    ax.hist(summary[col],bins=bins,color=teal,edgecolor='white')
    ax.set_xlabel(unit)
    end()
tab=pd.crosstab(g.account,g.hour,normalize='index')
tab=tab.loc[g.account.value_counts().nlargest(60).index]
tab=tab.loc[tab.idxmax(axis=1).sort_values().index]
ax=canvas('08_heatmap','계좌별 시간대 활동 비중',f'G2 비교 · 요청 수 상위 60계좌 · n={g.account.isin(tab.index).sum():,}건 · 최빈 시각 순','계좌 순위')
ax.grid(False)
im=ax.imshow(100*tab,aspect='auto',cmap='viridis')
fig.colorbar(im,ax=ax,label='계좌 내 비중 (%)')
ax.set(xlabel='시각 (시)',xticks=range(0,24,2))
end()
w=pd.read_csv(prefix+'windows.csv').query("role=='comparison'")
ax=canvas('11_windows','기간별 이력 가용성','G2 비교 90,000건 · 요청 기준 · 기간 충족과 관측 건수를 분리','요청 수 (건)')
bottom=np.zeros(8)
for key,label,c in [('eligible5','5건 이상',teal),('sparse','5건 미만',gold),('insufficient_age','기간 미달','#b9c8d8')]:
    ax.bar(['5분','1시간','24시간','7일','30일','90일','180일','365일'],w[key],bottom=bottom,label=label,color=c)
    bottom+=w[key].values
ax.set_ylim(0,115000)
ax.legend(ncol=3)
end()
axes=canvas('12_scenarios','시나리오별 표본 수','G2 비교 90,000건 · N 정상 / F 이상 · 패널별 세로축 다름','거래 수 (건)',2)
for y,ax in enumerate(axes):
    s=g[g.target==y].scenario.value_counts().sort_index()
    bars(ax,s.index,s.values,[blue,red][y])
end()
for key,filter_col,val,title in [('13_return','scenario','N2','일회성 정상 고액과 복귀'),('14_regular','scenario','N3','반복 고액 거래'),('15_growth','drift','growth','30일간 점진적 금액 증가'),('16_clock','drift','clock','활동 시간대 이동')]:
    sample=g[g[filter_col]==val]
    ids=sample.account.value_counts().index
    if val=='N2': ids=sample[sample.base==50000].account.unique()
    acct=ids[0]
    t=d[(d.account==acct)&(d.time>=60*DAY)]
    ax=canvas(key,title,f'G2 사례 1계좌 · 60일 이후 {len(t):,}건 · 녹색은 해당 조건, 적색은 이상','시각 (시)' if val=='clock' else '금액 (원, 로그 눈금)')
    y=t.hour if val=='clock' else t.amount
    ax.plot(t.time/DAY,y,color='#bccad8',lw=.9)
    ax.scatter(t.time/DAY,y,color=np.where(t.target==1,red,np.where(t[filter_col]==val,teal,blue)),s=22)
    if val!='clock': ax.set_yscale('log')
    if val in ('growth','clock'): ax.axvline(127,ls='--',color=gold)
    ax.set_xlabel('관찰 일차 (일)')
    end()
z=g[g.available.notna()]
ax=canvas('17_delay','합성 피드백 이용 가능 시점',f'G2 비교 · 최종 확정 {len(z):,}건 / 90,000건 · 미확정·분쟁 제외','거래 수 (건)')
bars(ax,['당일','1일','7일','30일'],((z.available-z.time)//DAY).value_counts().sort_index().values,teal)
end()
ax=canvas('18_shift','학습·비교의 누적 금액 분포','G2 fit 100,000건 · comparison 90,000건 · 전체 클래스','누적 비중 (%)')
for t,k,c in [(b,'fit',blue),(g,'comparison',red)]:
    ax.plot(np.sort(t.amount),np.arange(1,len(t)+1)*100/len(t),label=k,color=c)
ax.set(xlabel='금액 (원, 로그 눈금)',xscale='log')
ax.legend()
end()
s=pd.read_csv('results/overlap.csv').query("role=='comparison'")
ax=canvas('19_overlap','정상·이상 관측 분포의 공통 면적','G2 비교 · 정상 89,100건 / 이상 900건 · 구간별 두 비중의 최솟값 합','중첩 (%)')
bars(ax,['로그 금액','시간','유형','7일 건수','수취처 이력'],(s.overlap*100).tolist(),teal)
end()
ax=canvas('20_dependence','구조 정보만 사용하는 진단 분류기','깊이 4 · 각 생성기 비교 표본 시드당 6,000건 / 본실험 90,000건','AUROC')
for i,(name,c) in enumerate([('G1',blue),('G2',teal)]):
    values=[json.loads(Path(f'results/{k}_{s}_{name}_gate.json').read_text())['auc'] for k,s in [('pilot',42),('pilot',77),('pilot',202),('main',82031)]]
    ax.bar(np.arange(4)+.36*(i-.5),values,width=.35,label=name,color=c)
ax.axhline(.5,ls='--',color=red)
ax.set(ylim=(0,.7),xticks=range(4),xticklabels=['42','77','202','본실험 82031'])
ax.legend(ncol=2)
end()
Path('reports/figures.md').write_text('# 합성 데이터 시각화\n\n'+'\n\n'.join(f'![{titles[k]}](../figures/{k}.png)' for k in sorted(titles)),encoding='utf8')
print(len(titles))
