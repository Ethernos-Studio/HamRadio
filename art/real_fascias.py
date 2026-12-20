"""Native Java equipment geometry from measured-style per-model fascia profiles.
Uses hand-painted material tiles from prior release; the last atlas row is new
pixel art (no product photographs embedded). Installation IDs never change.
"""
from upgrade_models import *
from PIL import Image, ImageDraw
from refresh_equipment import T, TEX, PORTS, RX

P=AS/'textures/block/gear'; J=AS/'models'; PANEL=AS/'radio_panels.tsv'

def rect(text): return tuple(map(int,text.split(',')))
def profiles():
 for row in PANEL.read_text().splitlines():
  if not row or row.startswith('#'):continue
  k,d,s,color,m,keys,c=row.split('|'); yield k,rect(d),list(map(rect,s.split(';'))),color,m,[(a,b,rect(r)) for a,b,r in (v.split(':',2) for v in keys.split(';'))],c

def build_atlas(src,out,k,color,freq,has_swr):
 im=Image.open(src).convert('RGBA'); assert im.size==(128,64)
 g=ImageDraw.Draw(im);bg,fg={'color':('#163047','#a3e3fc'),'amber':('#7e4727','#ffda94'),'green':('#4a6341','#e1edb6'),'gray':('#819397','#26383e')}[color]
 for idx in range(2):
  x=40*idx;g.rectangle((x,48,x+39,63),fill=bg);g.rectangle((x+1,49,x+38,62),outline=fg)
  for col,ch in enumerate(freq if idx==0 else 'B'+freq):
   font={'.':('0','0','0','1','1'),'1':('010','110','010','010','111'),'2':('110','001','010','100','111'),'3':('110','001','010','001','110'),'4':('101','101','111','001','001'),'5':('111','100','110','001','110'),'7':('111','001','010','010','010'),'0':('111','101','101','101','111'),'B':('110','101','110','101','110')}.get(ch,('111','100','110','101','110'))
   for y,line in enumerate(font):
    for j,bit in enumerate(line):
     if bit=='1':g.point((x+4+col*4+j,51+y),fill=fg)
  for j in range(8 if color=='color' and has_swr else 4):
   n=(j*7+len(k))%4+1;g.line((x+4+j*3,61,x+4+j*3,61-n),fill=fg)
 g.rectangle((80,48,127,63),fill='#20242a');g.text((82,48),k.upper().replace('_','-')[:9],fill='#c7cbd2');g.line((82,61,125,61),fill='#4b5257')
 im.save(out)

