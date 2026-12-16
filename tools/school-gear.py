"""Expand school armor reliefs and recipes. Sword art lives in generate-school-weapons.py."""
from pathlib import Path
import json
from PIL import Image
root=Path(__file__).resolve().parents[1]/'src/main/resources'
a=root/'assets/witchersbestiary'
d=root/'data/witchersbestiary'
def write(p,v):
    p.parent.mkdir(exist_ok=True,parents=True)
    p.write_text(json.dumps(v,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
def box(x,y,z,w,h,t,u,v):
    low=[x,y,z]; high=[x+w,y+h,z+t]
    assert all(0<=l<r<=16 for l,r in zip(low,high))
    return dict(zip(('from','to','faces'),[low,high,{f:dict(texture='#metal',uv=[u,v,u+1,v+1]) for f in 'north east west south up down'.split()}]))
def model(name,parts,parent):
    tex='witchersbestiary:item/'+name
    display={}
    if parent=='handheld':
        for hand in ('lefthand','righthand'):
            display['thirdperson_'+hand]=dict(rotation=[0,90,0],translation=[0,6,0],scale=[1.4]*3)
            display['firstperson_'+hand]=dict(rotation=[0,90,-20],translation=[1,4,1],scale=[1.1]*3)
        display['gui']=dict(rotation=[0,0,-45],scale=[1.24]*3)
    write(a/f'models/item/{name}.json',dict(display=display,textures=dict(metal=tex,particle=tex),elements=parts))
schools=['cat','bear','griffin','wolf','viper','manticore']
rus=['Кота','Медведя','Грифона','Волка','Змеи','Мантикоры']
details=['Next sword hit within 4s of casting gains 25% against monsters.','Poison a monster for 4s on a sword hit. Cooldown 6s.','Hunter elixirs last 35% longer at full set and grant 6s of Resistance.']
rd=['После знака следующий удар мечом по чудовищу за 4 с сильнее на 25%.','Удар мечом отравляет чудовище на 4 с раз в 6 с.','Полный комплект продлевает охотничьи эликсиры на 35% и даёт 6 с сопротивления.']
texts=[{},{}]
for i,s in enumerate(schools):
    for k,t in enumerate(texts):
        if i>=3:
            key='tooltip.witchersbestiary.school_armor.'+s
            t[key]='Школа '+rus[i] if k else s.title()+' School'
            t[key+'.effect']=(['Связка','Ядовитый укус','Настой стойкости'] if k else ['Follow-through','Venom','Fortifying brew'])[i-3]
            t[key+'.detail']=(rd if k else details)[i-3]
    if i>=3:
        for path in (a/'textures/item').glob(s+'_*.png'):
            if not path.stem.endswith(('helmet','chestplate','leggings','boots')):continue
            im=Image.open(path).convert('RGBA')
            parts=[]
            for y in range(16):
                for x in range(16):
                    r,g,b,alpha=im.getpixel((x,y))
                    if alpha:
                        depth=1+round((r+g+b)/240)*.35
                        parts.append(box(x,15-y,8-depth/2,1,1,depth,x,y))
            model(path.stem,parts,'item')
    for silver in range(2):
        metal=['steel','silver'][silver]
        name=f'{s}_{metal}_sword'
        ident='witchersbestiary:'+name
        for k,t in enumerate(texts):
            t['item.witchersbestiary.'+name]=(['Стальной','Серебряный'][silver]+' меч школы '+rus[i] if k else f'{s.title()} {metal} sword')
        write(d/f'weapon_attributes/{name}.json',dict(parent='bettercombat:sword'))
        write(d/f'recipe/{name}.json',dict(type='minecraft:crafting_shapeless',ingredients=[dict(item='witchersbestiary:'+['steel_hunter_sword','silver_witcher_sword'][silver]),dict(item='minecraft:'+['rabbit_hide','chain','gold_ingot','bone','spider_eye','blaze_powder'][i]),dict(item='witchersbestiary:gravebound_steel_fragment')],result=dict(id=ident)))
    for k,lang in enumerate(['en_us','ru_ru']):
        path=a/f'patchouli_books/bestiary/{lang}/entries/school_{s}_gear.json'
        if path.is_file():
            entry=json.loads(path.read_text(encoding='utf-8'))
            if i>=3:
                entry['pages'][1]['text']=texts[k][key+'.detail']
            write(path,entry)
for k,lang in enumerate(['en_us','ru_ru']):
    p=a/f'lang/{lang}.json'
    data=json.loads(p.read_text(encoding='utf8'));data.update(texts[k]);write(p,data)
