"""Update only antenna resources; preserve all original pixels and device bodies.
Defaults shown in editor: 20 m HF, 2 m U/V, 1.9 MHz 160 m, 17 cm dish.
"""
from upgrade_models import *
from integrate_upgrade import block,recipe

IDS.update({'inverted_v_160':'58b3e6fca0124acdadcc6f48937b93e2','uv_antenna':'aa94c5824afd49a79a01c8b317a32349',
'portable_hf':'50b2685a4ca348f0a6d281f3c625b598','rubber_duck':'3c5e5c4a9bc6480e96d5a52ead9fe4e6','portable_yagi':'1a1c6921c0ff461ba4ac57e2090ffe15'})
ITEMS=AS/'items'; MODELS=AS/'models'; C=299792458

def path(k):return ROOT/IDS[k]
def clean_tex(k):return 'hamradio:block/gear/'+{'inverted_v_160':'inverted_v_160','microwave_dish':'yagi','uv_antenna':'gp','portable_hf':'rubber_duck'}.get(k,k)
def shaded(e,mat):e['faces']=box('paint',[0,0,0],[1,1,1],mat)['faces']
def pp(v):return [round(t,6) for t in v]
def transform(e,fn):
 e=copy.deepcopy(e)
 for k in ('from','to'):e[k]=pp(fn(e[k]))
 if 'rotation' in e:e['rotation']['origin']=pp(fn(e['rotation']['origin']))
 return e

def source(t, filename='model.json'):
 data=load(t/filename)
 if filename=='model.json':
  for e,c in zip(data['elements'],load(t/'model.bbmodel')['elements']):e['name']=c['name']
 return data

def atlas_model(k, e, sub='model', display=None):
    save(path(k)/(sub+'.json'), model(e,display=display))
def install(k, src, dest, definition=None):
    m=load(path(k)/src);m['textures']['0']=clean_tex(k);save(MODELS/(dest+'.json'),m)
    if definition:save(ITEMS/(definition+'.json'),{'model':{'type':'minecraft:model','model':'hamradio:'+dest}})

def store(k,els,groups,display,compact=.3):
    t=path(k); editable(t,els,k,groups)
    q=load(t/'model.bbmodel'); q['display']=display
    if k=='portable_yagi':q['aimc_front']='east'
    save(t/'model.bbmodel',q)
    atlas_model(k,scale(els,compact) if compact!=1 else els,display=display)

def segment(n,a,b,w,m):
    # Choose an equivalent 180-degree orientation to keep steep GP rotations
    # representable as native single-axis cuboids in compact inventory exports.
    e=rod(n,a,b,w,m)
    if abs(e['rotation']['angle'])>90:e=rod(n,b,a,w,m)
    return e

def world_rods(k,hz,burn=False):
    y=48.; wl=C/hz*16; arm=.95*wl/4; out=[]
    if k=='yagi':
        out.append(box('横梁',[7.56,y-.44,8-.19*wl],[8.44,y+.44,8+.22*wl],'alloy'))
        for sz,L,n in [(.20,1.05,'反射器'),(0,1,'主振子'),(-.17,.95,'引向器')]:
            out.append(box(n,[8-L*arm,y-.28,8+sz*wl-.28],[8+L*arm,y+.28,8+sz*wl+.28],'silver'))
    elif k=='gp':
        out.append(box('主振子',[7.712,y,7.712],[8.288,y+arm,8.288],'silver'))
        for dx,dz in [(1,0),(-1,0),(0,1),(0,-1)]:out.append(segment('下倾地网',[8,y,8],[8+dx*arm*math.cos(math.pi/8),y-arm*math.sin(math.pi/8),8+dz*arm*math.cos(math.pi/8)],.544,'silver'))
    else:
        angle=math.pi/4 if k=='upright_v' else -math.pi/4 if k=='inverted_v_160' else 0
        if k=='inverted_v_160':y=16*math.ceil(1+arm/16*math.sin(math.pi/4))
        for i in (-1,1):
            a=[8,y,8]; end=[8+i*arm*math.cos(angle),y+arm*math.sin(angle),8]
            p=lambda f:[x+(z-x)*f for x,z in zip(a,end)]
            start=.65*16/arm if burn else 0
            if burn:out.append(segment('焦黑近端',a,p(start),.448,'black'))
            out.append(segment('振子',p(start),p(.97),.448,'seal' if angle<0 else 'silver'))
            out.append(segment('端部绝缘件',p(.97),end,.736,'dark' if angle>0 else 'ceramic'))
    return out

