"""Editable Java equipment models; one model unit = 1/16 block. Requires Pillow."""
from pathlib import Path
from PIL import Image, ImageDraw
import json, base64, uuid, math, copy, sys
ROOT=Path(__file__).resolve().parents[3]
MOD=Path(__file__).resolve().parents[1]
AS=MOD/'src/main/resources/assets/hamradio'
IDS=dict(zip('portable_yagi horizontal_dipole rubber_duck hand_mic solar_panel battery wind_turbine handheld base yagi gp upright_v handheld_dock inverted_v'.split(),'''1a1c6921c0ff461ba4ac57e2090ffe15 34dab6f306264544b5b70679eef84318 3c5e5c4a9bc6480e96d5a52ead9fe4e6 499f8221d63d4e418205846b75b436c1 548aafebacee4f5c8ac7d1a4d9b06011 73592e4bc68a4936a0b52dd5e99ea07f 7a9ac35725b74c54ab63110168b7d8ea 7bcd33a362a74aed8814d35360b12262 7d760e9583b24a909b3938a8ef10ace5 87388622f8db4c3fb686d89930efa6f3 aec434ffd2264206b85b290e5601a880 be381e7c1fde40c4af3775023df198df dc27b349185a494f920bf66be13eeff5 e238718b56344d40af3ec58a17b1febc'''.split()))
HAND='uv_5r ft_60r ft_65r ft_70dr id_50a id_52a_plus th_d75a uv_k5 uv_k6'.split()
BASE='ic_7300 ic_7610 ic_9700 ic_2730a ft_991a ft_710 ft_891 ts_590sg g90'.split()
MATS={'alloy':'92999f','silver':'bec8d0','dark':'26292e','charcoal':'373c44','edge':'515b66','black':'141820','brass':'b48847','amber':'f6a828','lime':'9ebf2a','red':'a93234','white':'cdd0cd','ceramic':'d9d4b9','blue':'346883','seal':'6b5e52','tread':'202326','live':'9bd637','screen':'719485','vent':'171d25','solar':'253b72','surface':'40454d','front':'35414a'}
DIRS='north east south west up down'.split()

def tex(n):
 p=AS/'textures/item'/n
 return Image.open(p.with_suffix('.png')).convert('RGBA') if p.with_suffix('.png').is_file() else None

def atlas(name,variant=None):
 im=Image.new('RGBA',(128,64)); d=ImageDraw.Draw(im)
 for i,(mat,col) in enumerate(MATS.items()):
  x=i%8*16; y=i//8*16; rgb=tuple(bytes.fromhex(col)); d.rectangle((x,y,x+15,y+15),fill=rgb+(255,))
  for px,py,w,h,shift in [(0,0,16,2,10),(0,15,16,1,-9),(1,5,6,2,4),(9,9,7,3,-6),(4,12,4,2,4),(11,3,4,2,5)]:
   d.rectangle((x+px,y+py,x+px+w-1,y+py+h-1),fill=tuple(min(255,max(0,c+shift)) for c in rgb)+(255,))
  if mat in ('vent','tread'):
   for k in range(2,16,4):
    if mat=='vent': d.line((x+2,y+k,x+13,y+k),fill=(8,11,15,255),width=2)
    else: d.line((x+k,y+1,x+k,y+15), fill=(61,64,68,255),width=1)
  if mat=='solar':
   for k in (0,8,15):
    d.line((x+k,y,x+k,y+15),fill=(148,165,186,255)); d.line((x,y+k,x+15,y+k),fill=(148,165,186,255))
  if mat in ('surface','front'):
   src=tex(('item' if name in ('handheld','hand_mic','rubber_duck','portable_yagi') else 'block')+'/'+((variant or (HAND[0] if name=='handheld' else BASE[0]))+'_front' if name in ('handheld','base') else name))
   if src:
    if src.getbbox(): src=src.crop(src.getbbox()).resize((16,16),Image.Resampling.NEAREST)
    if mat=='surface':
     # Restrained surface texture; retain exported colors in the full gear/front face.
     src=Image.blend(Image.new('RGBA',(16,16),rgb+(255,)),src,.36)
    im.alpha_composite(src,(x,y))
    if name=='solar_panel' and mat=='front':
     for xx in (0,4,8,12,15): d.line((x+xx,y,x+xx,y+15),fill=(123,145,178,255));
     for yy in (0,3,6,9,12,15): d.line((x,y+yy,x+15,y+yy),fill=(115,136,169,255));
 return im

