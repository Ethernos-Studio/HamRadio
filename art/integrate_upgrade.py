"""Copy 1.1 model exports and build additive machine resources without changing 1.0 IDs."""
from upgrade_models import *
import re,sys
DATA=MOD/'src/main/resources/data/hamradio'
NAMES={'microwave_dish':('微波抛物面天线','Microwave Dish'),'antenna_tuner':('天调','Antenna Tuner')}
GEAR={'handheld_dock':'Handheld Charging Dock','battery':'Storage Battery','solar_panel':'Solar Panel','wind_turbine':'Small Wind Turbine','yagi':'Fixed Yagi Antenna','upright_v':'Upright V Antenna','gp':'Ground Plane Antenna','inverted_v':'Inverted V Antenna','horizontal_dipole':'Horizontal Half-Wave Dipole','rubber_duck':'Handheld Rubber Duck Antenna','portable_yagi':'Handheld Portable Yagi','hand_mic':'Wireless Speaker Microphone','coax_reel':'Coax Reel','power_wire_reel':'Power Cable Reel'}
def modeldef(p):return {'model':{'type':'minecraft:model','model':'hamradio:'+p}}
def define(id,p):save(AS/'items'/(id+'.json'),modeldef(p))
def put(path,d):save(AS/'models'/(path+'.json'),d)
def copy_model(t,file,path,tex):
 d=load(t/file);d['textures']['0']='hamradio:block/gear/'+tex
 # Internal item layers render in block-entity coordinates, not as inventory items.
 put(path,d)
def copy_models():
 for k,tid in IDS.items():
  t=ROOT/tid
  if k=='wind_turbine':
   copy_model(t,'world_3_static.json','block/wind_3','wind_turbine');copy_model(t,'rotor.json','special/wind_rotor','wind_turbine');define('wind_rotor','special/wind_rotor')
   save(AS/'models/special/wind_rotor_motion.json',load(t/'rotor_motion.json'))
  else:
   tex='yagi' if k=='microwave_dish' else k
   copy_model(t,'model.json','block/'+k,tex)
   copy_model(t,'mast.json','special/'+k+'_mast',tex);define(k+'_mast','special/'+k+'_mast')
   # Blocked or still checking: visible short endpoint, not an intersecting full antenna.
   original=load(t/'mast.json'); feet=scale(original['elements'][:2],1/.33)
   feet += [box('待清障底座',[6.85,2.55,6.85],[9.15,12,9.15],'dark'),box('状态标记',[6.5,10,6.5],[9.5,11,9.5],'amber')]
   put('special/'+k+'_marker',model(feet,'hamradio:block/gear/'+tex));define(k+'_marker','special/'+k+'_marker')
   for f in sorted(t.glob('*_rod.json')):
    i=k+'_'+f.stem;copy_model(t,f.name,'special/'+i,tex);define(i,'special/'+i)
   if k=='microwave_dish':
    copy_model(t,'reflector.json','special/microwave_dish_reflector',tex);define('microwave_dish_reflector','special/microwave_dish_reflector');define(k,'block/'+k)
   b=AS/'blockstates'/(k+'.json');base=load(b if b.exists() else AS/'blockstates/yagi.json')
   for v in base['variants'].values():v['model']='hamradio:block/empty'
   save(b,base)
 put('item/antenna_tuner',{'parent':'minecraft:item/generated','textures':{'layer0':'hamradio:item/item/antenna_tuner'}});define('antenna_tuner','item/antenna_tuner')

def recipe(id,grid,k):
 p=DATA/'recipe'/(id+'.json');d={'type':'minecraft:crafting_shaped','category':'misc','key':k,'pattern':grid,'result':{'id':'hamradio:'+id,'count':1}};save(p,d)
 mat=next(iter(k.values()));a=load(DATA/'advancement/recipes/gear/yagi.json');a['criteria']['material']['conditions']['items'][0]['items']=mat;a['criteria']['unlocked']['conditions']['recipe']='hamradio:'+id;a['rewards']['recipes']=['hamradio:'+id];save(DATA/'advancement/recipes/gear'/(id+'.json'),a)
