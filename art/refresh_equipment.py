"""1.2 equipment models; preserve prior antenna profiles and approved atlases."""
from upgrade_models import *
import re
from PIL import Image
P=AS/'textures/block/gear'; I=AS/'items'; J=AS/'models'; D=MOD/'src/main/resources/data/hamradio'
T={'personal_panel':'c7758b710d3b4cdab98bc815cdc4762a','repeater':'ce5572e87c84470fa93e4fe2542ddbbe','cables':'ef53a6b0d6844c3aa2decf1da39bb562','portable_hf':'50b2685a4ca348f0a6d281f3c625b598','uv_antenna':'aa94c5824afd49a79a01c8b317a32349','th_d72a':'6859d5a03595429e841ddfd1b77cd7e6','ftm_500dr':'7422e281b5b642fc89edf256f69fa51a','ic_7760':'2865822e7a2448f6957b987e84225d69','battery':'73592e4bc68a4936a0b52dd5e99ea07f','solar_panel':'548aafebacee4f5c8ac7d1a4d9b06011','handheld':'7bcd33a362a74aed8814d35360b12262','base':'7d760e9583b24a909b3938a8ef10ace5',**{k:v for k,v in IDS.items() if k!='wind_turbine'}}
TEX=dict(zip(list(T)[:8], 'handheld base base rubber_duck gp th_d75a ic_2730a ic_7610'.split()))
VIEW=load(J/'item/uv_k5.json').get('display') or load(ROOT/T['personal_panel']/'model.json').get('display')
VIEW=VIEW or {'gui':{'rotation':[18,205,0],'scale':[.74]*3},'firstperson_righthand':{'rotation':[0,180,0],'scale':[.68]*3},'firstperson_lefthand':{'rotation':[0,180,0],'scale':[.68]*3},'thirdperson_righthand':{'scale':[.6]*3},'thirdperson_lefthand':{'scale':[.6]*3},'ground':{'scale':[.38]*3}}
def tex(k):return 'hamradio:block/gear/'+TEX.get(k,k if k!='microwave_dish' else 'yagi')
def define(k,path):save(I/(k+'.json'),{'model':{'type':'minecraft:model','model':'hamradio:'+path}})
def emit(k,e,path,display=None):save(J/(path+'.json'),model(e,tex(k),display))
def snapshot(k,e,part='model',display=None):
 t=ROOT/T[k];t.mkdir(exist_ok=True)
 if not (t/'texture.png').exists():shutil.copyfile(P/(TEX.get(k,k)+'.png'),t/'texture.png')
 if not (t/'model.bbmodel').exists():
  save(t/'model.bbmodel',{'meta':{'format_version':'4.10','model_format':'java_block','box_uv':False},'name':k,'textures':[{'id':'0','name':'texture.png','path':'texture.png','relative_path':'texture.png','uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,k))}],'elements':[],'outliner':[],'display':display or {}})
 if part=='model':editable(t,e,k,[('geometry',len(e))]);q=load(t/'model.bbmodel');q['display']=display or {};save(t/'model.bbmodel',q)
 save(t/(part+'.json'),model(e,'texture',display))
def new(k,e,block=True,burn=None):
 snapshot(k,e,display=VIEW); emit(k,e,('block/' if block else 'item/')+k,VIEW); define(k,('block/' if block else 'item/')+k)
 if burn:
  snapshot(k,burn,'burnt');emit(k,burn,'special/'+k+'_burnt');define(k+'_burnt','special/'+k+'_burnt')
def c(e,n,a,b,m):e.append(box(n,a,b,m))
def faint(e,n,a,b,r=False):
 c(e,n,a,b,'black' if r else 'seal')
def handset(k,i):
 e=[];x=.45*(i%4);right=i%4 in (1,2);a=10.65 if right else 5.35; q=16-a
 c(e,'机身',[4-x,0,5],[12+x,12.85,10.8],'charcoal');c(e,'前框',[4.35-x,.6,4.55],[11.65+x,12.35,5.1],'dark');
 c(e,'液晶',[4.9-x,8.45-i%3*.6,4.45],[11.1+x,11.65,4.56],('screen','blue','amber','front')[i%4]);
 for col in range(3+(i%5==0)):
  for row in range(3+i%2):
   xx=5.05+col*1.65;yy=2.4+row*1.22;c(e,'功能按键',[xx,yy,4.24],[xx+1.08,yy+.74,4.58],('edge','charcoal','alloy')[(row+col+i)%3]);
 for j in range(2+i%4):c(e,'格栅',[5.2,1.06+j*.22,4.4],[10.8,1.19+j*.22,4.56],'black')
 c(e,'背电池盖',[4.5-x,1+i%3*.5,10.7],[11.5+x,11.9,11.25],'tread');c(e,'背夹',[6.2+i%4*.64,5.5,11.17],[8.1+i%4*.64,11.6,12],'edge')
 c(e,'PTT',[3.42-x,7.1,6],[4-x,10.45,8.65],'tread');c(e,'附件盖',[12+x,4.2+i%3,6.1],[12.3+x,7.3+i%3,9.25],'black')
 c(e,'旋钮',[q-1.05,12.7,6.6],[q+1.05,14.1+i%3*.22,8.8],'tread');c(e,'天线座',[a-.9,12.65,6.7],[a+.9,13.7,8.5],'black');c(e,'接点',[a-.38,13.65,7.22],[a+.38,13.86,7.98],'brass');return e,a
PORTS={'ic_7610':[3.25,5.5],'ic_9700':[3.25,5.5,7.75],'ic_7760':[3.25,5.5,7.75,10.0],'ts_990s':[3.25,5.5,7.75,10.0],'ts_890s':[3.25,5.5],'ftdx101d':[3.25,5.5,7.75],'ftdx10':[3.25],'ft_710':[3.25],'ts_590sg':[3.25,5.5],'ft_991a':[3.25,5.5],'ic_7100':[3.25,5.5],'ic_905':[]}
RX={'ic_7610':[(8,'RX IN'),(10,'RX OUT')],'ic_7760':[(3.25,'RX IN'),(5.5,'RX OUT')],'ts_890s':[(8,'RX IN'),(10,'RX OUT')],'ts_990s':[(3.25,'RX IN'),(5.5,'RX OUT')],'ftdx101d':[(10,'RX IN')],'ic_7300mk2':[(8,'RX IN'),(10,'RX OUT')]}
def table(k,i,b=False):
 e=[];h=6.6+i%4*.42; black='charcoal' if not b else 'dark';w=9.3+i%4*.5
 c(e,'金属机箱',[.6,.75,2.2],[15.4,h,13],black);c(e,'背板内沿',[.6,1.1,12.95],[15.4,h-.25,13.15],'dark')
 for x in (1.15,13.0):
  for z in (3,10.4):c(e,'底脚',[x,0,z],[x+1.85,.8,z+1.75],'tread')
 c(e,'正框',[.8,1.1,1.7],[15.2,h-.24,2.25],black)
 for x in range(1,15,2):c(e,'顶盖散热槽',[x,h,6+i%3],[x+.65,h+.12,11.6],'vent')
 if k=='repeater':
  for y,m in [(2.1,'red'),(4.1,'live')]:
   c(e,'双频显示',[2.9,y,1.51],[8.2,y+1.4,1.74],'black' if b else 'screen');c(e,'收发灯',[8.5,y+.2,1.47],[9.33,y+1.08,1.73],'black' if b else m)
  for y in range(2,6):c(e,'正面通风栅',[10,y,1.59],[14.3,y+.46,1.76],'vent')
  for x in (.15,15.25):c(e,'机架耳',[x,1,1.65],[x+.6,6.8,2.6],'edge')
 else:
  c(e,'显示屏框',[1.15,3.04,1.54],[w,h-.5,1.76],'black')
  c(e,'频率屏',[1.42,3.27,1.45],[w-.23,h-.69,1.57],'black' if b else ('blue','screen','front','amber')[i%4]);
  if not b:
   for j in range(2+i%4):c(e,'频率刻度',[1.74+j*(w-2.3)/6,3.52,1.414],[2.13+j*(w-2.3)/6,3.85+i%3*.15,1.458],('live','silver','lime','blue')[i%4])
  x=12.2+i%3*.49;r=1.18+i%4*.22
  c(e,'主旋钮',[x-r,2.05,0.18],[x+r,3.42+r,1.73],'tread');c(e,'旋钮刻线',[x+.1,2.85+r,.08],[x+.36,3.23+r,.20],'alloy')
  for j in range(4+i%5):
   xx=1.35+j*1.06;c(e,'功能按键',[xx,1.51+(i%3)*.13,1.24],[xx+.76,2.19+(i%3)*.13,1.79],('edge','charcoal','amber')[(j+i)%3]);
  if k=='ic_7760':
   c(e,'分体控制头隔缝',[.7,6.31,1.8],[15.28,6.54,5.7],'black');c(e,'射频机箱上台阶',[.82,6.6,5.9],[15.18,7.15,12.98],'dark')
 ports=PORTS.get(k,[3.25,5.5] if k=='repeater' else [3.25]);Y=3.35
 c(e,'供电座',[12.3,2.42,12.85],[14.7,4.26,13.36],'black');c(e,'供电插脚',[13.26,3.13,13.33],[13.74,3.57,13.67],'silver')
 for x in ports+[q[0] for q in RX.get(k,[])]:
  y=5.15 if (x,x) not in () and x in {q[0] for q in RX.get(k,[])} else Y
  if b:faint(e,'焦斑',[x-1.03,y-1.07,13.15],[x+1.17,y+1,13.18],False);faint(e,'炭化',[x-.64,y-.76,13.18],[x+.93,y+.61,13.22],True)
  c(e,'同轴固定座',[x-.72,y-.68,13],[x+.72,y+.68,13.4],'edge');c(e,'同轴环',[x-.50,y-.5,13.40],[x+.5,y+.5,13.78],'alloy');c(e,'同轴中心',[x-.22,y-.24,13.78],[x+.22,y+.24,13.83],'seal' if b else 'brass')
 if k in ('ftm_500dr','repeater','ic_905'):
  c(e,'风扇或远端接口框',[8.64,2.05,13],[11.75,5.68,13.18],'edge')
  for y in (2.4,3.0,3.6,4.2,4.8,5.4):c(e,'风扇网',[8.8,y,13.18],[11.55,y+.14,13.33],'black')
 return e

def simple(k,b=False):
 e=[]
 if k=='personal_panel':
  c(e,'深灰薄壳',[4.18,.7,6.65],[11.82,14.1,8.48],'charcoal');c(e,'边缘',[4.35,.83,6.48],[11.65,14.02,6.69],'dark');c(e,'暖灰墨水屏',[4.77,1.98,6.40],[11.23,12.74,6.49],'ceramic');c(e,'顶部听筒',[7.05,13.15,6.44],[8.95,13.54,6.5],'black');c(e,'侧键',[11.8,9.04,7.05],[12.07,10.66,7.72],'edge')
  glyphs=[('010','111','010'),('111','101','111'),('111','101','101'),('111','010','111'),('101','010','101'),('110','111','110')]
  for i,g in enumerate(glyphs):
   for y,row in enumerate(g):
    for x,p in enumerate(row):
     if p=='1':
      xx=5.65+(i%2)*2.85+x*.54;yy=10.1-(i//2)*3.15-y*.53;c(e,'墨水图标',[xx,yy,6.35],[xx+.54,yy+.53,6.41],'black')
 elif k=='cables':
  for x,m in [(3.5,'dark'),(10.5,'seal')]:
   c(e,'竖线',[x,1,7.5],[x+1,11.5,8.5],m);c(e,'横线',[x,10.5,7.5],[x+3.1,11.5,8.5],m);c(e,'插头',[x+2.8,10.2,7.19],[x+4.2,11.8,8.81],'alloy')
 elif k=='uv_antenna':
  e=mast();
  for f0 in ((4.1,8),(11.9,8),(8,4.1),(8,11.9)):
   e.append(rod('金属地网',[8,48,8],[f0[0],46,f0[1]],.42,'alloy'))
  c(e,'罩根',[6.8,48,6.8],[9.2,49.42,9.2],'seal' if b else 'dark');c(e,'玻璃钢罩',[6.88,49.4,6.88],[9.12,57.65,9.12],'silver');c(e,'罩帽',[7.10,57.65,7.1],[8.9,58.15,8.9],'alloy');c(e,'顶部振子',[7.76,58.15,7.76],[8.24,62,8.24],'dark')
 else:
  for x,z in ((4.7,8),(11.3,8),(8,11.15)):e.append(rod('折叠脚',[x,.3,z],[8,2.7,8],.58,'alloy') if z==8 else rod('折叠脚',[8,.3,z],[8,2.7,8],.58,'alloy'))
  c(e,'馈座',[6.4,1.9,6.4],[9.6,4.2,9.6],'dark');c(e,'馈电接点',[7.38,2.6,5.98],[8.62,3.75,6.48],'brass');c(e,'线圈芯',[7.04,4.04,7.04],[8.96,7.3,8.96],'dark')
  for j in range(7):c(e,'加感绕组',[6.87,4.16+j*.4,6.87],[9.13,4.39+j*.4,9.13],'tread')
  for j in range(4):
   r=.90-j*.177;c(e,'伸缩节',[8-r,7.3+j*2.04,8-r],[8+r,9.37+j*2.04,8+r],'silver')
 return e

def run():
 from integrate_upgrade import block,recipe
 hand='uv_5r ft_60r ft_65r ft_70dr id_50a id_52a_plus th_d75a uv_k5 uv_k6 ic_t10 ic_v86 ic_u86 ft5dr ft_4xr ft_25r th_d74a th_d72a'.split()
 radios='ic_7300 ic_7610 ic_9700 ic_2730a ft_991a ft_710 ft_891 ts_590sg g90 ic_705 ic_7100 ic_718 ic_7300mk2 ic_905 ft_2980r ftm_300dr ftdx10 ftdx101d tm_v71a tm_d710ga ts_890s ts_990s ic_7760 ftm_500dr repeater'.split()
 for i,k in enumerate(hand):
  e,x=handset(k,i);TEX[k]=TEX.get(k,k if (P/(k+'.png')).exists() else 'handheld');emit(k,e,'item/'+k,VIEW)
  for a in ('rubber_duck','portable_yagi'):
   f=load(J/'item'/(a+'.json'));parts=[]
   for v in f['elements']:
    for face in v['faces'].values():face['texture']='#a'
    parts.append(v)
   parts=scale(parts,.42 if a=='rubber_duck' else .25,(8,0 if a=='rubber_duck' else 7,8),(x,13.8,7.6));md=model(e,tex(k),VIEW);md['textures']['a']='hamradio:block/gear/'+a;md['elements']+=parts;save(J/'item'/(k+'_'+a+'.json'),md)
  if k=='th_d72a':
   snapshot(k,e,display=VIEW);old=(I/'th_d75a.json').read_text();save(I/(k+'.json'),json.loads(old.replace('item/th_d75a','item/'+k)))
  else:
   target=ROOT/T['handheld'];save(target/(k+'.json'),model(e,tex(k),VIEW))
 for i,k in enumerate(radios):
  TEX[k]=TEX.get(k,k if (P/(k+'.png')).exists() else 'base');e=table(k,i);b=table(k,i,True);emit(k,e,'block/'+k,VIEW);emit(k,b,'special/'+k+'_burnt');define(k+'_burnt','special/'+k+'_burnt');define(k,'block/'+k)
  if k in T:snapshot(k,e,display=VIEW);snapshot(k,b,'burnt');block(k,'ic_2730a')
  else:
   t=ROOT/T['base'];save(t/(k+'.json'),model(e,tex(k),VIEW));save(t/(k+'_burnt.json'),model(b,tex(k)))
 for k in ('handheld','base'):
  t=ROOT/T[k]; ref='uv_k5' if k=='handheld' else 'ic_7610';TEX[k]=ref;snapshot(k,handset(ref,7)[0] if k=='handheld' else table(ref,1),display=VIEW)
 for k in ('personal_panel','portable_hf','uv_antenna','cables'):
  e=simple(k)
  if k=='uv_antenna':
   new(k,scale(e,.24),True,scale(simple(k,True),.24));block(k,'yagi')
   emit(k,scale(e,.33),'special/'+k+'_mast');emit(k,scale(simple(k,True),.33),'special/'+k+'_mast_burnt');define(k+'_mast','special/'+k+'_mast');define(k+'_mast_burnt','special/'+k+'_mast_burnt');define(k+'_marker','block/'+k)
  elif k=='cables':
   snapshot(k,e,display=VIEW)
   for co,col in [('coax','dark'),('power','brass')]:
    t=ROOT/T[k];ce=[box(co,[0,0,0],[16,16,16],col)];save(t/(co+'.json'),model(ce));emit('cables',ce,'special/cable_'+co);define('cable_'+co,'special/cable_'+co)
  else:
   new(k,e,k=='portable_hf');
   if k=='portable_hf':block(k,'ic_2730a')
 for k in IDS:
  if k=='wind_turbine':continue
  t=ROOT/T[k]; original=load(t/'mast.json'); e=copy.deepcopy(original['elements']);
  for ix in (-1,-2):
   f=box('焦黑',[0,0,0],[1,1,1],'black' if ix==-1 else 'seal')['faces'];e[ix]['faces']=f
  raw=original|{'elements':e};save(t/'mast_burnt.json',raw);raw['textures']['0']=tex(k);save(J/'special'/(k+'_mast_burnt.json'),raw);define(k+'_mast_burnt','special/'+k+'_mast_burnt')
  if k=='microwave_dish':
   d=load(t/'reflector.json'); groups=d['elements'];i=len(groups)-8
   for ix in range(i,i+3):groups[ix]['faces']=box('焦黑',[0,0,0],[1,1,1],'seal' if ix==i else 'black')['faces']
   save(t/'reflector_burnt.json',d);d['textures']['0']=tex(k);save(J/'special/microwave_dish_reflector_burnt.json',d);define('microwave_dish_reflector_burnt','special/microwave_dish_reflector_burnt')
 for k in ('solar_panel','battery'):
  t=ROOT/T[k];d=load(t/'model.json');
  if k=='solar_panel':
   for stage in range(1,5):
    for suffix,label in (('',''),('_top','_top')):
     world=J/'block'/(k+suffix+'.json')
     if not world.exists():continue
     tx=P/(k+'.png');im=Image.open(tx).convert('RGBA');a=Image.new('RGBA',im.size);pix=a.load()
     import random
     r=random.Random(801);n=19;x0=n%8*16;y0=n//8*16
     for x in range(128):
      for y in range(64):
       if ((x0<=x<x0+16 and y0<=y<y0+16) or (32<=x<48 and 32<=y<48)) and r.random()<stage*.21:pix[x,y]=(137,125,108,53+stage*30)
     out=Image.alpha_composite(im,a);out.save(P/(k+str(stage)+'.png'));out.save(t/(k+str(stage)+'.png'))
     v=load(world);v['textures']['0']='hamradio:block/gear/'+k+str(stage);save(J/'special'/(k+label+str(stage)+'.json'),v);define(k+label+str(stage),'special/'+k+label+str(stage))
     if not suffix:v['textures']['0']=k+str(stage);save(t/('dust_'+str(stage)+'.json'),v)
  else:
   for on in (False,True):
    for n in range(6):
     e=copy.deepcopy(d['elements']);idx=[i for i,x in enumerate(e) if 2.50<=x['from'][2]<=2.54 and 7.60<=x['from'][1]<=7.70]
     assert len(idx)==5,idx
     for j,i in enumerate(idx):e[i]['faces']=box('',[0,0,0],[1,1,1],('black','red','amber','lime','live','live')[n] if j<n else 'black')['faces']
     c(e,'顶灯',[6.55,13.72,6.08],[8.74,14,6.85],'live' if on else 'red');k2='battery_'+str(int(on))+str(n);snapshot(k,e,k2);emit(k,e,'special/'+k2);define(k2,'special/'+k2)
 newnames={'ic_7760':('Icom IC-7760','Icom IC-7760'),'ftm_500dr':('Yaesu FTM-500DR','Yaesu FTM-500DR'),'th_d72a':('Kenwood TH-D72A','Kenwood TH-D72A'),'repeater':('地面中继台','Terrestrial Repeater'),'portable_hf':('便携 HF 天线','Portable HF Antenna'),'uv_antenna':('固定 U/V 双段天线','Fixed U/V Dual-band Antenna'),'personal_panel':('个人面板','Personal Panel')}
 recipes=['IDI CRG CII','GCI RIR CCI','LCI GRG CLL','BIB CRC CGC','  I  I  CIB',' I   I  BCB','IGI CPC IRI']
 symbols=dict(zip('IDCRGBLP','iron_ingot diamond copper_ingot redstone glass iron_bars leather paper'.split()))
 for i,k in enumerate(newnames):
  p=recipes[i];grid=p.split(' ') if i not in (4,5) else (['  I','  I','CIB'] if i==4 else [' I ',' I ','BCB']);recipe(k,grid,{c:'minecraft:'+symbols[c] for c in sorted(set(''.join(grid))-{' '})})
 for i,l in enumerate(('zh_cn','en_us')):
  p=AS/'lang'/(l+'.json');d=load(p)
  for k,(zh,en) in newnames.items():
   d['item.hamradio.'+k]=(zh,en)[i]
   if k not in ('th_d72a','personal_panel'):d['block.hamradio.'+k]=(zh,en)[i]
  d['screen.hamradio.personal_panel']=('个人面板','Personal Panel')[i];d['key.hamradio.wire_mode']=('切换内／外布线','Toggle Concealed Wiring')[i];save(p,d)
if __name__=='__main__':run()