def build(p,burn=False):
 k,(ww,hh,dd),screens,style,meter,keys,chassis=p;hand='/' in chassis;split=chassis=='split';out=[]
 # Standard item scale, then per-case aspect ratio. Coordinates are local to the panel face.
 if hand: h=hh*.108;w=ww*.123;d=dd*.16;y=.2
 else: w=min(15.4,10+ww/82);h=max(3.45,min(7.75,hh*.057));d=min(12,max(4.45,dd*.046));y=.43
 x=8-w/2;zf=8-d/2;zb=8+d/2
 if split:zf=2.;zb=zf+min(5,d)
 z=zf-.19; antenna=None
 def cub(n,a,b,m='charcoal'):out.append(box(n,a,b,m));return out[-1]
 def area(n,r,mat,pr=.12,at=z):
  a,b,u,v=r;return cub(n,[x+a*w/100,y+h*(1-(b+v)/100),at-pr],[x+(a+u)*w/100,y+h*(1-b/100),at+.23],mat)
 def surface(element,uv):element['faces']['north']['uv']=uv
 def rotary(label,r,front,depth,mat='tread'):
  a,b,u,v=r;cx=x+(a+u/2)*w/100;cy=y+h*(1-(b+v/2)/100);rx=u*w/200;ry=v*h/200
  for i in range(7):
   t=(2*i+1)/7-1;lx=rx*math.sqrt(1-t*t)
   cub(label,[cx-lx,cy+(i/3.5-1)*ry,front-depth],[cx+lx,cy+((i+1)/3.5-1)*ry,front],mat)
  cub('旋钮指示线',[cx-rx*.09,cy+ry*.42,front-depth-.045],[cx+rx*.09,cy+ry*.85,front-depth+.015],'edge')
 cub('机身',[x+.16,y+.06,zf],[x+w-.16,y+h-.04,zb],'dark' if burn else 'charcoal')
 cub('面板主框',[x+.08,y+.11,z],[x+w-.08,y+h-.11,zf+.11],'dark')
 for a in (x,x+w-.20):cub('侧缘倒角',[a,y+.25,zf+.28],[a+.2,y+h-.26,zb-.23],'edge' if chassis=='rack' else 'charcoal')
 for i,(sx,sy,sw,sh) in enumerate(screens):
  r=(sx,sy,sw,sh);area('屏框',(sx-1,sy-1,sw+2,sh+2),'black',.045)
  glass=area('主显示' if i==0 else '副显示',r,'black' if burn else 'screen',.083)
  if not burn:surface(glass,[i*5,12,(i+1)*5,16])
 if k=='repeater':
  for j in range(7):
   area('机架通风栅',(8,25+7*j,33,3),'vent',.02)
  for a in (0,97):area('机架安装耳',(a,5,3,90),'alloy',.19)
  for p0 in (17,32):area('收发状态灯',(43,p0,2,8),'black' if burn else 'live' if p0==17 else 'red',.12)
 for label,op,r in keys:
  if op in ('dial','sql','power') and r[-1]>=18:rotary(label,r,z,.9 if op=='dial' else .48)
  else:area(label,r,'edge' if op in ('toggle','mode') else 'charcoal',.26)
 if hand:
  a,kind,grill=chassis.split('/'); ax=x+w*(.20 if a=='left' else .80);kn=16-ax
  zc=zf+d*.52;hh0=y+h;length=.98 if k not in ('uv_k5','uv_k6','ft_60r') else 1.38
  cub('SMA 天线座',[ax-.59,hh0-.1,zc-.6],[ax+.59,hh0+.65,zc+.6],'black')
  cub('天线接点',[ax-.26,hh0+.63,zc-.25],[ax+.26,hh0+.80,zc+.25],'brass');antenna=(ax,hh0+.8,zc)
  for n in range(5):
   rr=.64 if n in (0,4) else .75; q=zc+(n-2)*.25
   cub('旋钮滚花',[kn-rr,hh0-.04,q-.129],[kn+rr,hh0+length,q+.129],'tread')
  if k in ('ft5dr','th_d74a','th_d75a','id_52a_plus','th_d72a','ft_70dr'):
   cub('同轴双旋钮下环',[kn-.87,hh0-.02,zc-.85],[kn+.87,hh0+.46,zc+.85],'alloy')
  sp_top=37 if kind=='keypad' else 51 if kind in ('nav','minimal') else 60
  if kind=='minimal':sp_top=40
  if grill=='dots':
   for j in range(4):
    for i in range(11):area('冲孔格栅',(21+i*5,sp_top+j*3,2,1),'black',.105)
  elif grill=='vert':
   for i in range(13):area('竖向扬声器槽',(18+5*i,sp_top,2,19),'vent',.101)
  else:
   for j in range(5):area('扬声器格栅',(18+j%2,sp_top+2.8*j,64-j%2*2,1.15),'vent',.102)
  if kind=='keypad':
   start=73 if k.startswith('th_d') or k=='ft_70dr' else 69
   for j in range(3 if start==73 else 4):
    for i in range(3):
     r=(10+29*i,start+j*7.3,20,4.7)
     if any(a0<r[0]+r[2] and a0+u>r[0] and b0<r[1]+r[3] and b0+v>r[1] for _,_,(a0,b0,u,v) in keys):continue
     area('数字与功能键',r,'edge',.30)
  cover=.68 if k.startswith(('th_','id_')) else .55
  cub('可拆电池盖',[x+.34,y+.17,zb-.11],[x+w-.34,y+h*cover,zb+.36],'tread')
  cub('电池锁扣',[x+w*.36,y+.05,zb+.27],[x+w*.64,y+.37,zb+.51],'black')
  cx=8+(.5 if k in ('id_50a','ft_70dr','uv_k6','ic_v86') else -.2);by=y+h*(.44 if k in ('ft5dr','ft_70dr') else .49)
  cub('背夹座',[cx-.8,by+h*.29,zb],[cx+.8,by+h*.39,zb+.58],'dark')
  cub('背夹',[cx-.58,by,zb+.42],[cx+.58,by+h*.33,zb+.78],'edge')
  cub('PTT',[x-.44,y+h*.55,zf+d*.22],[x+.08,y+h*.79,zf+d*.72],'tread')
  cub('侧功能键',[x-.34,y+h*.41,zf+d*.30],[x+.03,y+h*.49,zf+d*.65],'edge')
  if k in ('uv_k6','ic_u86','ft_4xr'):cub('侧键下排',[x-.30,y+h*.31,zf+d*.30],[x+.03,y+h*.38,zf+d*.65],'charcoal')
  cub('附件端口防尘盖',[x+w-.03,y+h*.31,zf+d*.21],[x+w+.22,y+h*(.65 if k in ('uv_5r','uv_k5','uv_k6','th_d72a') else .78),zf+d*.77],'black')
  if k in ('id_52a_plus','th_d75a','id_50a','uv_k6'):cub('USB 防尘盖',[x+w-.02,y+h*.14,zf+d*.29],[x+w+.18,y+h*.26,zf+d*.70],'seal')
 else:
  if split and k!='ic_2730a':
   # Control head and RF body have separate shells, connected by the mounting foot in this world scale.
   cw=w*(.96 if k=='ic_7760' else .86); zx=7.9; end=14.4;
   cub('独立射频机箱',[8-cw/2,.55,zx],[8+cw/2,y+h*(.75 if k=='ic_7760' else .91),end],'dark' if burn else 'charcoal');zb=end
   for j in range(5):cub('主机顶盖散热',[8-cw*.41,y+h*(.75 if k=='ic_7760' else .91),zx+.8+j*.71],[8+cw*.41,y+h*(.75 if k=='ic_7760' else .91)+.11,zx+1.08+j*.71],'vent')
  elif split:
   cub('分体射频机身',[x+.38,.52,7.3],[x+w-.38,y+h*.74,13.89],'charcoal');zb=13.89
  for j in range(8 if chassis in ('topvent','heatsink','rack') else 4):
   xa=x+.65+j*(w-1.3)/(8 if chassis in ('topvent','heatsink','rack') else 4)
   if not split:cub('金属外壳散热槽',[xa,y+h-.05,zf+(zb-zf)*.37],[xa+.34,y+h+.07,zb-.43],'vent')
  if chassis=='leftspeaker':
   for j in range(8):area('面板扬声器',(5,50+j*4.7,25,2.1),'vent',.085)
  for a in (x+.7,x+w-1.55):
   for cz in (zf+.59,zb-1.24):cub('橡胶底脚',[a,.06,cz],[a+.83,.56,cz+.75],'black')
  # Use existing port registry locations and terminal count; receiver output is not an antenna input.
  ports=PORTS.get(k,[3.25,5.5] if k=='repeater' else [3.25]);ox=x+w*.10
  backTop=y+h*(.73 if split else .90);backLo=y+.35
  cub('后舱底板',[x+.34,backLo,zb-.13],[x+w-.34,max(backLo+.65,backTop),zb+.04],'dark')
  for j,logical_x in enumerate(ports):
   cx=x+w*(.15+j*.16);cy=y+h*.36
   for r,dz,mat in ((.61,.20,'edge'),(.46,.42,'alloy'),(.22,.46,'seal' if burn else 'brass')):
    cub('收发同轴口',[cx-r,cy-r,zb-.061],[cx+r,cy+r,zb+dz],mat)
   if burn:cub('烧毁焦斑',[cx-.89,cy-.85,zb+.043],[cx+.92,cy+.91,zb+.052],'black')
  for j,(_,name) in enumerate(RX.get(k,[])):
   cx=x+w*(.22+j*.15);cy=y+h*.68
   cub(name,[cx-.35,cy-.3,zb],[cx+.35,cy+.3,zb+.33],'seal' if burn else 'alloy')
  cx=x+w*.83;cy=y+h*.34
  cub('电源接口',[cx-.61,cy-.49,zb],[cx+.61,cy+.49,zb+.25],'black');cub('DC 插针',[cx-.08,cy-.12,zb+.246],[cx+.08,cy+.12,zb+.265],'silver')
  if k=='ic_905':cub('远端 RF 接口',[cx-1.65,cy-.47,zb],[cx-.84,cy+.47,zb+.38],'alloy')
  if k in ('ftm_500dr','ftm_300dr','repeater','ic_7100','ic_7760','ic_9700','ts_990s','ftdx101d'):
   for j in range(6):
    cy=y+h*.20+j*min(.28,h*.07);cx=x+w*.67
    cub('风扇格栅',[cx-.82,cy,zb-.005],[cx+.82,cy+.11,zb+.085],'vent')
 # Minecraft north face is seen from negative Z: viewer right is world -X.
 # Keep the north-face UV orientation so screen glyphs remain readable.
 for e in out:
  e['from'][0],e['to'][0]=16-e['to'][0],16-e['from'][0]
 if antenna is not None: antenna=(16-antenna[0],*antenna[1:])
 return out,antenna

