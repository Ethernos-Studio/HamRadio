"""Author three native rigid subassemblies using the shipped fixed Yagi atlas."""
from upgrade_models import *
from integrate_upgrade import block,recipe,copy_model,define

T=ROOT/'c32368dbe7a4436e96ab54be1ee7e093'; K='rotator_yagi'

def bx(n,x0,y0,z0,x1,y1,z1,mat):
    return box(n,[8+16*x0,16*y0,8+16*z0],[8+16*x1,16*y1,8+16*z1],mat)

def drum(n,y0,y1,r,mat):
    result=[]
    for i in range(8):
        z0=(i/4-1)*r;z1=((i+1)/4-1)*r
        half=r*math.sqrt(1-((i+.5)/4-1)**2)
        result.append(bx(n,-half,y0,z0,half,y1,z1,mat))
    return result

base=[bx('压铸底座',-.31,0,-.31,.31,.10,.31,'charcoal'),bx('底脚内缘',-.25,.098,-.25,.25,.164,.25,'dark'),bx('桅杆套筒',-.125,.16,-.125,.125,.27,.125,'edge'),bx('细钢桅杆',-.061,.22,-.061,.061,2.99,.061,'dark')]
for x in (-.23,.23):
 for z in (-.23,.23):base.append(bx('底座螺栓',x-.027,.107,z-.027,x+.027,.156,z+.027,'silver'))
base+=drum('固定轴承',2.89,2.975,.122,'dark')
yoke=drum('方位转台',-.46,-.36,.207,'dark')+drum('金属刻度环',-.409,-.38,.218,'edge')+drum('上转环',-.362,-.323,.16,'alloy')
for x in (-.145,0,.145):
 for side in (-1,1):yoke.append(bx('方位刻点',x-.014,-.402,(.144 if x else .211)*side-.006,x+.014,-.384,(.144 if x else .211)*side+.006,'silver'))
yoke.extend([bx('U 架横座',-.254,-.327,-.048,.254,-.263,.048,'dark'),bx('U 架肩缘',-.263,-.277,-.051,.263,-.241,.051,'edge')])
for sign in (-1,1):
 x=.237*sign
 yoke.extend([bx('U 架立耳',x-.033,-.265,-.039,x+.033,.042,.039,'alloy'),bx('外轴盖',x-.055,-.053,-.061,x+.055,.053,.061,'dark'),bx('轴心栓',x-.058,-.024,-.028,x+.058,.024,.028,'edge')])
# Deepen the fork below the full swept radius of the 2 m rods.
for e in yoke:
 for key in ('from','to'):
  yy=e[key][1]/16
  e[key][1]=(yy-.36 if yy<-.07 else yy)*16
head=[bx('俯仰轴',-.238,-.021,-.021,.238,.021,.021,'alloy'),bx('哑黑馈电盒',-.075,-.065,-.052,.075,.065,.051,'black'),bx('盒盖',-.058,-.054,-.061,.058,.054,-.051,'charcoal'),bx('底部线口',-.022,-.092,-.019,.022,-.064,.020,'dark')]

def rays(f):
 hf=f<30_000_001;lam=299792458/f
 front=(-.307 if hf else -.15)*lam;rear=.11 if hf else .128*lam;mid=(front+rear)/2
 beam=.035 if hf else .022
 result=[bx('八木横梁',-beam,-beam,front-mid,beam,beam,rear-mid,'alloy')]
 for hz,c in [(f,(-.157*lam if hf else 0)-mid)]+([] if hf else [(435_000_000,-.13-mid)]):
  w=299792458/hz
  for i,name in enumerate(('反射器','驱动振子','引向器')):
   z=c+w*(.12,.025,-.12)[i];l=w*.95/4*(1.05,1,.93)[i];t=.019 if hf else .012
   result.append(bx(name,-l if hf else -t,-t if hf else -l,z-t,l if hf else t,t if hf else l,z+t,'silver'))
 if hf:result.append(bx('短波驱动振子馈电盒',-.07,-.07,-.132*lam-mid-.09,.07,.07,-.132*lam-mid+.09,'seal'))
 return result

def shift(es,y):return scale(es,1,(8,0,8),(8,y*16,8))
def model_at(f,az=0,el=0):
 # Rigid cubes retain pivots: the view at zero is the native pose.
 y=3.75 if f>30_000_000 else max(3.4,math.ceil(.15*299792458/f+1))
 static=copy.deepcopy(base)
 for e in static:
  for k in ('from','to'): e[k][1]*=(y-.425-.36)/2.975
 return static,shift(yoke,y),shift(head+rays(f),y),y

if __name__=='__main__':
 shutil.copyfile(AS/'textures/block/gear/yagi.png',T/'texture.png')
 a,b,c,y=model_at(145_500_000)
 editable(T,a+b+c,K,[('fixed_mast',len(a)),('azimuth_yoke',len(b)),('elevation_array',len(c))]);q=load(T/'model.bbmodel');q['aimc_front']='east'
 a0,y0,h0=q['outliner'];pivot=[8,3.75*16,8];y0['origin']=pivot;h0['origin']=pivot;y0['children'].append(h0);q['outliner']=[a0,y0]
 save(T/'model.bbmodel',q)
 view={'gui':{'rotation':[18,35,0],'scale':[.85]*3},'ground':{'scale':[.45]*3},'firstperson_righthand':{'rotation':[0,190,0],'scale':[.8]*3},'thirdperson_righthand':{'scale':[.62]*3}}
 save(T/'model.json',model(scale(a+b+c,.28),display=view))
 # Components remain centered at X/Z .5, with origins at local (0,0,0) in game.
 for id,es in [('mast',scale(base,.32)),('yoke',yoke),('head',head)]:
  save(T/(id+'.json'),model(es))
  burnt=copy.deepcopy(es)
  for e in burnt:
   if id!='mast' or e['name']=='固定轴承':e['faces']=box('焦黑',[0,0,0],[1,1,1],'seal' if e['name']=='哑黑馈电盒' else 'black')['faces']
  save(T/(id+'_burnt.json'),model(burnt))
 for color in ('silver','alloy','seal'):
  save(T/(color+'_rod.json'),model([box(color,[0,0,0],[16,16,16],color)]))
 a,b,c,y=model_at(14_200_000)
 save(T/'hf_example.json',model(scale(a+b+c,.105),display=view))


def integrate():
 for p in T.glob('*.json'):
  if p.stem=='hf_example':continue
  dest='block/'+K if p.stem=='model' else 'special/'+K+'_'+p.stem
  copy_model(T,p.name,dest,'yagi');define(K if p.stem=='model' else K+'_'+p.stem,dest)
 block(K,'yagi')
 recipe(K,['ICI','IRI','DLD'],{'I':'minecraft:iron_ingot','C':'minecraft:copper_ingot','R':'minecraft:redstone','D':'minecraft:copper_block','L':'minecraft:lightning_rod'})
 for language,name in [('zh_cn','云台八木'),('en_us','Azimuth-Elevation Yagi')]:
  file=AS/'lang'/f'{language}.json'; j=load(file)
  for key in ('block','item'):j[f'{key}.hamradio.{K}']=name
  save(file,j)
