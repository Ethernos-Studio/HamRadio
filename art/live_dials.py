"""Keep every original screen polygon. Generate readout layers over its front face."""
from pathlib import Path
import json, struct, zlib

MOD=Path(__file__).resolve().parents[1]
AS=MOD/'src/main/resources/assets/hamradio'
MODELS=AS/'models'
ITEMS=AS/'items'
TARGETS={
    'hand':'7bcd33a362a74aed8814d35360b12262','base':'7d760e9583b24a909b3938a8ef10ace5',
    'ic_7760':'2865822e7a2448f6957b987e84225d69','th_d72a':'6859d5a03595429e841ddfd1b77cd7e6',
    'ftm_500dr':'7422e281b5b642fc89edf256f69fa51a','repeater':'ce5572e87c84470fa93e4fe2542ddbbe',
}
ROWS=(
    '111/101/101/101/111','010/110/010/010/111','111/001/111/100/111','111/001/111/001/111',
    '101/101/111/001/001','111/100/111/001/111','111/100/111/101/111','111/001/010/010/010',
    '111/101/111/101/111','111/101/111/001/111','000/000/000/000/010',
)
STYLES={'amber':(255,221,157),'green':(218,239,177),'gray':(43,61,62),'color':(164,222,248)}
EMPTY={'type':'minecraft:empty'}


def write(path,data,pretty=False):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(data,ensure_ascii=False,indent=2 if pretty else None,separators=None if pretty else (',',':'))+'\n')


def read(path):return json.loads(path.read_text())


def model(resource):return {'type':'minecraft:model','model':'hamradio:'+resource}


def composite(*layers):return {'type':'minecraft:composite','models':list(layers)}


def select(index,cases,fallback=EMPTY):
    return {'type':'minecraft:select','property':'minecraft:custom_model_data','index':index,'cases':cases,'fallback':fallback}


def atlas():
    pixels=bytearray(64*32*4)
    for style,color in enumerate(STYLES.values()):
        for glyph,bitmap in enumerate(ROWS):
            for y,row in enumerate(bitmap.split('/')):
                for x,pixel in enumerate(row):
                    if pixel=='1':
                        offset=((style*8+1+y)*64+glyph*5+1+x)*4
                        pixels[offset:offset+4]=bytes((*color,255))
    def chunk(kind,content):return struct.pack('>I',len(content))+kind+content+struct.pack('>I',zlib.crc32(kind+content))
    png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>2I5B',64,32,8,6,0,0,0))
    png+=chunk(b'IDAT',zlib.compress(b''.join(b'\0'+pixels[i:i+256] for i in range(0,len(pixels),256))))+chunk(b'IEND',b'')
    p=AS/'textures/block/dial_digits.png'
    p.write_bytes(png)


def blank(model,legacy=False):
    screens=[]
    for e in model['elements']:
        north=e['faces'].get('north',{})
        uv=north.get('uv',[])
        if uv not in ([0,12,5,16],[5,12,10,16]):continue
        slot=0 if uv[0]==0 else 1
        screens.append((slot,e['from'],e['to']))
        # The old digits were baked into this UV rectangle. Sample one unmarked dark pixel.
        u=uv[0]+.0625
        north['uv']=[u,12.0625,u+.055,12.1175]
    return sorted(screens)


def face_rect(x0,y0,x1,y1,z,uv):
    return {'from':[round(x0,5),round(y0,5),round(z,5)],'to':[round(x1,5),round(y1,5),round(z,5)],
            'shade':False,'faces':{'north':{'uv':uv,'texture':'#0'}}}


