from recovery import *
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
plt.rcParams.update({'font.family':'Malgun Gothic','axes.unicode_minus':False,'axes.spines.top':False,'axes.spines.right':False})
def make(name,title,note,y):
    global fig,ax,path
    path=Path('figures')/(name+'.png')
    fig,ax=plt.subplots(figsize=(10,4.8),layout='constrained')
    fig.suptitle(title,weight='bold',fontsize=16)
    ax.set_title('합성 연구 · '+note,fontsize=10,pad=12)
    ax.set_ylabel(y)
    ax.grid(axis='y',alpha=.18)
    ax.set_axisbelow(True)
def savefig():
    if not path.exists(): fig.savefig(path,dpi=150)
    plt.close(fig)
make('21_coverage','장기 이력 추가 전후의 학습 가능 비중','동일 fit 100,000건 · 관찰 기간 충족 및 과거 5건 이상','거래 비중 (%)')
t=pd.read_csv('results/window_extension.csv')
for i,(v,color) in enumerate([('base','#2a5594'),('long','#008477')]):
    z=t[(t.role=='fit')&(t.version==v)&(t.days>=7)]
    bars=ax.bar(np.arange(5)+(i-.5)*.36,z.pct5,.35,label=['P3.1','P3.2'][i],color=color)
    ax.bar_label(bars,fmt='%.1f')
ax.set(xticks=range(5),xticklabels=['7일','30일','90일','180일','365일'],ylim=(0,116))
ax.legend(loc='upper right')
savefig()
make('22_maturity','정상 고액 경험이 늘어나는 시점','계좌 60개 · 각 15회 5만원 이후 2천만원 정상 이체 · 단계별 60회','정상 고액 이력 증가 (건/계좌)')
z=pd.read_csv('results/feedback_boundary.csv').groupby('stage',sort=False).normal_high_count.mean()
ax.step(range(8),z,where='post',color='#008477',lw=3)
ax.scatter(range(8),z,color='#185995')
ax.set(xticks=range(8),xticklabels=['거래 전','요청','검토 선정','소명','검토','정상 확정','수신 동시','수신 이후'],yticks=[0,1],ylim=(-.1,1.15))
savefig()
make('23_long','180일 동안의 금액 변화와 고정 대조군','추가 관찰 168,810건 · 4,000계좌 · 구간별 거래 금액을 계좌 기준액으로 나눈 중앙값','기준액 대비 배수')
e=pd.read_parquet('data/long/prehistory.parquet')
a=pd.read_parquet('data/long/trajectory_audit.parquet')
pr=pd.read_parquet('metadata/main_82031_G2_profiles.parquet').set_index('account')
e['ratio']=e.amount/e.account.map(pr.base)
for k,c in zip([.4,1.,1.6],['#008477','#185995','#cc5037']):
    s=e[a.initial_scale==k]
    z=s.groupby((s.time/DAY//15)*15).ratio.median()
    ax.plot(z.index,z.values,'o-',color=c,label=f'시작 {k}배 · {s.account.nunique()}계좌')
ax.axvline(-210,color='grey',ls='--')
ax.set_xlabel('fit 시작 기준 15일 구간 시작일 (일)')
ax.legend()
savefig()
