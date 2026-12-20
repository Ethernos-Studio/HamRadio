"""Split the shipped meshes at existing joints while retaining UVs and original atlases."""
from pathlib import Path
import json

MOD=Path(__file__).resolve().parents[1]
ASSETS=MOD/'src/main/resources/assets/hamradio'
MODELS=ASSETS/'models/special'
TARGETS={
 'horizontal_dipole':'34dab6f306264544b5b70679eef84318',
 'portable_hf':'50b2685a4ca348f0a6d281f3c625b598',
 'inverted_v_160':'58b3e6fca0124acdadcc6f48937b93e2',
 'yagi':'87388622f8db4c3fb686d89930efa6f3',
 'uv_antenna':'aa94c5824afd49a79a01c8b317a32349',
 'gp':'aec434ffd2264206b85b290e5601a880',
 'upright_v':'be381e7c1fde40c4af3775023df198df',
 'rotator_yagi':'c32368dbe7a4436e96ab54be1ee7e093',
 'microwave_dish':'d97f3701a598497fa844c26b40806819',
 'inverted_v':'e238718b56344d40af3ec58a17b1febc'}

def load(path):return json.loads(path.read_text())
def store(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')

def local(model):
    return {**model,'textures':{**model['textures'],'0':'texture'}}

for kind,tid in TARGETS.items():
    target=MOD.parent/tid
    if kind=='rotator_yagi':
        for part in ('mast','mast_burnt','head','head_burnt','yoke','yoke_burnt'):
            store(target/f'installed_{part}.json',local(load(MODELS/f'{kind}_{part}.json')))
        continue
    for suffix in ('','_burnt'):
        model=load(MODELS/f'{kind}_mast{suffix}.json')
        if kind=='portable_hf':
            pieces={'support':model['elements'][:13],'head':model['elements'][13:]}
        elif kind=='uv_antenna':
            pieces={'support':model['elements'][:10],'head':model['elements'][10:]}
        else:
            split=46.6*.33
            pieces={'support':[e for e in model['elements'] if e['from'][1]<split],
                    'head':[e for e in model['elements'] if e['from'][1]>=split]}
        for piece,elements in pieces.items():
            assert elements,(kind,piece,suffix)
            key=f'{kind}_installed_{piece}{suffix}'
            data={**model,'elements':elements}
            store(MODELS/f'{key}.json',data)
            store(ASSETS/'items'/f'{key}.json',{'model':{'type':'minecraft:model','model':f'hamradio:special/{key}'}})
            store(target/f'installed_{piece}{suffix}.json',local(data))
