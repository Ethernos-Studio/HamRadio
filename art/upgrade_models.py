"""Incremental model exports for 1.1.0. Keep original UVs; shared data drives real-scale rods."""
from pathlib import Path
import math, json, base64, copy, shutil, uuid
MOD=Path(__file__).resolve().parents[1]; ROOT=MOD.parent
AS=MOD/'src/main/resources/assets/hamradio'
IDS=dict(zip(('yagi','upright_v','gp','inverted_v','horizontal_dipole','microwave_dish','wind_turbine'),('87388622f8db4c3fb686d89930efa6f3','be381e7c1fde40c4af3775023df198df','aec434ffd2264206b85b290e5601a880','e238718b56344d40af3ec58a17b1febc','34dab6f306264544b5b70679eef84318','d97f3701a598497fa844c26b40806819','7a9ac35725b74c54ab63110168b7d8ea')))
DIRS='north east south west up down'.split()
MATS='alloy silver dark charcoal edge black brass amber lime red white ceramic blue seal tread live screen vent solar surface front'.split()
def save(p,j):p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(j,ensure_ascii=False,indent=2)+'\n')
def load(p):return json.loads(p.read_text())
def box(name,a,b,mat,rot=None):
 i=MATS.index(mat);x=i%8*2;y=i//8*4
 e=dict(name=name,**{'from':a,'to':b},faces={f:{'uv':[x,y,x+2,y+4],'texture':'#0'} for f in DIRS})
 if rot:e['rotation']=dict(axis=rot[0],angle=rot[1],origin=rot[2])
 return e

def rod(name,a,b,w,mat):
 x,y,z=a; dx,dy,dz=[b[i]-a[i] for i in range(3)]; l=math.sqrt(dx*dx+dy*dy+dz*dz)
 ax,ang=('z',math.degrees(math.atan2(-dx,dy))) if abs(dz)<1e-7 else ('x',math.degrees(math.atan2(dz,dy)))
 return box(name,[x-w/2,y,z-w/2],[x+w/2,y+l,z+w/2],mat,(ax,ang,a))

def scale(elements,s,center=(8,0,8),dest=(8,0,8)):
 def pts(p):return [round(d+(v-c)*s,6) for v,c,d in zip(p,center,dest)]
 out=copy.deepcopy(elements)
 for e in out:
  e['from']=pts(e['from']);e['to']=pts(e['to'])
  if 'rotation'in e:e['rotation']['origin']=pts(e['rotation']['origin'])
 return out

def mast(dish=False):
 out=[box('底脚',[4,0,4],[12,1.2,12],'edge'),box('底托',[5.4,1.15,5.4],[10.6,2.55,10.6],'charcoal')]
 if dish:
  for x in (6.2,9.8):
   for z in (6.5,9.5):out.append(box('塔架角铁',[x-.4,2,z-.4],[x+.4,48,z+.4],'dark'))
  for y in (3,14,25,36):
   for z in (6.5,9.5):
    out.append(rod('斜撑',[6.2,y,z],[9.8,y+10.5,z],.43,'edge'));out.append(rod('斜撑',[9.8,y,z],[6.2,y+10.5,z],.43,'edge'))
 else:
  for y,h in [(2,14),(16,16),(32,16)]:out.append(box('桅杆',[7.13,y,7.13],[8.87,y+h,8.87],'dark'))
  for y in (13,29,45):out.append(box('抱箍',[6.85,y,6.85],[9.15,y+.84,9.15],'edge'))
 out.extend([box('馈电盒',[6.2,46.7,6.4],[9.8,49.1,9.6],'charcoal'),box('馈电盒盖',[6.56,47.06,6.24],[9.44,48.78,6.43],'edge')]);return out

def dish():
 # Parabolic surface, rim at negative Z; discrete metal facets from the existing silver alloy atlas.
 out=[]; n=15;r=12; w=2*r/n
 for i in range(n):
  for j in range(n):
   x=(i+.5)*w-r;y=(j+.5)*w-r;t=(x*x+y*y)/(r*r)
   if t>1:continue
   z=11-4.55*t
   out.append(box('反射面',[8+x-w/2,48+y-w/2,z],[8+x+w/2,48+y+w/2,z+.74],'silver' if t>.7 else 'alloy'))
 out.extend([box('馈源',[6.8,46.8,-.75],[9.2,49.2,1.5],'alloy'),box('馈源窗',[7.35,47.35,-.9],[8.65,48.65,-.72],'dark'),box('背托',[5.8,45.8,11.1],[10.2,50.2,13.1],'dark'),box('托架横座',[5,46.4,8.8],[11,47.6,13.25],'edge'),box('托架后壁',[5,46.4,12.2],[11,50.5,13.25],'dark')]);
 # Braces along each vertical/fore-aft side plus a horizontal cross arm.
 for x in (6,10):out.append(rod('馈源撑杆',[x,56,7.7],[x,48,1],.43,'silver'))
 out.append(rod('下馈源撑杆',[8,37,7.2],[8,48,1],.43,'alloy'));return out