class Model:
 def __init__(self): self.c=[]
 def box(self,n,a,b,m='surface',faces=None,rot=None):
  self.c.append((n,a,b,m,faces or {},rot));return self
 def rod(self,n,start,end,r,m,axis='z'):
  x,y,z=start; X,Y,Z=end
  if axis=='z':
   le=math.hypot(X-x,Y-y); ang=math.degrees(math.atan2(-(X-x),Y-y)); a=(x-r,y,z-r); b=(x+r,y+le,z+r)
  else:
   le=math.hypot(Z-z,Y-y); ang=math.degrees(math.atan2(Z-z,Y-y)); a=(x-r,y,z-r); b=(x+r,y+le,z+r)
  return self.box(n,a,b,m,rot=(axis,ang,start))

def gear(name):
 m=Model(); B=m.box
 def base(w=2): B('座脚',(8-w,0,8-w),(8+w,.65,8+w),'edge')
 if name=='handheld':
  B('机身',(4,0,5),(12,13,11),'charcoal',{'south':'tread'});B('外壳护角',(3.6,.3,5.1),(12.4,12.7,10.9),'lime');B('可换型号前面板',(4,1,4.6),(12,12.65,5.2),'dark',{'north':'front'}); B('后盖',(4.4,.65,10.7),(11.6,12.5,11.32),'dark');B('按讲键',(3.05,7,6.2),(4.05,10.3,9.5),'tread'); B('旋钮',(4.3,12.9,6),(7,14.6,8.7),'tread',{'up':'edge'}); B('天线座',(9.35,12.9,6.2),(11.35,13.7,8.2),'black'); B('黄铜接点',(9.95,13.6,6.8),(10.75,13.82,7.6),'brass')
 elif name=='base':
  B('金属壳',(.55,.9,1.8),(15.45,7.85,14.9),'charcoal',{'up':'vent','east':'vent','west':'vent'});B('前面板',(.75,1.1,1.37),(15.25,7.55,2),'dark',{'north':'front'});B('主调谐旋钮',(1.45,2.1,.67),(4.2,5.15,1.45),'tread',{'north':'edge'});B('同轴接口',(3,3.6,14.85),(4.6,5.1,15.8),'brass');B('电源插口',(11,3.3,14.85),(13.1,5,15.15),'black');
  for x in (2,12):
   for z in (3,12): B('橡胶脚',(x,0,z),(x+1.7,1,z+1.6),'tread')
 elif name=='hand_mic':
  B('机身',(3.55,3,5.3),(12.45,13.6,10.1),'dark');B('端帽',(4.7,13.4,5.8),(11.3,14.35,9.75),'charcoal');B('底端',(5.5,1.7,6),(10.5,3.3,9.5),'tread');B('前盖',(4.15,3.65,4.65),(11.85,13.65,5.5),'charcoal',{'north':'surface'});B('指示灯',(7.2,11.7,4.45),(8.8,12.5,4.7),'live');
  for y in (5,6.25,7.5,8.75,10): B('扬声格栅',(5,y,4.53),(11,y+.45,4.65),'black')
  B('侧按键',(2.75,6.5,6),(3.7,11,9.3),'tread'); B('短背夹',(6.25,5.25,10.06),(9.75,12.25,11.06),'edge',{'south':'dark'})
 elif name=='handheld_dock':
  B('基座',(1.4,0,3),(14.6,1.2,13.65),'charcoal'); B('前唇',(1.4,1.15,3),(14.6,2.35,4.4),'surface');B('后托',(2.1,1.1,10.7),(13.9,4.75,13.65),'dark'); B('阶梯',(3,1.1,9.5),(13,3.3,10.73),'charcoal')
  for x in (1.4,13): B('侧围',(x,1.1,4.4),(x+1.6,2.35,10.8),'edge')
  for x in (6,9.1): B('充电触片',(x,1.18,7),(x+.72,1.58,8),'brass')
  B('充电窗',(7,1.48,2.9),(9,1.95,3.02),'amber')
 elif name=='battery':
  B('电池箱',(1.5,.5,3),(14.5,12.8,13),'charcoal',{'south':'surface'}); B('电池顶盖',(1.2,11.7,2.75),(14.8,13.75,13.25),'surface');B('箱体束圈',(1.25,4.7,2.8),(14.75,5.7,13.2),'edge');
  for x in (2,11.5):
   for z in (3.1,11.2):
    for y in (.3,4.55,11.8): B('护角',(x-.7,y,z-.55),(x+2,y+1.35,z+1.4),'alloy')
  for x,mat in [(4,'red'),(10,'black')]:
   B('端子底',(x-1,13.6,6.6),(x+1.65,14.3,9.4),'edge'); B('端子',(x-.75,14.2,7),(x+1.35,15.5,9),mat)
  B('电量窗',(3.25,7.05,2.58),(8.85,10.15,3.05),'black');
  for i in range(5): B('指示格',(3.65+i*.95,7.65,2.52),(4.25+i*.95,9.55,2.63),'live' if i<3 else 'lime')
  B('通风槽',(9.3,7.05,2.79),(13.4,10.15,3.05),'vent')
 elif name=='rubber_duck':
  B('黄铜丝口',(7.3,0,7.3),(8.7,1.05,8.7),'brass');B('加宽橡胶握环',(6.9,1,6.9),(9.1,2.8,9.1),'tread');B('天线杆',(7.24,2.7,7.24),(8.76,13.05,8.76),'dark',{'north':'surface'});B('圆钝头',(7.42,13,7.42),(8.58,13.7,8.58),'charcoal');B('顶端',(7.62,13.66,7.62),(8.38,13.95,8.38),'edge')
 elif name in ('portable_yagi','yagi'):
  fixed=name=='yagi'; y=14 if fixed else 7.5
  if fixed: base(); B('桅杆',(7,0,7),(9,14,9),'dark')
  B('梁',(7.45,y-.55,-1 if fixed else 0),(8.55,y+.55,17 if fixed else 16),'alloy')
  for z,length in [(15.5,13),(10.7,10),(7,8.25),(4.25,7.35),(1.4,6.45)]:
   B('振子',(7.67,y-length/2,z-.3),(8.33,y+length/2,z+.3),'silver',{'north':'surface'}); B('夹座',(7.2,y-.7,z-.55),(8.8,y+.7,z+.55),'brass' if fixed else 'edge')
  B('馈电盒',(6.6,y-1.65,9.1),(9.4,y+.25,11),'black'); B('馈电盖',(6.8,y+.22,9.4),(9.2,y+.79,11),'dark' if fixed else 'blue');B('接口',(7.35,y-2.45,9.8),(8.65,y-1.6,11),'brass' if fixed else 'silver')
 elif name in ('horizontal_dipole','upright_v','inverted_v','gp'):
  base(1.65); y={'horizontal_dipole':12,'upright_v':9,'inverted_v':17,'gp':6}[name]; B('桅杆',(7.45,0,7.45),(8.55,y,8.55),'dark');B('中央馈电盒',(6.35,y-.65,7),(9.65,y+.8,9),'surface',{'up':'edge'});B('抱箍',(7.15,y-4,7.15),(8.85,y-3.4,8.85),'alloy')
  if name=='gp':
   B('垂直振子',(7.7,y+.7,7.7),(8.3,19,8.3),'silver');
   for axis,coords in [('z',(-.2,8)),('z',(16.2,8)),('x',(8,-.2)),('x',(8,16.2))]: m.rod('地网杆',(8,y,8),(coords[0],y-2.9,coords[1]),.27,'silver',axis)
  else:
   dy={'horizontal_dipole':0,'upright_v':5,'inverted_v':-6}[name]
   for sign in (-1,1):
    vx=sign*11; vy=dy; start=(8,y,8); tip=(8+vx,y+vy,8); mid=(8+.92*vx,y+.92*vy,8); m.rod('辐射振子',start,mid,.24,'seal' if name=='inverted_v' else 'silver');m.rod('端部绝缘子',mid,tip,.38,'dark' if name=='upright_v' else 'ceramic')
 elif name=='solar_panel':
  angle=-35; oy=24-16.8*math.sin(math.radians(35))-.45*math.cos(math.radians(35)); pivot=(8,oy,15); rot=('x',angle,pivot)
  B('光伏板背板',(.35,oy-.55,-1.8),(15.65,oy+.45,31.8),'alloy',rot=rot)
  B('光伏片',(.8,oy+.445,-1.3),(15.2,oy+.55,31.3),'solar',{'up':'front'},rot)
  for x in (1.25,13.25):
   B('落地横撑',(x,0,.1),(x+1.5,1.2,31.9),'edge');B('低端撑',(x,.8,1.5),(x+1.5,4.7,3.1),'silver');B('高端撑',(x,.8,27.4),(x+1.5,22.6,29),'alloy');m.rod('侧斜撑',(x+.75,1.1,15),(x+.75,15.9,28.1),.41,'alloy','x')
  B('后接线盒',(6.2,oy-1.35,23),(9.8,oy-.55,26.4),'charcoal',rot=rot)
 elif name=='wind_turbine':
  B('方形基础',(0,0,0),(16,2.8,16),'surface');B('塔脚',(4.6,2.65,4.6),(11.4,4.2,11.4),'dark');
  for segment in range(4):
   y=segment*16; r=1.72-.18*segment; B('塔架',(8-r,max(4,y),8-r),(8+r,y+16 if segment<3 else 56,8+r),'alloy');
   if segment: B('塔套环',(8-r-.16,y+.08,8-r-.16),(8+r+.16,y+.75,8+r+.16),'edge')
  B('机舱座',(5.7,53.5,6),(10.3,55.7,10),'dark');B('机舱',(4.9,54.7,4.1),(11.1,58.6,12.6),'white',{'up':'surface','east':'vent','west':'vent'});B('尾梁',(7.45,55.8,12.6),(8.55,57.3,15.25),'alloy');B('尾舵',(7.54,56.5,14),(8.46,61,16),'white');B('尾舵顶',(7.54,60.7,14.4),(8.46,61.3,16),'amber');B('轮毂',(5.3,53.5,2.35),(10.7,58.5,5),'silver');B('轮毂帽',(6.1,54.3,1.9),(9.9,57.7,2.5),'white');
  for a in (0,120,-120):
   pivot=(8,56,3.45); rot=('z',a,pivot)
   for y,h,w,mat in [(58.2,4,1.55,'alloy'),(62.2,6,1.46,'white'),(68.2,5.4,1.17,'white'),(73.6,4,0.88,'white'),(77.6,2.4,0.84,'amber')]:B('转子叶片',(8-w,y,2.9),(8+w,y+h,4.0),mat,rot=rot)
 return m