def run():
 names=list(profiles());hids=[p[0] for p in names if '/' in p[-1]];bid={p[0] for p in names}-set(hids)
 base=ROOT/T['base'];hand=ROOT/T['handheld']; src_dir=AS/'textures/block/radio30';src_dir.mkdir(parents=True,exist_ok=True)
 summary=[]
 for p in names:
  k,_,screens,color,style,keys,c=p;is_hand=k in hids;target=ROOT/T.get(k,T['handheld' if is_hand else 'base']);solo=k in T
  orig=(J/('item' if is_hand else 'block')/(k+'.json'));display=load(orig).get('display')
  main_name='model' if solo else k
  atlas=src_dir/(k+'.png');name=TEX.get(k,k if (P/(k+'.png')).exists() else 'handheld' if is_hand else 'base')
  hf=k in {'ic_705','ic_7100','ic_718','ic_7300','ic_7300mk2','ic_7610','ic_7760','ft_710','ft_891','ft_991a','ftdx10','ftdx101d','g90','ts_590sg','ts_890s','ts_990s'}
  freq='14.200' if hf else '433.500' if k=='ic_u86' else '145.500'
  build_atlas(P/(name+'.png'),atlas,k,color,freq,style!='none')
  local_atlas='texture' if solo else k+'_atlas';shutil.copyfile(atlas,target/(local_atlas+'.png'))
  elements,attach=build(p);game_tex='hamradio:block/radio30/'+k;save(orig,model(elements,game_tex,display));save(target/(main_name+'.json'),model(elements,local_atlas,display))
  if solo or k in ('uv_k5','ic_7610'):
   if not solo:
    shutil.copyfile(atlas,target/'texture.png');save(target/'model.json',model(elements,'texture',display))
   parts={'enclosure':[],'front_controls':[],'side_controls':[],'rear_panel':[],'rf_chassis':[]}
   for e in elements:
    n=e['name']
    g='rf_chassis' if '射频' in n or '主机顶盖' in n else 'rear_panel' if any(s in n for s in ('背','电池','接口','插针','同轴口','风扇','RX ')) else 'side_controls' if any(s in n for s in ('PTT','侧','防尘盖','天线座','天线接点','旋钮滚花')) else 'enclosure' if any(s in n for s in ('机身','主框','底脚','外壳','安装耳')) else 'front_controls'
    parts[g].append(e)
   editable(target,[e for group in parts.values() for e in group],k,[(g,len(part)) for g,part in parts.items() if part]);bb=load(target/'model.bbmodel');bb['name']=k;bb['display']=display or {};save(target/'model.bbmodel',bb)
  if is_hand:
   for a in ('rubber_duck','portable_yagi'):
    component=load(J/'item'/(a+'.json'));raw=component['elements'];center=(8,0 if a=='rubber_duck' else 7,8)
    for e in raw:
     for f in e['faces'].values():f['texture']='#a'
    # Keep previous in-hand/dock size relationships, snap the attachment to the new jack.
    for suffix,size in (('',.42 if a=='rubber_duck' else .25),('_dock',.58 if a=='rubber_duck' else .35)):
     md=model(elements+scale(raw,size,center,attach),game_tex,display); md['textures']['a']=component['textures']['0'];save(J/'item'/(k+'_'+a+suffix+'.json'),md)
     local=copy.deepcopy(md);local['textures']['0']=local_atlas;local['textures']['a']=a
     save(target/(k+'_'+a+suffix+'.json'),local)
    shutil.copyfile(AS/'textures/block/gear'/(a+'.png'),target/(a+'.png'))
  else:
   burnt,_=build(p,True);save(J/'special'/(k+'_burnt.json'),model(burnt,game_tex));save(target/('burnt.json' if solo else k+'_burnt.json'),model(burnt,local_atlas))
  summary.append(f'| `{k}` | {c} · {len(screens)} 屏区 | `{"item" if is_hand else "block"}/{k}` · `radio30/{k}.png` | {"、".join(l for l,_,_ in keys)} | {dict(none="仅游戏诊断",bar="屏内条形驻波",needle="屏内指针驻波")[style]} |')
 (MOD/'art/panel-layout-table.txt').write_text('\n'.join(summary)+'\n')
if __name__=='__main__':run()
