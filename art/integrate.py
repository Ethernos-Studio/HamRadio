"""Copy released equipment art into the Fabric resources and author recipes."""
from author import *
import shutil
DATA=MOD/'src/main/resources/data/hamradio'
PUBLISHED_MODELS=set(IDS)

def entry(name,override=None):
 t=ROOT/'targets'/IDS[name]
 j=json.loads((t/(override or 'model.json')).read_text())
 return {**j,'textures':{'0':'hamradio:block/gear/'+name,'particle':'#0'}}

def model(p):return {'type':'minecraft:model','model':'hamradio:'+p}
def wrapper(i,m): save(AS/'items'/(i+'.json'),{'model':m})
def put(p,j):save(AS/'models'/(p+'.json'),j)
def PNG(name,dst,variant=None):
 t=ROOT/'targets'/IDS[name];p=AS/'textures/block/gear'/(dst+'.png');p.parent.mkdir(parents=True,exist_ok=True)
 shutil.copyfile(t/((variant+'_atlas.png') if variant else 'texture.png'),p)

def copy_gear():
 for name in IDS:
  PNG(name,name)
  if name not in ('handheld','base'):
   part='item' if name in ('hand_mic','rubber_duck','portable_yagi') else 'block'
   put(part+'/'+name,entry(name));wrapper(name,model(part+'/'+name))
 put('block/empty',{'textures':{'particle':'hamradio:block/gear/solar_panel'},'elements':[]})
 for s in range(4):put('block/wind_'+str(s),entry('wind_turbine',f'world_{s}.json'))
 # Main wind model is the scaled inventory view. Each world section is anchored to the reserved structure position.
 for name in BASE:
  PNG('base',name,name);j=entry('base');j['textures']['0']='hamradio:block/gear/'+name;put('block/'+name,j);wrapper(name,model('block/'+name))
 for name in HAND:
  PNG('handheld',name,name);j=entry('handheld');j['textures']['0']='hamradio:block/gear/'+name;put('item/'+name,j)
  cases=[]
  for ant in ('rubber_duck','portable_yagi'):
   rad=copy.deepcopy(j);rad['textures']['1']='hamradio:block/gear/'+ant
   a=gear(ant);sc=.64 if ant=='rubber_duck' else .65
   if ant=='portable_yagi':
    # Connect the actual bottom of the portable feed connector, not the lowest reflector tip.
    for i,(n,o,e,m,f,r) in enumerate(a.c):
     if n=='振子' and o[1]<4.5:a.c[i]=(n,(o[0],4.55,o[2]),e,m,f,r)
   off=(10.35/sc-8,13.81/sc-(0 if ant=='rubber_duck' else 5.05),7.2/sc-(8 if ant=='rubber_duck' else 10.4))
   e,_=geo(a,name,sc,off)
   for cube in e:
    for f in cube['faces'].values(): f['texture']='#1'
   rad['elements']+=e;p='item/'+name+'_'+ant;put(p,rad);cases.append({'when':ant,'model':model(p)})
  wrapper(name,{'type':'minecraft:select','property':'minecraft:custom_model_data','index':0,'cases':cases,'fallback':model('item/'+name)})
 for name in ('coax_reel','power_wire_reel'):
  put('item/'+name,{'parent':'minecraft:item/generated','textures':{'layer0':'hamradio:item/item/'+name}});wrapper(name,model('item/'+name))
 for b in BASE+'handheld_dock battery solar_panel wind_turbine yagi upright_v gp inverted_v horizontal_dipole'.split():
  orient={}
  for d,r in [('north',0),('east',90),('south',180),('west',270)]:
   for p in range(5):
    v='wind_'+str(p) if b=='wind_turbine' and p<=3 else b if p==0 else 'empty'
    orient[f'facing={d},part={p}']={'model':'hamradio:block/'+v,**({'y':r} if r else {})}
  save(AS/'blockstates'/(b+'.json'),{'variants':orient})
  cond={'condition':'minecraft:block_state_property','block':'hamradio:'+b,'properties':{'part':'0'}}
  save(DATA/'loot_table/blocks'/(b+'.json'),{'type':'minecraft:block','pools':[{'rolls':1,'conditions':[cond,{'condition':'minecraft:survives_explosion'}],'entries':[{'type':'minecraft:item','name':'hamradio:'+b}]}]})

