from common import *
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
plt.rcParams.update({'font.family':'Malgun Gothic','axes.spines.top':False,'axes.spines.right':False,
                     'axes.unicode_minus':False,'font.size':10,'text.color':'#1a3049','axes.edgecolor':'#b4c1cc'})
colors=['#205799','#018477','#ce5338','#b07716','#754d96','#4f738b','#b34975','#348577']
def r(name):return pd.read_csv('results/'+name+'.csv')
t=r('tune').groupby('name').mean(numeric_only=True)
pilot=r('pilot')
p=pilot[pilot.policy=='recall'].groupby('name').mean(numeric_only=True)
keys=['B0','B1','B2','B6','B7','A2','A5','A6']
tune='주 tune 20,000건 · 모델 시드 3개 평균'
ev='파일럿 18,000건 · 모델 42 · 조정 자료에서 동결한 탐지 기준'
ev3='파일럿 18,000건 · 모델 시드 3개 평균 · 동결 탐지 기준'
meta=meta('pilot42') if False else None
titles=[]
def begin(title,note,y):
    global ax,fig
    fig,ax=plt.subplots(figsize=(10,5))
    fig.subplots_adjust(left=.11,bottom=.19,top=.77,right=.96)
    titles.append(title)
    fig.text(.05,.9,f'{len(titles):02d}   {title}',fontsize=16,weight='bold')
    fig.text(.05,.825,'FINK  |  합성 연구  ·  '+note,fontsize=9,color='#48657b')
    ax.set_ylabel(y)
    ax.set_axisbelow(True)
    ax.grid(axis='y',alpha=.18)
def end():
    fig.savefig(f'figures/{len(titles):02d}.png',dpi=150)
    plt.close(fig)
def bar(s,digits=3):
    v=ax.bar(s.index.astype(str),s.values,color=colors[:len(s)])
    ax.bar_label(v,fmt=f'%.{digits}f',fontsize=9,padding=3)
    ax.margins(y=.19)
def line(x,y,key,i):
    ax.plot(x,y,'o-',ms=4,lw=1.8,label=key,color=colors[i])
def finish():
    ax.legend(frameon=False,ncol=3,fontsize=9)
    end()
begin('이력 범위에 따른 순위 성능',tune,'AP')
bar(t.loc[['base','thin','old','recent','B0'],'ap'].rename(index={'base':'P3.1','B0':'P3.2'}));end()
begin('기간과 표본 수를 함께 충족하는 요청','주 fit 100,000건 · 과거 5건 이상','거래 비중 (%)')
d=r('history')
for i,key in enumerate(['base','long']):
    s=d[(d.branch==key)&(d.role=='fit')&~d.bin.isin(['0','1-4'])].groupby('window',sort=False).covered.sum()
    line(['5분','1시간','24시간','7일','30일','90일','180일'],s.values/1000,['P3.1','P3.2'][i],i)
finish()
o=r('oneoff')
stages=['before','event','observed','appealed','confirmed','equal','received','end']
stage_labels=['직전','요청','관측 직후','소명','수신 직전','동시','수신 이후','36일 후']
note='stress 60계좌 · 15회 5만원 후 2천만원 · 단계별 독립 가상 질의'
def eventlines(names,metric,divisor=1):
    for i,name in enumerate(names):
        z=o[(o.amount==20000000)&(o.policy==name)].set_index('stage').loc[stages]
        line(stage_labels,z[metric]/divisor,name,i)
    finish()
begin('일회성 고액 이후 30일 평균과 중앙값',note,'계좌 중심 평균 (만원)')
eventlines(['A1','A2','clip'],'mean',10000)
q=pd.read_parquet('data/tune_summary.parquet')
begin('과거 30일 기준 현재 거래 금액의 백분위','주 tune 20,000건 · 결측 제외','클래스별 비중 (%)')
for i,g in q.groupby('target'):
    s=g.M__d30_pct.dropna()
    ax.hist(s*100,bins=np.linspace(0,100,21),weights=np.full(len(s),100/len(s)),histtype='step',lw=2,label=f'{int(i)} n={len(s):,}')
ax.set_xlabel('중간 순위 백분위 (%)');finish()
tab=pd.crosstab(q.account,q.H__hour,normalize='index')
tab=tab.loc[q.account.value_counts().nlargest(60).index]
tab=tab.loc[tab.idxmax(axis=1).sort_values().index]
begin('계좌별 활동 시간대',f'주 tune 거래량 상위 60계좌 · {q.account.isin(tab.index).sum():,}건','최빈 시간순 계좌')
ax.grid(False)
fig.colorbar(ax.imshow(tab*100,aspect='auto',cmap='viridis'),ax=ax,label='계좌 내 비중 (%)')
ax.set(xlabel='시각 (시)',xticks=range(0,24,2));end()
s=r('segments')
def segments(field,names,levels,labels):
    for i,name in enumerate(names):
        z=s[(s.field==field)&(s.name==name)].set_index('value').loc[levels]
        line(labels,z.fpr*100,name,i)
    finish()