def fixed(k):
    if k=='inverted_v_160':
        t=path(k); original=ROOT/'e238718b56344d40af3ec58a17b1febc'
        shutil.copyfile(original/'texture.png',t/'texture.png')
        for p in sorted(original.glob('*.json')):
            if p.name.startswith('mast') or p.name.endswith('_rod.json'):shutil.copyfile(p,t/p.name)
        q=load(original/'model.bbmodel');q['name']=k;save(t/'model.bbmodel',q)
        d=load(original/'model.json')['display']; m=mast(); base=16*math.ceil(1+(.95*C/(4*1900000))*math.sin(math.pi/4));
        # Match the exact mast transform used by the world renderer.
        m=[transform(x,lambda p:[p[0],p[1]*base/48,p[2]]) for x in m]
        r=world_rods(k,1900000); shrink=24/max(2*(abs(r[-1]['from'][1]-r[-1]['rotation']['origin'][1])+base),850)
        store(k,m+r,[('高桅杆',len(m)),('全尺寸振子 · 1.9 MHz',len(r))],d,compact=shrink)
        mb=copy.deepcopy(m)
        for i,col in ((-1,'black'),(-2,'seal')):shaded(mb[i],col)
        atlas_model(k,scale(mb+world_rods(k,1900000,True),shrink),'burnt',d)
        texture=AS/'textures/block/gear'/f'{k}.png';shutil.copyfile(t/'texture.png',texture)
        install(k,'model.json','block/'+k,k);install(k,'burnt.json','special/'+k+'_burnt',k+'_burnt');block(k,'inverted_v')
        for src in sorted(t.glob('*_rod.json'))+sorted(t.glob('mast*.json')):install(k,src.name,'special/'+k+'_'+src.stem,k+'_'+src.stem)
        save(ITEMS/(k+'_marker.json'),load(ITEMS/'inverted_v_marker.json'))
        recipe(k,[' B ','ICI','TCT'],{'B':'minecraft:iron_bars','I':'minecraft:iron_ingot','C':'minecraft:copper_ingot','T':'minecraft:string'})
        for lang,name in [('zh_cn','160 米专用倒 V 天线'),('en_us','160 m Inverted-V Antenna')]:
            p=AS/'lang'/f'{lang}.json'; j=load(p);j['block.hamradio.'+k]=name;j['item.hamradio.'+k]=name;save(p,j)
        return
    t=path(k); display=load(t/'model.json')['display']; m=mast(k=='microwave_dish')
    if k=='microwave_dish':
        # Existing world model normalizes a 24-unit reflector to diameter D.
        factor=(8*C/1763500000)/1.5
        r=[transform(e,lambda p:[8+(p[0]-8)*factor,48+(p[1]-48)*factor,8+(p[2]-8)*factor]) for e in dish()]
    else:r=world_rods(k,14200000)
    # Preserve the exact drawable world components; inventory models are small
    # scaled renderings of the same representative configuration.
    minx=min(x['from'][0] for x in m+r);maxx=max(x['to'][0] for x in m+r);extent=max(maxx-minx,max(x['to'][1] for x in m+r),max(x['to'][2] for x in m+r)-min(x['from'][2] for x in m+r))
    store(k,m+r,[('mast',len(m)),('reflector' if k=='microwave_dish' else 'radiators',len(r))],display,compact=min(.36,20/extent))
    install(k,'model.json','block/'+k,k)

def uv():
    k='uv_antenna';t=path(k)
    body=load(t/'model.json'); d=body['display']; raw=[];names=[e['name'] for e in load(t/'model.bbmodel')['elements']]
    for n,e in zip(names,body['elements']):
        # Retain the existing 3 m support and extend the radome/tip to 1.70 m above it.
        e=transform(e,lambda p:[8+(p[0]-8)/.24,(lambda y: y if y<=48 or n=='金属地网' else 48+(y-48)*27.2/14)(p[1]/.24),8+(p[2]-8)/.24]);e['name']=n;raw.append(e)
    burnt=copy.deepcopy(raw);shaded(burnt[14],'seal');shaded(burnt[8],'black');shaded(burnt[9],'seal')
    # A discoloured short collar leaves the silver radome above it unchanged.
    collar=copy.deepcopy(raw[15]);collar['name']='罩根烟熏';collar['to'][1]=collar['from'][1]+1.9;shaded(collar,'seal');burnt[15]['from'][1]=collar['to'][1];burnt.append(collar)
    store(k,raw,[('支架及地网',14),('玻璃钢罩及振子',4)],d,compact=.22)
    atlas_model(k,scale(burnt,.22),'burnt',d);atlas_model(k,scale(raw,.33),'mast');atlas_model(k,scale(burnt,.33),'mast_burnt')
    install(k,'mast.json','special/uv_antenna_mast',k+'_mast');install(k,'mast_burnt.json','special/uv_antenna_mast_burnt',k+'_mast_burnt');install(k,'model.json','block/'+k,k);install(k,'burnt.json','special/'+k+'_burnt',k+'_burnt')