def block(id,style):
 a=load(AS/'blockstates'/(style+'.json'))
 for v in a['variants'].values():
  if v['model']=='hamradio:block/'+style:v['model']='hamradio:block/'+id
 save(AS/'blockstates'/(id+'.json'),a)
 p=load(DATA/'loot_table/blocks/yagi.json');
 for pool in p['pools']:
  for c in pool['conditions']:
   if c['condition']=='minecraft:block_state_property':c['block']='hamradio:'+id
  for e in pool['entries']:e['name']='hamradio:'+id
 save(DATA/'loot_table/blocks'/(id+'.json'),p)

def models():
 lines=[x.split('|') for x in re.search(r'"""(.*?)"""',(MOD/'src/main/java/radio/AddedModels.java').read_text(),re.S)[1].strip().splitlines()]
 for i,v in enumerate(lines):
  id,maker,label,form,_,_,_,style=[x.strip() for x in v];n=maker+' '+label;NAMES[id]=(n,n)
  if form=='h':
   for suffix in ('','_portable_yagi','_rubber_duck'):put('item/'+id+suffix,{'parent':'hamradio:item/'+style+suffix})
   src=(AS/'items'/(style+'.json')).read_text();save(AS/'items'/(id+'.json'),json.loads(src.replace('hamradio:item/'+style,'hamradio:item/'+id)))
  else:
   put('block/'+id,{'parent':'hamradio:block/'+style});define(id,'block/'+id);block(id,style)
  # Templates differ as shaped recipes; every distinguishing material is vanilla.
  a=['amethyst_shard','quartz','repeater','comparator','gold_ingot','iron_nugget','gold_nugget','lapis_lazuli','redstone_torch','glass_pane'][i%10]
  b='iron_ingot' if i<10 else 'copper_ingot'
  recipe(id,['GAG','RBR','CCC'],{'G':'minecraft:glass','A':'minecraft:'+a,'R':'minecraft:redstone','B':'minecraft:'+b,'C':'minecraft:copper_ingot'})
 block('microwave_dish','yagi')
 recipe('microwave_dish',['III','IGI',' B '],{'I':'minecraft:iron_ingot','G':'minecraft:glass','B':'minecraft:iron_bars'})
 recipe('antenna_tuner',['CIC','GRG','III'],{'I':'minecraft:iron_ingot','G':'minecraft:glass','R':'minecraft:redstone','C':'minecraft:copper_ingot'})
 for idx,lan in enumerate(('zh_cn','en_us')):
  p=AS/'lang'/(lan+'.json');data=load(p)
  for id,n in NAMES.items():
   data['item.hamradio.'+id]=n[idx];
   if (AS/'blockstates'/(id+'.json')).is_file():data['block.hamradio.'+id]=n[idx]
  for id in GEAR:
   if idx==1:
    for pref in ('item','block'):
     key=pref+'.hamradio.'+id
     if key in data:data[key]=GEAR[id]
  for k in list(data):
   if k.startswith('block.hamradio.'):data['item.'+k[6:]]=data[k]
  if idx==1:data.update({'itemGroup.hamradio.gear':'Ham Radio: On the Air','key.hamradio.ptt':'Radio Push to Talk (PTT)','key.hamradio.cw':'Radio CW Key','key.category.hamradio.controls':'Ham Radio','radio.hamradio.watts':'Rated %s W · Current %s W','radio.hamradio.charge':'Battery %s / %s EU','radio.hamradio.reel':'%s m remaining'})
  save(p,data)
 prep=load(MOD/'aimc-preview.json');prep['previews']=[x for x in prep['previews'] if x['id'] not in ('uv_k5','uv_k6','antenna_tuner','microwave_dish')]
 for id in ('antenna_tuner','microwave_dish'):
  r=load(DATA/'recipe'/(id+'.json'));names={'iron_ingot':'铁锭','glass':'玻璃','redstone':'红石','copper_ingot':'铜锭','iron_bars':'铁栏杆'}
  prep['previews'].append({'id':id,'title':NAMES[id][0]+'合成','kind':'recipe','recipeType':'shaped','sourcePaths':['src/main/resources/data/hamradio/recipe/'+id+'.json'],'ingredients':[None if x==' ' else {'itemId':r['key'][x],'name':names[r['key'][x].split(':')[1]],'count':1} for row in r['pattern'] for x in row],'result':{'itemId':'hamradio:'+id,'itemModel':'hamradio:'+id,'name':NAMES[id][0],'count':1}})
 save(MOD/'aimc-preview.json',prep)
if __name__=='__main__':copy_models();models()