def make_digits(radio,screens,style,display,dual):
    style_index=list(STYLES).index(style)
    layers=[]
    for row in range(2 if dual else 1):
        if len(screens)>1:
            _,lo,hi=screens[row]
        else:
            _,lo,hi=screens[0]
            lo,hi=list(lo),list(hi)
            if dual:
                midpoint=(lo[1]+hi[1])/2
                if row==0:lo[1]=midpoint
                else:hi[1]=midpoint
        pitch=(hi[0]-lo[0])*.89/11
        height=min((hi[1]-lo[1])*.73,pitch*1.42)
        baseline=(lo[1]+hi[1]-height)/2
        front=lo[2]-.026
        for column in range(11):
            cases=[]
            right=hi[0]-(hi[0]-lo[0])*.055-column*pitch
            for glyph in range(11):
                if (column==4)!=(glyph==10):continue
                uv=[(glyph*5+1)/4,(style_index*8+1)/2,(glyph*5+4)/4,(style_index*8+6)/2]
                piece=face_rect(right-pitch*.78,baseline,right,baseline+height,front,uv)
                resource=f'dial/{radio}/{row}_{column}_{glyph}'
                data={'textures':{'0':'hamradio:block/dial_digits'},'elements':[piece]}
                if display:data['display']=display
                write(MODELS/f'{resource}.json',data)
                cases.append({'when':'dot' if glyph==10 else str(glyph),'model':model(resource)})
            layers.append(select(1+row*11+column,cases))
    return composite(*layers)


def run():
    atlas()
    records=[line.split('|') for line in (AS/'radio_panels.tsv').read_text().splitlines() if not line.startswith('#')]
    for radio,_,_,style,_,_,body in records:
        hand='/' in body
        basepath=MODELS/('item' if hand else 'block')/f'{radio}.json'
        raw=read(basepath)
        screens=blank(raw)
        if not screens:
            # Permit idempotent re-runs using the unmarked screen corner.
            for e in raw['elements']:
                uv=e['faces'].get('north',{}).get('uv',[])
                if uv in ([.0625,12.0625,.1175,12.1175],[5.0625,12.0625,5.1175,12.1175]):
                    screens.append((0 if uv[0]<1 else 1,e['from'],e['to']))
            screens.sort()
        assert screens,radio
        write(basepath,raw,True)
        target=MOD.parent/TARGETS.get(radio,TARGETS['hand' if hand else 'base'])
        names=[f'{radio}.json']
        if radio in TARGETS or (target/'model.json').exists() and read(target/'model.bbmodel').get('name')==radio:
            names.append('model.json')
        for name in names:
            path=target/name
            if path.exists():
                target_model=read(path)
                if blank(target_model):write(path,target_model,True)
        editable=target/'model.bbmodel'
        if editable.exists():
            bb=read(editable)
            if bb.get('name')==radio or radio in TARGETS:
                changed=False
                for e in bb['elements']:
                    north=e.get('faces',{}).get('north')
                    if north and north.get('uv') in ([0,48,40,64],[40,48,80,64]):
                        u=north['uv'][0]+.5
                        north['uv']=[u,48.25,u+.44,48.47];changed=True
                if changed:write(editable,bb,True)
        dual=radio=='repeater' or len(screens)>1
        if not dual:
            # The component remains blank in the second row for radios without B.
            dual=radio not in {'ft_25r','ft_2980r','ic_v86','ic_u86','ft_891','ic_718','g90','ic_7300','ic_7300mk2','ft_710','ftdx10','ts_590sg','ts_890s'}
        write(target/f'{radio}_display.json',{'screens':[{'from':a,'to':b} for _,a,b in screens],'style':style,'rows':2 if dual else 1},True)
        digits=make_digits(radio,screens,style,raw.get('display'),dual)
        if not hand:
            write(ITEMS/f'{radio}_readout.json',{'model':digits})
            continue
        for suffix in ('_rubber_duck','_portable_yagi','_rubber_duck_dock','_portable_yagi_dock'):
            path=MODELS/'item'/f'{radio}{suffix}.json'
            obj=read(path)
            if blank(obj):write(path,obj,True)
            targetpath=target/f'{radio}{suffix}.json'
            if targetpath.exists():
                local=read(targetpath)
                if blank(local):write(targetpath,local,True)
            if suffix.endswith('_dock'):
                write(ITEMS/f'{radio}{suffix}.json',{'model':composite(model(f'item/{radio}{suffix}'),digits)})
        old_select=select(0,[{'when':name,'model':model(f'item/{radio}_{name}')} for name in ('rubber_duck','portable_yagi')],model(f'item/{radio}'))
        write(ITEMS/f'{radio}.json',{'model':composite(old_select,digits)})

if __name__=='__main__':run()