def portable_hf():
    k='portable_hf';t=path(k);a=source(t); raw=a['elements']; d=a['display']
    for e in raw:
        for key in ('from','to'):
            y=e[key][1]
            if y>7.3:e[key][1]=7.3+(y-7.3)*(29.52-7.3)/(15.49-7.3)
    burnt=copy.deepcopy(raw)
    for i in range(3,12):shaded(burnt[i],'black' if i%2 else 'seal')
    store(k,raw,[('加感鞭杆',len(raw))],d,compact=.66)
    atlas_model(k,scale(raw,.6),'world');atlas_model(k,scale(burnt,.6),'burnt')
    install(k,'model.json','block/'+k,k);install(k,'world.json','special/'+k+'_mast',k+'_mast');install(k,'burnt.json','special/'+k+'_mast_burnt',k+'_mast_burnt');save(ITEMS/(k+'_marker.json'),load(ITEMS/'inverted_v_marker.json'))
    b=AS/'blockstates'/f'{k}.json';j=load(b)
    for v in j['variants'].values():v['model']='hamradio:block/empty'
    save(b,j)

def hand():
    for k in ('rubber_duck','portable_yagi'):
        t=path(k); a=source(t); raw=a['elements'];d=a['display']; duck=k=='rubber_duck'
        if duck:
            factor=13.75*.0254*16/max(e['to'][1] for e in raw)
            result=[transform(e,lambda p:[8+(p[0]-8)*.28,p[1]*factor,8+(p[2]-8)*.28]) for e in raw]
            mount=(8,0,8)
        else:
            # Retain the approved five-element visual design. VHF half-wave drive
            # span and Arrow-class boom size are the physical reference dimensions.
            factor=.95*C/(2*145500000)*16/10
            result=[transform(e,lambda p:[8+(p[0]-8)*.67,7.5+(p[1]-7.5)*(factor if e['name']=='振子' else .76),8+(p[2]-8)*.9525]) for e in raw]
            mount=(8,7.5+(5.05-7.5)*.76,8+(10.4-8)*.9525)
        q=load(t/'model.bbmodel');qels=q['elements'];old=load(t/'model.json')
        for e, v in zip(qels,result):
            e.update({'from':v['from'],'to':v['to']})
        if not duck:q['aimc_front']='east'
        save(t/'model.bbmodel',q);old['elements']=[{s:v for s,v in e.items() if s!='name'} for e in result];save(t/'model.json',old)
        install(k,'model.json','item/'+k,k)
        for p in sorted((MODELS/'item').glob('*_'+k+'.json')):
            model0=load(p)
            if 'elements' not in model0:continue
            parts=[e for e in model0['elements'] if any(f['texture']=='#a' for f in e['faces'].values())]
            if not parts:raise ValueError(str(p))
            x,y,z=parts[-1]['from'];
            if duck: dst=(x+(parts[-1]['to'][0]-x)/2,parts[0]['from'][1],(parts[0]['to'][2]+parts[0]['from'][2])/2)
            else:dst=((parts[-1]['from'][0]+parts[-1]['to'][0])/2,parts[-1]['from'][1],(parts[-1]['from'][2]+parts[-1]['to'][2])/2)
            # Existing handset held transform stays intact. A 0.72 world mount in
            # the dock uses a distinct model with its antenna length compensated.
            body=[e for e in model0['elements'] if e not in parts]
            for dock,sc in [(False,1),(True,1/.72)]:
                added=scale(result,sc,mount,dst)
                for e in added:
                    e.pop('name',None)
                    for f in e['faces'].values():f['texture']='#a'
                target=p if not dock else p.with_name(p.stem+'_dock.json')
                save(target,model0|{'elements':body+added})
                if dock:save(ITEMS/(p.stem+'_dock.json'),{'model':{'type':'minecraft:model','model':'hamradio:item/'+target.stem}})
        # Preserve parent aliases, if present, for extension-style reused handsets.
        for p in sorted((MODELS/'item').glob('*_'+k+'.json')):
            j=load(p)
            if 'elements' in j:continue
            if 'parent' not in j:continue
            target=p.with_name(p.stem+'_dock.json');save(target,{'parent':j['parent']+'_dock'});save(ITEMS/(p.stem+'_dock.json'),{'model':{'type':'minecraft:model','model':'hamradio:item/'+target.stem}})

if __name__=='__main__':
    if (path('inverted_v_160')/'charred_rod.json').exists():
        raise SystemExit('Already integrated. Use the current authored geometry for targeted revisions.')
    for k in ('yagi','gp','upright_v','horizontal_dipole','microwave_dish','inverted_v_160'):fixed(k)
    uv();portable_hf();hand()
    for k in ('yagi','gp','upright_v','horizontal_dipole','inverted_v_160'):
        atlas_model(k,[box('焦黑',[0,0,0],[16,16,16],'black')],'charred_rod')
        install(k,'charred_rod.json','special/'+k+'_charred_rod',k+'_charred_rod')