def sample(name):
 b=8; out=[]
 if name=='yagi':
  out.append(box('横梁',[7.7,47.7,-12],[8.3,48.3,29],'alloy'))
  for z,L,n in [(27,40,'反射器'),(8,38,'主振子'),(-10,36,'引向器')]:out.append(box(n,[8-L/2,47.72,z-.28],[8+L/2,48.28,z+.28],'silver'))
 elif name=='gp':
  out.append(box('直立振子',[7.75,48,7.75],[8.25,67,8.25],'silver'))
  for x,z in ((23,8),(-7,8),(8,23),(8,-7)):out.append(rod('地网杆',[8,48,8],[x,42,z],.46,'alloy'))
 else:
  dy={'upright_v':13.44,'inverted_v':-13.44,'horizontal_dipole':0}[name]; dx=19 if dy==0 else 13.44
  for q in (-1,1):
   out.append(rod('振子',[8,48,8],[8+q*dx*.96,48+dy*.96,8],.44,'seal' if dy<0 else 'silver'))
   out.append(rod('端部绝缘子',[8+q*dx*.96,48+dy*.96,8],[8+q*dx,48+dy,8],.78,'dark' if dy>0 else 'ceramic'))
 return out

def model(els,texture='texture',display=None):
 return {'textures':{'0':texture,'particle':'#0'},'elements':[{k:v for k,v in e.items() if k!='name'} for e in els],**({'display':display} if display else {})}

def editable(t,els,name,groups):
 q=load(t/'model.bbmodel');p=t/'texture.png';tex=q['textures'][0];tex.update(width=128,height=64,uv_width=128,uv_height=64,source='data:image/png;base64,'+base64.b64encode(p.read_bytes()).decode()); B=[]; O=[]
 for i,(name_group,n) in enumerate(groups):
  O.append({'name':name_group,'origin':[8,48,8],'uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,name+name_group)),'children':[]});
  for e in els[sum(g[1] for g in groups[:i]):sum(g[1] for g in groups[:i+1])]:
   u=str(uuid.uuid5(uuid.NAMESPACE_URL,name+str(len(B))));bb={'name':e.get('name',name_group),'type':'cube','box_uv':False,'uuid':u,'from':e['from'],'to':e['to'],'origin':[8,8,8],'faces':{k:{'texture':0,'uv':[x*(8 if i%2==0 else 4) for i,x in enumerate(f['uv'])]} for k,f in e['faces'].items()}}
   if 'rotation'in e:
    r=e['rotation'];bb.update(origin=r['origin'],rotation_axis=r['axis'],rotation=[r['angle'] if ax==r['axis'] else 0 for ax in 'xyz'])
   B.append(bb);O[-1]['children'].append(u)
 q.update(elements=B,outliner=O,resolution={'width':128,'height':64},aimc_front='east' if name=='yagi' else 'north');save(t/'model.bbmodel',q)

def author():
 for name,tgt in IDS.items():
  t=ROOT/tgt
  if name=='wind_turbine':
   # Derive both pieces from the existing world export; do not repaint or alter the pose.
   p=load(t/'world_3.json'); rotor=[];static=[]
   for e in p['elements']:
    (rotor if e['to'][2]<=5.00001 else static).append(e)
   assert len(rotor)>=15 and static
   save(t/'world_3_static.json',model(static)); save(t/'rotor.json',model(scale(rotor,1,(8,8,3.45),(8,8,8))))
   q=load(t/'model.bbmodel');j=q['elements']; uu=[e['uuid'] for e in j if any(k in e.get('name','') for k in ('转子叶片','轮毂'))];
   if not uu:raise ValueError('missing existing rotor elements')
   group={'name':'rotor','origin':[8,56,3.45],'uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,'wind_turbine#rotor')),'children':uu}
   q['outliner']=[e['uuid'] for e in j if e['uuid'] not in uu]+[group]
   frames=[]
   for i in range(5):frames.append({'channel':'rotation','uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,'rotor-key-'+str(i))),'time':i*.5,'interpolation':'linear','data_points':[{'x':'0','y':'0','z':str(i*90)}]})
   q['animations']=[{'name':'发电_叶轮旋转','uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,'rotor-clip')),'loop':'loop','length':2,'animators':{group['uuid']:{'name':'rotor','type':'bone','keyframes':frames}}}]
   save(t/'model.bbmodel',q)
   save(t/'rotor_motion.json',{'axis':'z','pivot_blocks':[.5,3.5,3.45/16],'degrees_per_tick':9,'active':'generating','parked_angle':0})
   continue
  isdish=name=='microwave_dish'
  if isdish:shutil.copyfile(ROOT/IDS['yagi']/'texture.png',t/'texture.png')
  m=mast(isdish); d=dish() if isdish else sample(name)
  editable(t,m+d,name,[('mast',len(m)),('reflector' if isdish else 'radiators',len(d))]);
  display={'gui':{'rotation':[24,35,0],'scale':[.7]*3},'ground':{'scale':[.32]*3},'firstperson_righthand':{'rotation':[0,205,0],'scale':[.7]*3},'thirdperson_righthand':{'scale':[.52]*3}}
  save(t/'model.json',model(scale(m+d,.36),display=display));save(t/'mast.json',model(scale(m,.33,(8,0,8),(8,0,8))))
  if isdish:save(t/'reflector.json',model(scale(d,.65,(8,48,8),(8,8,8))))
  else:
   for mat in {m for m in ('silver','alloy','seal','ceramic','dark')}:save(t/(mat+'_rod.json'),model([box(mat,[0,0,0],[16,16,16],mat)]))

if __name__=='__main__':author()