def uv(mat):
 i=list(MATS).index(mat); x=i%8*16; y=i//8*16
 return [x,y,x+16,y+16]
def geo(m,key,scale=1,offset=(0,0,0)):
 els=[]; bbs=[]
 def cv(pt):return [round((v+offset[i])*scale,5) for i,v in enumerate(pt)]
 for idx,(n,a,b,mat,faces,rot) in enumerate(m.c):
  af,bf=cv(a),cv(b); elem={'from':af,'to':bf,'faces':{k:{'uv':[v/(8 if i%2==0 else 4) for i,v in enumerate(uv(faces.get(k,mat)))],'texture':'#0'} for k in DIRS}}
  bb={'name':n,'type':'cube','uuid':str(uuid.uuid5(uuid.NAMESPACE_DNS,key+str(idx))),'from':af,'to':bf,'box_uv':False,'faces':{k:{'uv':uv(faces.get(k,mat)),'texture':0} for k in DIRS},'origin':cv((8,8,8))}
  if rot:
   axis,ang,p=rot; elem['rotation']={'axis':axis,'angle':round(ang,5),'origin':cv(p)}; bb['origin']=cv(p);bb['rotation']=[round(ang,5) if ax==axis else 0 for ax in 'xyz'];bb['rotation_axis']=axis
  els.append(elem);bbs.append(bb)
 return els,bbs