begin('새벽 1시와 5시의 정상 오경보',ev+' · 정상 562 / 476건','FPR (%)')
segments('hour',['B0','B2','B7'],['1.0','5.0'],['1시','5시'])
begin('최근 7일 거래 수와 오경보',ev,'FPR (%)')
segments('freq',['B0','B3','B7'],['(-1.0, 0.0]','(0.0, 4.0]','(4.0, 9.0]','(9.0, 19.0]'],['0건','1~4건','5~9건','10~19건'])
begin('같은 수취처 이력별 오경보',ev+' · 이체만','FPR (%)')
segments('payee',['B0','B4','B7'],['(-1.0, 0.0]','(0.0, 2.0]','(2.0, 5.0]','(5.0, inf]'],['신규','1~2건','3~5건','6건 이상'])
begin('갱신 방식별 순위 성능',tune,'AP')
bar(t.loc[['A0','A1','A2','A3','A4_90','A5','A6'],'ap']);end()
begin('시간 감쇠 반감기',tune,'AP')
line([7,14,30,60,90],t.loc[['A4_'+str(h) for h in [7,14,30,60,90]],'ap'],'A4',1)
ax.set_xlabel('반감기 (일)');end()
begin('2천만원 사례의 행동 기준 이동',note+' · 이력이 있는 계좌만','계좌 중심 평균 (만원)')
eventlines(['A0','A3','A4_30','A5','A6'],'mean',10000)
begin('동일 고액 질의의 확정 전후 점수',note,'평균 위험 점수')
eventlines(['A1','A2','A5','A6'],'score')
begin('급격한 정상 행동 변화 이후',ev+' · 정상 2,084건','7일 이동 FPR (%)')
g=r('rolling')
for i,name in enumerate(['B0','B7','A2','A5']):
    z=g[(g.name==name)&(g.drift=='abrupt')&(g.day>=6)]
    line(z.day,z.fpr*100,name,i)
ax.set_xlabel('변화 후 경과일');finish()
begin('사후 정상 거래만 남긴 경우와 중심값 차이','파일럿 18,000건 · 두 통계가 모두 있는 행 · 시드별 평균','평균 절대차 (만원)')
bar(r('contamination').groupby('name').mae.mean().loc[['A1','normalMean','A2','A5','defined','clip']]/10000,1);end()
begin('확정 결과 수신이 늦을 때 프로필 가용성',ev+' · A5 30일 창','중심값 사용 가능 비중 (%)')
z=r('delay').groupby('delay').present.sum()/180
line(z.index,z,'A5',0)
ax.set_xlabel('기존 수신일에 더한 지연 (일)');end()
begin('피처 그룹을 하나씩 추가한 결과',tune,'AP')
bar(t.loc[['B'+str(i) for i in range(8)],'ap']);end()
begin('결합 모델에서 그룹을 하나씩 제거',tune,'AP')
bar(t.loc[['B7']+[k for k in t.index if k.startswith('drop_')],'ap']);end()
begin('정밀도와 탐지율','파일럿 18,000건 · 양성 180건 · 모델 42','Precision')
z=r('pr')
for i,name in enumerate(['B0','B1','B2','B7','A2']):
    j=z[z.name==name]
    ax.step(j.recall,j.precision,where='pre',label=name,color=colors[i])
ax.set_xlabel('Recall');finish()
begin('동일 탐지율에서의 오경보','파일럿 18,000건 · TP 164건 이상 사후 진단 · 시드 3개 평균','FP (건)')
bar(p.loc[keys,'matched_fp'],0);end()
begin('500만원 초과 정상거래 오경보',ev3,'FPR (%)')
bar(100*p.loc[keys,'high_fpr'],1);end()
begin('5만원 이하 이상거래 탐지',ev3,'Recall (%)')
bar(100*p.loc[keys,'small_recall'],1);end()
z=s[(s.field=='env')&(s.value=='unseen_account')].set_index('name')
begin('처음 관찰하는 계좌의 오경보',ev+f" · 해당 {int(z.n.iloc[0]):,}건",'FPR (%)')
bar(z.loc[keys,'fpr']*100,1);end()
begin('모델 시드 변동과 계좌 단위 불확실성','파일럿 18,000건 · 점은 모델 시드, 선은 42의 계좌 재표집 95% 구간','FPR (%)')
z=r('bootstrap');z=z[z.metric=='fpr'].set_index('name')
for i,k in enumerate(['B0','B2','B7','A2','A5','A6']):
    ax.vlines(i,100*z.loc[k,'lower'],100*z.loc[k,'upper'],color=colors[0],lw=3)
    ax.scatter(i+np.array([-.09,0,.09]),100*pilot[(pilot.policy=='recall')&(pilot.name==k)].fpr,c=colors[1:4])
ax.set_xticks(range(6),['B0','B2','B7','A2','A5','A6']);end()
begin('피처 계산과 모델 예측의 처리 시간','피처 150,000행 · 예측 tune 20,000행 · CPU 2스레드 설정 · 로그 축','마이크로초 / 거래')
vals=[json.loads(Path('logs/'+k+'.json').read_text())['us_row'] for k in ['base','long']]+t.loc[['B0','B2','B7'],'predict_us'].tolist()
ax.bar(['기본 피처','장기 피처','B0 예측','B2 예측','B7 예측'],vals,color=colors[:5])
ax.set_yscale('log');end()
Path('reports/figures.md').write_text('# 실험 그래프\n\n'+'\n\n'.join(f'## {i}. {k}\n\n![{k}](../figures/{i:02d}.png)' for i,k in enumerate(titles,1)),encoding='utf8')
print(len(titles))