gear_names={'hand_mic':'无线手咪','handheld_dock':'手台充电基座','yagi':'固定八木天线','upright_v':'正 V 天线','gp':'GP 垂直地网天线','inverted_v':'倒 V 天线','horizontal_dipole':'水平半波偶极天线','battery':'储能电池','solar_panel':'太阳能板','wind_turbine':'小型风力发电机','rubber_duck':'手台胶棒天线','portable_yagi':'手台便携八木天线','coax_reel':'同轴馈线卷','power_wire_reel':'供电电线卷'}
models=dict(zip(HAND+BASE,('BaoFeng UV-5R|Yaesu FT-60R|Yaesu FT-65R|Yaesu FT-70DR|Icom ID-50A|Icom ID-52A PLUS|Kenwood TH-D75A|泉盛 UV-K5|泉盛 UV-K6|Icom IC-7300|Icom IC-7610|Icom IC-9700|Icom IC-2730A|Yaesu FT-991A|Yaesu FT-710|Yaesu FT-891|Kenwood TS-590SG|Xiegu G90').split('|')))
BLOCKS=set(BASE+'handheld_dock battery solar_panel wind_turbine yagi upright_v gp inverted_v horizontal_dipole'.split()); ALL={**models,**gear_names}
MAT={'I':('iron_ingot','铁锭'),'C':('copper_ingot','铜锭'),'G':('glass','玻璃'),'R':('redstone','红石'),'S':('stick','木棍'),'P':('paper','纸'),'E':('ender_pearl','末影珍珠'),'D':('diamond','钻石'),'T':('string','线'),'L':('leather','皮革'),'B':('iron_bars','铁栏杆'),'W':('black_wool','黑色羊毛'),'A':('amethyst_shard','紫水晶碎片'),'Q':('quartz','下界石英'),'K':('coal','煤炭'),'F':('flint','燧石')}
def recipes():
 h=['ICG/RIR/CLC','ICC/RGR/LIL','CIG/RCR/LIC','GIC/RDR/CLI','IGI/CAR/LRL','IGA/RDI/CLL','AGI/RDI/LCR','CGC/RIR/LLI','IGC/RCR/ILI']
 b=['IGI/CRC/IRI','IGI/RDR/CIC','IGI/DRD/CIC','CGI/IRC/IRI','IGI/RDC/IRI','IGI/CAD/IRC','CGC/IRR/III','IGI/ARC/CIC','CGI/ICR/ICI']
 other={'hand_mic':'WWW/RCR/ I ','handheld_dock':'I I/CRC/III','yagi':'I I/CCC/ B ','upright_v':'I I/ C / B ','gp':' I /CIC/ B ','inverted_v':' B /ICI/T T','horizontal_dipole':'   /ICI/ B ','battery':'C C/IRI/IKI','solar_panel':'GGG/CRC/I I','wind_turbine':'IPI/CIC/ B ','rubber_duck':'W/W/C','portable_yagi':' C /III/ C ','coax_reel':' C /TWT/ C ','power_wire_reel':' T /CRC/ T '}
 R={**dict(zip(HAND,h)),**dict(zip(BASE,b)),**other}; lang={}; pre=[]
 for name,label in ALL.items():
  lang[('block' if name in BLOCKS else 'item')+'.hamradio.'+name]=label
  rows=R[name].split('/'); keys={x:'minecraft:'+MAT[x][0] for x in sorted(set(''.join(rows))-{' '})}
  recipe={'type':'minecraft:crafting_shaped','category':'misc','pattern':rows,'key':keys,'result':{'id':'hamradio:'+name,'count':1}}
  path=DATA/'recipe'/(name+'.json');save(path,recipe)
  sample=next(iter(keys.values()));res='hamradio:'+name
  save(DATA/'advancement/recipes/gear'/(name+'.json'),{'parent':'minecraft:recipes/root','criteria':{'material':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':sample}]}},'unlocked':{'trigger':'minecraft:recipe_unlocked','conditions':{'recipe':res}}},'requirements':[['material','unlocked']],'rewards':{'recipes':[res]}})
  if name in {'horizontal_dipole','power_wire_reel','coax_reel','battery','solar_panel','wind_turbine','uv_k5','uv_k6'}:
   pre.append({'id':name,'kind':'recipe','title':label+'合成','sourcePaths':[str(path.relative_to(MOD))],'recipeType':'shaped','ingredients':[{'name':MAT[x][1],'count':1,'itemId':'minecraft:'+MAT[x][0]} if x!=' ' else None for row in (rows+['']*3)[:3] for x in row.ljust(3)],'result':{'name':label,'count':1,'itemId':res,'itemModel':res}})
 lang.update({'itemGroup.hamradio.gear':'业余无线电：空中联络','key.hamradio.ptt':'无线电按住通话（PTT）','key.hamradio.cw':'无线电 CW 电键','key.category.hamradio.controls':'业余无线电','radio.hamradio.watts':'额定 %s W · 当前 %s W','radio.hamradio.charge':'内置电池 %s / %s EU','radio.hamradio.reel':'剩余 %s 米'})
 save(AS/'lang/zh_cn.json',lang);save(AS/'lang/en_us.json',lang);save(MOD/'aimc-preview.json',{'schemaVersion':2,'previews':pre})
 doc=MOD/'README.md'; old=doc.read_text().split('\n### 合成速查')[0]
 doc.write_text(old+'\n### 合成速查\n\n以下是工作台从上到下的实际配方；`·` 代表空格。\n\n'+', '.join(f'`{k}` {v[1]}' for k,v in MAT.items() if any(k in s for s in R.values()))+'。\n\n|设备|图案|\n|---|---|\n'+''.join(f'|{label}|`{R[i].replace(" ","·").replace("/"," / ")}`|\n' for i,label in ALL.items()))
if __name__=='__main__':copy_gear();recipes()