def save(p,x): p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(x,ensure_ascii=False,indent=2)+'\n')

def run(name):
 t=ROOT/'targets'/IDS[name]; template=json.loads((t/'model.bbmodel').read_text()); m=gear(name)
 if template['elements'][0]['name']!='replace_with_approved_design' and '--refresh' not in sys.argv: print('retained',name);return
 image=atlas(name); image.save(t/'texture.png'); elems,bbs=geo(m,name)
 texdata=template['textures'][0];texdata.update({'source':'data:image/png;base64,'+base64.b64encode((t/'texture.png').read_bytes()).decode(),'width':128,'height':64,'uv_width':128,'uv_height':64})
 template.update(resolution={'width':128,'height':64},elements=bbs,outliner=[c['uuid'] for c in bbs],aimc_front='north')
 save(t/'model.bbmodel',template)
 display={'gui':{'rotation':[20,205,0],'scale':[.75,.75,.75]},'ground':{'translation':[0,3,0],'scale':[.38,.38,.38]},'firstperson_righthand':{'rotation':[0,205,0],'translation':[0,1,0],'scale':[.75,.75,.75]},'firstperson_lefthand':{'rotation':[0,155,0],'translation':[0,1,0],'scale':[.75,.75,.75]},'thirdperson_righthand':{'rotation':[0,180,0],'scale':[.55,.55,.55]},'thirdperson_lefthand':{'rotation':[0,180,0],'scale':[.55,.55,.55]}}
 if name in ('handheld','base'):
  for variant in (HAND if name=='handheld' else BASE):
   atlas(name,variant).save(t/(variant+'_atlas.png'))
 if name=='wind_turbine':
  elems,_=geo(m,name,.4,(12,0,12)); display['gui']['translation']=[0,-4,0]
  for s in range(4):
   part=Model();part.c=[c for c in m.c if (min(int(c[1][1]//16),3)==s)]; p,_=geo(part,name,1,(0,-s*16,0));save(t/f'world_{s}.json',{'textures':{'0':'texture','particle':'#0'},'elements':p})
 if name=='solar_panel': display['gui']['scale']=[.43]*3;display['gui']['translation']=[0,-4,0]
 save(t/'model.json',{'textures':{'0':'texture','particle':'#0'},'display':display,'elements':elems})
 print(name,len(bbs))
if __name__=='__main__':
 for name in [a for a in sys.argv[1:] if not a.startswith('--')] or IDS: run(name)
